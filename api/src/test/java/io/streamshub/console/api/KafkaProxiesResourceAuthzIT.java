package io.streamshub.console.api;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.api.security.IdentitySupport;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.security.Decision;
import io.streamshub.console.config.security.GlobalSecurityConfigBuilder;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.kafka.systemtest.AutodiscoveryAllNamespacesProfile;
import io.streamshub.console.support.Identifiers;
import io.streamshub.console.test.LogCapture;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

/**
 * Authorization behaviour of the KafkaProxy API. Roles are bound to the unauthenticated
 * {@code ANONYMOUS} principal, so no Keycloak is required.
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaProxiesResource.class)
@TestProfile(AutodiscoveryAllNamespacesProfile.class)
class KafkaProxiesResourceAuthzIT {

    static final String PROD = "prod";
    static final String PROD_EAST = "prod-east";
    static final String STAGING = "staging";

    static final String PROXY_A = "proxy-a";
    static final String PROXY_B = "proxy-b";
    static final String PROXY_C = "proxy-c";

    static LogCapture auditLogCapture = LogCapture.with(logRecord -> logRecord
            .getLoggerName()
            .equals(IdentitySupport.AUDIT_LOG_NAME),
            Level.INFO);

    @Inject
    KubernetesClient client;

    @Inject
    ConsoleConfig consoleConfig;

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @BeforeAll
    static void initialize() {
        auditLogCapture.register();
    }

    @AfterAll
    static void cleanup() {
        auditLogCapture.deregister();
    }

    @BeforeEach
    void setup() {
        // Reset any roles left by a previous test before creating the fixtures, so
        // the informer count is observed unfiltered.
        consoleConfig.clearSecurity();
        auditLogCapture.records().clear();

        createNamespace(PROD);
        createNamespace(PROD_EAST);
        createNamespace(STAGING);

        client.resources(KafkaProxy.class).inAnyNamespace().delete();
        awaitProxyCount(0);

        applyProxy(PROD, PROXY_A);
        applyProxy(PROD, PROXY_B);
        applyProxy(PROD_EAST, PROXY_C);
        applyProxy(STAGING, PROXY_A);

        awaitProxyCount(4);
    }

    @AfterEach
    void resetSecurity() {
        // This IT shares the application with the role-less sibling IT; leftover roles
        // would flip it to default-deny.
        consoleConfig.clearSecurity();
    }

    @Test
    void testNoRolesConfiguredAllProxiesVisible() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(4));

        describe(PROD, PROXY_A, Status.OK);
    }

    @Test
    void testRoleWithAllProxyNamesGrantsListAndDescribe() {
        bindAnonymousProxyRole(Privilege.LIST, Privilege.GET);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(4))
            .body("meta.privileges", containsInAnyOrder(Privilege.GET.name(), Privilege.LIST.name()))
            .body("data.meta.privileges", everyItem(containsInAnyOrder(Privilege.GET.name(), Privilege.LIST.name())));

        whenRequesting(req -> req.get("{proxyId}", Identifiers.encode("", PROD, PROXY_A)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.meta.privileges", containsInAnyOrder(Privilege.GET.name(), Privilege.LIST.name()));
    }

    @Test
    void testRoleWithWildcardResourceNameGrantsAll() {
        bindAnonymousProxyRole(new String[]{"*"}, Privilege.LIST, Privilege.GET);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(4));

        describe(STAGING, PROXY_A, Status.OK);
    }

    @Test
    void testRoleRestrictedToExactProxyName() {
        bindAnonymousProxyRole(new String[]{PROD + "/" + PROXY_A}, Privilege.LIST, Privilege.GET);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data[0].attributes.namespace", is(PROD))
            .body("data[0].attributes.name", is(PROXY_A))
            .body("meta.page.total", is(1));

        describe(PROD, PROXY_A, Status.OK);
        // Same name in another namespace must not be over-granted.
        describe(STAGING, PROXY_A, Status.FORBIDDEN);
    }

    @Test
    void testRoleRestrictedToNamespace() {
        bindAnonymousProxyRole(new String[]{PROD + "/*"}, Privilege.LIST, Privilege.GET);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(2))
            .body("data.attributes.namespace", everyItem(is(PROD)))
            .body("data.attributes.name", containsInAnyOrder(PROXY_A, PROXY_B));

        // prod/* must not match the sibling namespace prod-east.
        describe(PROD_EAST, PROXY_C, Status.FORBIDDEN);
    }

    @Test
    void testRoleBoundToAnotherSubjectDeniesAnonymous() {
        bindRole(ResourceTypes.Global.PROXIES.value(), null, "bob", Privilege.LIST, Privilege.GET);

        listExpectingStatus(Status.FORBIDDEN);
        describe(PROD, PROXY_A, Status.FORBIDDEN);
    }

    @Test
    void testKafkasRoleDoesNotGrantProxies() {
        bindAnonymousRole(ResourceTypes.Global.KAFKAS.value(), null, Privilege.LIST, Privilege.GET);

        listExpectingStatus(Status.FORBIDDEN);
        describe(PROD, PROXY_A, Status.FORBIDDEN);
    }

    @Test
    void testListOnlyRoleDeniesDescribe() {
        bindAnonymousProxyRole(Privilege.LIST);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(4));

        describe(PROD, PROXY_A, Status.FORBIDDEN);
    }

    @Test
    void testGetOnlyRoleDeniesList() {
        bindAnonymousProxyRole(Privilege.GET);

        listExpectingStatus(Status.FORBIDDEN);

        describe(PROD, PROXY_A, Status.OK);
    }

    @Test
    void testWildcardResourceTypeGrantsNothing() {
        // resources: ["*"] validates but does not expand to any resource type.
        bindAnonymousRole(ResourceTypes.Global.ALL.value(), null, Privilege.LIST, Privilege.GET);

        listExpectingStatus(Status.FORBIDDEN);
        describe(PROD, PROXY_A, Status.FORBIDDEN);
    }

    @Test
    void testAuthorizedDescribeOfMissingProxyReturnsNotFound() {
        bindAnonymousProxyRole(new String[]{PROD + "/*"}, Privilege.LIST, Privilege.GET);

        describe(PROD, "ghost", Status.NOT_FOUND);
    }

    @Test
    void testUnauthorizedDescribeOfMissingProxyReturnsForbidden() {
        bindAnonymousProxyRole(new String[]{PROD + "/*"}, Privilege.LIST, Privilege.GET);

        // No existence leak: unauthorized and missing still yields 403.
        describe("secret", "ghost", Status.FORBIDDEN);
    }

    @Test
    void testIdWithWrongPartCountReturnsNotFound() {
        bindAnonymousProxyRole(new String[]{PROD + "/*"}, Privilege.LIST, Privilege.GET);

        // A wrong-part-count id is rejected by the interceptor's converter before any authz
        // decision. Invalid base64url input is pre-existing 500 behaviour across resources.
        whenRequesting(req -> req.get("{proxyId}", "not-a-valid-id"))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    @Test
    void testFilterIsIntersectedWithAuthorization() {
        bindAnonymousProxyRole(new String[]{PROD + "/*"}, Privilege.LIST, Privilege.GET);

        whenRequesting(req -> req.queryParam("filter[namespace]", "eq," + STAGING).get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(0));
    }

    @Test
    void testAuditLogRecordsAuthorizationName() {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("proxy-viewer")
                    .addNewRule()
                        .withResources(ResourceTypes.Global.PROXIES.value())
                        .withPrivileges(Privilege.LIST, Privilege.GET)
                        .withResourceNames(PROD + "/*")
                    .endRule()
                .endRole()
                .addNewSubject()
                    .withInclude("ANONYMOUS")
                    .withRoleNames("proxy-viewer")
                .endSubject()
                .addNewAudit()
                    .withDecision(Decision.ALLOWED)
                    .withResources(ResourceTypes.Global.PROXIES.value())
                    .withPrivileges(Privilege.ALL)
                .endAudit()
            .build());

        describe(PROD, PROXY_A, Status.OK);

        String expected = "ANONYMOUS allowed console:kafkaproxies:[%s]:[GET]"
                .formatted(PROD + "/" + PROXY_A);
        String encodedId = Identifiers.encode("", PROD, PROXY_A);

        assertThat(auditLogCapture.records(),
                hasItem(hasProperty("message", containsString(expected))));
        // Proves the interceptor checked the readable namespace/name, not the Base64 id.
        assertThat(auditLogCapture.records(),
                not(hasItem(hasProperty("message",
                        containsString("console:kafkaproxies:[%s]:[GET]".formatted(encodedId))))));
    }

    @Test
    void testAuditLogRecordsProxyWhenRuleAlsoNamesKafkas() {
        // `kafkas` is listed first so its resource names are mapped to Kafka cluster IDs before
        // `kafkaproxies` is processed. The proxy audit rule must still use the configured names.
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("proxy-viewer")
                    .addNewRule()
                        .withResources(ResourceTypes.Global.PROXIES.value())
                        .withPrivileges(Privilege.LIST, Privilege.GET)
                        .withResourceNames(PROD + "/*")
                    .endRule()
                .endRole()
                .addNewSubject()
                    .withInclude("ANONYMOUS")
                    .withRoleNames("proxy-viewer")
                .endSubject()
                .addNewAudit()
                    .withDecision(Decision.ALLOWED)
                    .withResources(ResourceTypes.Global.KAFKAS.value(), ResourceTypes.Global.PROXIES.value())
                    .withResourceNames(PROD + "/*")
                    .withPrivileges(Privilege.ALL)
                .endAudit()
            .build());

        describe(PROD, PROXY_A, Status.OK);

        String expected = "ANONYMOUS allowed console:kafkaproxies:[%s]:[GET]"
                .formatted(PROD + "/" + PROXY_A);

        assertThat(auditLogCapture.records(),
                hasItem(hasProperty("message", containsString(expected))));
    }

    private void listExpectingStatus(Status status) {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(status.getStatusCode()));
    }

    private void describe(String namespace, String name, Status status) {
        whenRequesting(req -> req.get("{proxyId}", Identifiers.encode("", namespace, name)))
            .assertThat()
            .statusCode(is(status.getStatusCode()));
    }

    private void bindAnonymousProxyRole(Privilege... privileges) {
        bindRole(ResourceTypes.Global.PROXIES.value(), null, "ANONYMOUS", privileges);
    }

    private void bindAnonymousProxyRole(String[] resourceNames, Privilege... privileges) {
        bindRole(ResourceTypes.Global.PROXIES.value(), resourceNames, "ANONYMOUS", privileges);
    }

    private void bindAnonymousRole(String resource, String[] resourceNames, Privilege... privileges) {
        bindRole(resource, resourceNames, "ANONYMOUS", privileges);
    }

    private void bindRole(String resource, String[] resourceNames, String subject, Privilege... privileges) {
        var rule = new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("proxy-viewer")
                    .addNewRule()
                        .withResources(resource)
                        .withPrivileges(privileges);

        if (resourceNames != null) {
            rule.withResourceNames(resourceNames);
        }

        consoleConfig.setSecurity(rule.endRule()
                .endRole()
                .addNewSubject()
                    .withInclude(subject)
                    .withRoleNames("proxy-viewer")
                .endSubject()
            .build());
    }

    private void createNamespace(String name) {
        client.resource(new NamespaceBuilder().withNewMetadata().withName(name).endMetadata().build())
                .serverSideApply();
    }

    private void applyProxy(String namespace, String name) {
        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(new ObjectMetaBuilder()
                .withNamespace(namespace)
                .withName(name)
                .build());
        client.resource(proxy).serverSideApply();
    }

    private void awaitProxyCount(long expected) {
        await().atMost(15, TimeUnit.SECONDS).until(() ->
                proxyInformers.stream()
                        .flatMap(informer -> informer.getStore().list().stream())
                        .count() == expected);
    }
}

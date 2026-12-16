package io.streamshub.console.api;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilter;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.api.model.kafkaproxy.ProxyFilter;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.security.GlobalSecurityConfigBuilder;
import io.streamshub.console.config.security.KafkaSecurityConfigBuilder;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.kafka.systemtest.KroxyliciousFiltersTestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;

/**
 * Authorization behaviour of the virtual cluster filters API. Roles are bound to the
 * unauthenticated {@code ANONYMOUS} principal, so no Keycloak is required.
 */
@QuarkusTest
@TestHTTPEndpoint(ProxyFiltersResource.class)
@TestProfile(KroxyliciousFiltersTestProfile.class)
class ProxyFiltersResourceAuthzIT {

    static final String NAMESPACE = "filters-ns";
    static final String VKC_NAME = "filters-vkc";
    static final String CLUSTER_ID = "filters-virtual-id";
    static final String FILTER_A = "a";
    static final String FILTER_B = "b";
    static final String FILTER_C = "c";
    static final String TYPE_A = "Authorization";
    static final String TYPE_B = "io.example.CustomFilter";
    static final String TYPE_C = "SaslInspection";
    static final String FILTER_ROLE = "filter-role";
    static final Map<String, List<String>> CONFIG_TEMPLATE = Map.of("rules", List.of("allow"));

    @Inject
    KubernetesClient client;

    @Inject
    ConsoleConfig consoleConfig;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer;

    @BeforeEach
    void setup() {
        // Reset any roles left by a previous test before creating the fixtures
        consoleConfig.clearSecurity();

        if (client.namespaces().withName(NAMESPACE).get() == null) {
            client.resource(new NamespaceBuilder()
                    .withNewMetadata()
                        .withName(NAMESPACE)
                    .endMetadata()
                    .build()).create();
        }

        client.resources(VirtualKafkaCluster.class).inNamespace(NAMESPACE).delete();
        client.resources(KafkaProtocolFilter.class).inNamespace(NAMESPACE).delete();

        await().atMost(Duration.ofSeconds(10)).until(() -> vkcInformer.get().getStore().list().stream()
                .noneMatch(v -> NAMESPACE.equals(v.getMetadata().getNamespace())));

        createFilter(FILTER_A, TYPE_A);
        createFilter(FILTER_B, TYPE_B);
        createFilter(FILTER_C, TYPE_C);
        createVkc(FILTER_A, FILTER_B, FILTER_C);
    }

    @AfterEach
    void resetSecurity() {
        // This IT shares the application with the role-less sibling IT; leftover roles
        // would flip it to default-deny.
        consoleConfig.clearSecurity();
    }

    @Test
    void testNoRolesConfiguredAllFiltersVisible() {
        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains(FILTER_A, FILTER_B, FILTER_C));
    }

    @Test
    void testFiltersRoleWithLimitedResourceNamesRestrictsUncoveredEntries() {
        bindAnonymousSubject();
        bindFilterRole(new String[]{FILTER_A, FILTER_C}, false);

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", is(3))
            .body("data[1].id", is("restricted-1"))
            .body("data[1].attributes", anEmptyMap())
            .body("data[1].meta.restricted", is(true))
            .body("data[1].meta.privileges", nullValue())
            .body("data[0].attributes.name", is(FILTER_A))
            .body("data[0].meta.privileges", hasItem(Privilege.GET.name()))
            .body("data[0].meta.privileges", hasItem(Privilege.LIST.name()))
            .body("data[2].attributes.name", is(FILTER_C))
            .body("meta.privileges", containsInAnyOrder(Privilege.GET.name(), Privilege.LIST.name()));
    }

    @Test
    void testSameRoleGrantsDescribeOnlyForCoveredNames() {
        bindAnonymousSubject();
        bindFilterRole(new String[]{FILTER_A, FILTER_C}, false);

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()));

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_B)))
            .assertThat()
            .statusCode(is(Status.FORBIDDEN.getStatusCode()));
    }

    @Test
    void testFiltersWithoutConfigsHidesManifest() {
        bindAnonymousSubject();
        bindFilterRole(null, false);

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.filterType", is(TYPE_A))
            .body("data.attributes.manifest.status", is("403"))
            .body("data.attributes.manifest.title", is("Unable to describe filter manifest"))
            .body("data.attributes.manifest.detail", startsWith("Access denied:"));
    }

    @Test
    void testConfigsGrantsManifestOnlyForCoveredNames() {
        bindAnonymousSubject();
        bindFilterRole(null, true);

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.manifest.spec.type", is(TYPE_A));

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_C)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.manifest.status", is("403"))
            .body("data.attributes.manifest.title", is("Unable to describe filter manifest"));
    }

    @Test
    void testConfigsAloneGrantsNothing() {
        bindAnonymousSubject();

        consoleConfig.getKafka().getClusterById(CLUSTER_ID).ifPresent(cfg -> cfg.setSecurity(
                new KafkaSecurityConfigBuilder()
                        .addNewRole()
                            .withName(FILTER_ROLE)
                            .addNewRule()
                                .withResources("filters/configs")
                                .withPrivileges(Privilege.LIST, Privilege.GET)
                            .endRule()
                        .endRole()
                        .build()));

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.FORBIDDEN.getStatusCode()));

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.FORBIDDEN.getStatusCode()));
    }

    @Test
    void testWildcardResourceTypeGrantsNothing() {
        bindAnonymousSubject();

        // resources: ["*"] validates but grants no resource type, so no filters are visible
        consoleConfig.getKafka().getClusterById(CLUSTER_ID).ifPresent(cfg -> cfg.setSecurity(
                new KafkaSecurityConfigBuilder()
                        .addNewRole()
                            .withName(FILTER_ROLE)
                            .addNewRule()
                                .withResources("*")
                                .withPrivileges(Privilege.ALL)
                            .endRule()
                        .endRole()
                        .build()));

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.FORBIDDEN.getStatusCode()));
    }

    private void bindAnonymousSubject() {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewSubject()
                    .withInclude("ANONYMOUS")
                    .withRoleNames(FILTER_ROLE)
                .endSubject()
                .build());
    }

    private void bindFilterRole(String[] resourceNames, boolean withConfigs) {
        var role = new KafkaSecurityConfigBuilder()
                .addNewRole()
                    .withName(FILTER_ROLE)
                    .addNewRule()
                        .withResources("filters")
                        .withPrivileges(Privilege.LIST, Privilege.GET)
                        .withResourceNames(resourceNames == null ? new String[0] : resourceNames)
                    .endRule();

        if (withConfigs) {
            role = role.addNewRule()
                    .withResources("filters/configs")
                    .withPrivileges(Privilege.GET)
                    .withResourceNames(FILTER_A)
                .endRule();
        }

        var security = role.endRole().build();

        consoleConfig.getKafka().getClusterById(CLUSTER_ID).ifPresent(cfg -> cfg.setSecurity(security));
    }

    private void createFilter(String name, String type) {
        var filter = new KafkaProtocolFilterBuilder()
                .withNewMetadata().withName(name).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withType(type)
                    .withConfigTemplate(CONFIG_TEMPLATE)
                .endSpec()
                .build();

        client.resource(filter).serverSideApply();
    }

    private void createVkc(String... filterNames) {
        var builder = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(VKC_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("ing").endIngressRef().endIngress();

        for (String name : filterNames) {
            builder.addNewFilterRef().withName(name).endFilterRef();
        }

        client.resource(builder.endSpec().build()).serverSideApply();

        await().atMost(Duration.ofSeconds(10)).until(() -> {
            VirtualKafkaCluster vkc = vkcInformer.get().getStore()
                    .getByKey(NAMESPACE + "/" + VKC_NAME);
            return vkc != null && vkc.getSpec() != null
                    && vkc.getSpec().getFilterRefs() != null
                    && vkc.getSpec().getFilterRefs().size() == filterNames.length;
        });
    }
}

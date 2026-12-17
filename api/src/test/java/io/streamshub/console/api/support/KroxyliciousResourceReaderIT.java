package io.streamshub.console.api.support;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.ServiceAccountBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBuilder;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaServiceBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.kafka.systemtest.KroxyliciousVirtualClusterTestProfile;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves that a single {@code get} is enough to read the resources the virtual
 * cluster endpoints read on demand: a ServiceAccount holding only {@code get} on
 * {@code kafkaservices} or {@code kafkaproxies} can serve every read, while a
 * ServiceAccount without the permission is refused. The reader never lists or
 * watches.
 */
@QuarkusTest
@TestProfile(KroxyliciousVirtualClusterTestProfile.class)
class KroxyliciousResourceReaderIT {

    static final String NAMESPACE = "vcdetails-rbac";
    static final String SERVICE_NAME = "svc";
    static final String PROXY_NAME = "proxy";
    static final String SERVICE_READER_ACCOUNT = "service-reader";
    static final String PROXY_READER_ACCOUNT = "proxy-reader";
    static final String NO_ACCESS_ACCOUNT = "no-access";

    @Inject
    KubernetesClient client;

    @BeforeEach
    void setup() {
        if (client.namespaces().withName(NAMESPACE).get() == null) {
            client.resource(new NamespaceBuilder()
                    .withNewMetadata()
                        .withName(NAMESPACE)
                    .endMetadata()
                    .build()).create();
        }

        var service = new KafkaServiceBuilder()
                .withNewMetadata().withName(SERVICE_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec().withBootstrapServers("k.example.com:9092").endSpec()
                .build();

        client.resource(service).serverSideApply();

        var proxy = new KafkaProxyBuilder()
                .withNewMetadata().withName(PROXY_NAME).withNamespace(NAMESPACE).endMetadata()
                .build();

        var proxyResource = client.resource(proxy);
        proxyResource.serverSideApply();
        proxyResource.patchStatus();

        for (String account : List.of(SERVICE_READER_ACCOUNT, PROXY_READER_ACCOUNT, NO_ACCESS_ACCOUNT)) {
            client.serviceAccounts().inNamespace(NAMESPACE).withName(account).delete();
            client.resource(new ServiceAccountBuilder()
                    .withNewMetadata().withName(account).withNamespace(NAMESPACE).endMetadata()
                    .build()).serverSideApply();
        }

        bind("service-get-only", "kafkaservices", SERVICE_READER_ACCOUNT);
        bind("proxy-get-only", "kafkaproxies", PROXY_READER_ACCOUNT);
    }

    private void bind(String roleName, String resource, String account) {
        client.rbac().roles().inNamespace(NAMESPACE).withName(roleName).delete();
        client.resource(new RoleBuilder()
                .withNewMetadata().withName(roleName).withNamespace(NAMESPACE).endMetadata()
                .addNewRule()
                    .withApiGroups("kroxylicious.io")
                    .withResources(resource)
                    .withVerbs("get")
                .endRule()
                .build()).serverSideApply();

        client.rbac().roleBindings().inNamespace(NAMESPACE).withName(roleName).delete();
        client.resource(new RoleBindingBuilder()
                .withNewMetadata().withName(roleName).withNamespace(NAMESPACE).endMetadata()
                .withNewRoleRef()
                    .withApiGroup("rbac.authorization.k8s.io")
                    .withKind("Role")
                    .withName(roleName)
                .endRoleRef()
                .addNewSubject()
                    .withKind("ServiceAccount")
                    .withName(account)
                    .withNamespace(NAMESPACE)
                .endSubject()
                .build()).serverSideApply();
    }

    @Test
    void testGetOnlyServiceAccountCanReadKafkaService() {
        try (KubernetesClient impersonating = impersonate(SERVICE_READER_ACCOUNT)) {
            var result = new KroxyliciousResourceReader(impersonating).kafkaService(NAMESPACE, SERVICE_NAME);

            var found = assertInstanceOf(KroxyliciousResourceReader.Found.class, result);
            KafkaService service = (KafkaService) found.resource();
            assertThat(service.getSpec().getBootstrapServers(), is("k.example.com:9092"));
        }
    }

    @Test
    void testGetOnlyServiceAccountCannotListKafkaServices() {
        // Sanity that RBAC is enforced: without `list` the read-only account is refused,
        // otherwise the get-only read test proves nothing.
        try (KubernetesClient impersonating = impersonate(SERVICE_READER_ACCOUNT)) {
            var exception = assertThrows(KubernetesClientException.class,
                    () -> impersonating.resources(io.kroxylicious.kubernetes.api.v1alpha1.KafkaService.class)
                            .inNamespace(NAMESPACE).list());
            assertEquals(403, exception.getCode());
        }
    }

    @Test
    void testServiceAccountWithoutPermissionIsRefused() {
        try (KubernetesClient impersonating = impersonate(NO_ACCESS_ACCOUNT)) {
            var result = new KroxyliciousResourceReader(impersonating).kafkaService(NAMESPACE, SERVICE_NAME);

            var failed = assertInstanceOf(KroxyliciousResourceReader.Failed.class, result);
            var exception = assertInstanceOf(KubernetesClientException.class, failed.cause());
            assertEquals(403, exception.getCode());
        }
    }

    @Test
    void testGetOnlyServiceAccountCanReadKafkaProxy() {
        try (KubernetesClient impersonating = impersonate(PROXY_READER_ACCOUNT)) {
            var result = new KroxyliciousResourceReader(impersonating).kafkaProxy(NAMESPACE, PROXY_NAME);

            // Reading the proxy's status (the replicas the readiness rule uses)
            // needs no more than `get`
            assertInstanceOf(KroxyliciousResourceReader.Found.class, result);
        }
    }

    private KubernetesClient impersonate(String serviceAccount) {
        Config config = new ConfigBuilder(client.getConfiguration())
                .withImpersonateUsername("system:serviceaccount:" + NAMESPACE + ":" + serviceAccount)
                .build();
        return new KubernetesClientBuilder().withConfig(config).build();
    }
}

package io.streamshub.console.api.support;

import java.util.List;
import java.util.Map;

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
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilterBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.kafka.systemtest.KroxyliciousFiltersTestProfile;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves that a single {@code get} is enough to read a filter: a ServiceAccount
 * holding only {@code get} on {@code kafkaprotocolfilters} can serve every read the
 * filters API performs, while a ServiceAccount without the permission is refused.
 * The reader never lists or watches.
 */
@QuarkusTest
@TestProfile(KroxyliciousFiltersTestProfile.class)
class KafkaProtocolFilterReaderIT {

    static final String NAMESPACE = "filters-ns";
    static final String FILTER_NAME = "a";
    static final String READER_ACCOUNT = "filter-reader";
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

        var filter = new KafkaProtocolFilterBuilder()
                .withNewMetadata().withName(FILTER_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withType("Authorization")
                    .withConfigTemplate(Map.of("rules", List.of("allow")))
                .endSpec()
                .build();

        client.resource(filter).serverSideApply();

        for (String account : List.of(READER_ACCOUNT, NO_ACCESS_ACCOUNT)) {
            client.serviceAccounts().inNamespace(NAMESPACE).withName(account).delete();
            client.resource(new ServiceAccountBuilder()
                    .withNewMetadata().withName(account).withNamespace(NAMESPACE).endMetadata()
                    .build()).serverSideApply();
        }

        client.rbac().roles().inNamespace(NAMESPACE).withName("filter-get-only").delete();
        client.resource(new RoleBuilder()
                .withNewMetadata().withName("filter-get-only").withNamespace(NAMESPACE).endMetadata()
                .addNewRule()
                    .withApiGroups("kroxylicious.io")
                    .withResources("kafkaprotocolfilters")
                    .withVerbs("get")
                .endRule()
                .build()).serverSideApply();

        client.rbac().roleBindings().inNamespace(NAMESPACE).withName("filter-get-only").delete();
        client.resource(new RoleBindingBuilder()
                .withNewMetadata().withName("filter-get-only").withNamespace(NAMESPACE).endMetadata()
                .withNewRoleRef()
                    .withApiGroup("rbac.authorization.k8s.io")
                    .withKind("Role")
                    .withName("filter-get-only")
                .endRoleRef()
                .addNewSubject()
                    .withKind("ServiceAccount")
                    .withName(READER_ACCOUNT)
                    .withNamespace(NAMESPACE)
                .endSubject()
                .build()).serverSideApply();
    }

    @Test
    void testGetOnlyServiceAccountCanReadFilter() {
        try (KubernetesClient impersonating = impersonate(READER_ACCOUNT)) {
            var result = new KafkaProtocolFilterReader(impersonating).read(NAMESPACE, FILTER_NAME);

            var found = assertInstanceOf(KafkaProtocolFilterReader.Found.class, result);
            assertThat(found.resource().get("spec", "type"), is("Authorization"));
        }
    }

    @Test
    void testGetOnlyServiceAccountCannotListFilters() {
        // Sanity that RBAC is enforced: without `list` the read-only account is refused,
        // otherwise the get-only read test proves nothing.
        try (KubernetesClient impersonating = impersonate(READER_ACCOUNT)) {
            var exception = assertThrows(KubernetesClientException.class,
                    () -> impersonating.genericKubernetesResources(KafkaProtocolFilterReader.FILTER_CONTEXT)
                            .inNamespace(NAMESPACE).list());
            assertEquals(403, exception.getCode());
        }
    }

    @Test
    void testServiceAccountWithoutPermissionIsRefused() {
        try (KubernetesClient impersonating = impersonate(NO_ACCESS_ACCOUNT)) {
            var result = new KafkaProtocolFilterReader(impersonating).read(NAMESPACE, FILTER_NAME);

            var failed = assertInstanceOf(KafkaProtocolFilterReader.Failed.class, result);
            var exception = assertInstanceOf(KubernetesClientException.class, failed.cause());
            assertEquals(403, exception.getCode());
        }
    }

    private KubernetesClient impersonate(String serviceAccount) {
        Config config = new ConfigBuilder(client.getConfiguration())
                .withImpersonateUsername("system:serviceaccount:" + NAMESPACE + ":" + serviceAccount)
                .build();
        return new KubernetesClientBuilder().withConfig(config).build();
    }
}

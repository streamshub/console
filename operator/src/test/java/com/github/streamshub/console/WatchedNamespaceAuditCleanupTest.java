package com.github.streamshub.console;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBuilder;
import io.fabric8.kubernetes.api.model.rbac.PolicyRuleBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.ConsoleBuilder;
import com.github.streamshub.console.dependents.ConsoleResource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A Console deleted outside the watched namespaces is finished by the audit: the
 * cluster-scoped resources created for it are removed, followed by the finalizer.
 */
@QuarkusTest
@TestProfile(WatchedNamespaceAuditCleanupTest.Profile.class)
class WatchedNamespaceAuditCleanupTest extends ConsoleReconcilerTestBase {

    static final String FINALIZER = "consoles.console.streamshub.github.com/finalizer";
    static final String MONITORING_ROLE = "cluster-monitoring-view";

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.operator-sdk.namespaces", KAFKA_NS);
        }
    }

    @AfterEach
    void cleanUp() {
        delete(client.rbac().clusterRoleBindings()
                .withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER));
        delete(client.rbac().clusterRoles()
                .withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER));
        client.rbac().clusterRoles().withName(MONITORING_ROLE).delete();
        client.rbac().clusterRoles().withName("not-ours-prometheus-clusterrole").delete();
    }

    @Test
    void deletedConsoleIsRemovedWithItsClusterResources() {
        var prefix = CONSOLE_NS + "-" + CONSOLE_NAME;
        var consoleRole = role(prefix + "-console-clusterrole", true);
        var prometheusRole = role(prefix + "-prometheus-clusterrole", true);
        var monitoringRole = role(MONITORING_ROLE, false);
        var consoleBinding = binding(prefix + "-console-clusterrolebinding", consoleRole,
                CONSOLE_NAME + "-console-serviceaccount");
        var prometheusBinding = binding(prefix + "-prometheus-clusterrolebinding", prometheusRole,
                CONSOLE_NAME + "-prometheus-serviceaccount");
        var monitoringBinding = binding(prefix + "-console-monitoring", monitoringRole,
                CONSOLE_NAME + "-console-serviceaccount");

        var console = client.resource(new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withNamespace(CONSOLE_NS)
                        .withName(CONSOLE_NAME)
                        .addToFinalizers(FINALIZER)
                        .build())
                .withNewSpec()
                    .withHostname("example.com")
                    .addNewKafkaCluster()
                        .withName(kafkaCR.getMetadata().getName())
                        .withNamespace(kafkaCR.getMetadata().getNamespace())
                        .withListener(kafkaCR.getSpec().getKafka().getListeners().get(0).getName())
                    .endKafkaCluster()
                .endSpec()
                .build())
            .create();

        client.resource(console).delete();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertNull(client.resources(Console.class).inNamespace(CONSOLE_NS).withName(CONSOLE_NAME).get());
            assertNull(client.rbac().clusterRoleBindings().withName(name(consoleBinding)).get());
            assertNull(client.rbac().clusterRoleBindings().withName(name(prometheusBinding)).get());
            assertNull(client.rbac().clusterRoleBindings().withName(name(monitoringBinding)).get());
            assertNull(client.rbac().clusterRoles().withName(name(consoleRole)).get());
            assertNull(client.rbac().clusterRoles().withName(name(prometheusRole)).get());
        });

        // not created by the operator, so it stays
        assertNotNull(client.rbac().clusterRoles().withName(MONITORING_ROLE).get());
    }

    @Test
    void prometheusRoleOfUnwatchedConsoleIsKeptAtCurrentRules() {
        var prefix = CONSOLE_NS + "-" + CONSOLE_NAME;
        var prometheusRole = role(prefix + "-prometheus-clusterrole", true);
        var otherRole = role("not-ours-prometheus-clusterrole", false);
        binding(prefix + "-prometheus-clusterrolebinding", prometheusRole, CONSOLE_NAME + "-prometheus-serviceaccount");
        binding("not-ours-prometheus-clusterrolebinding", otherRole, CONSOLE_NAME + "-prometheus-serviceaccount");

        client.resource(new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withNamespace(CONSOLE_NS)
                        .withName(CONSOLE_NAME)
                        .build())
                .withNewSpec()
                    .withHostname("example.com")
                .endSpec()
                .build())
            .create();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertEquals(WatchedNamespaceAudit.PROMETHEUS_RULES,
                client.rbac().clusterRoles().withName(name(prometheusRole)).get().getRules()));

        // not created by the operator, so its rules stay
        assertEquals(otherRole.getRules(), client.rbac().clusterRoles().withName(name(otherRole)).get().getRules());
    }

    private static String name(HasMetadata resource) {
        return resource.getMetadata().getName();
    }

    private ClusterRole role(String name, boolean createdByOperator) {
        var metadata = new ObjectMetaBuilder().withName(name);

        if (createdByOperator) {
            metadata.addToLabels(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER);
        }

        return client.resource(new ClusterRoleBuilder()
                .withMetadata(metadata.build())
                .withRules(new PolicyRuleBuilder()
                        .withApiGroups("")
                        .withResources("namespaces")
                        .withVerbs("get")
                        .build())
                .build())
            .serverSideApply();
    }

    private ClusterRoleBinding binding(String name, ClusterRole role, String serviceAccount) {
        return client.resource(new ClusterRoleBindingBuilder()
                .withNewMetadata()
                    .withName(name)
                    .addToLabels(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER)
                .endMetadata()
                .withNewRoleRef("rbac.authorization.k8s.io", "ClusterRole", role.getMetadata().getName())
                .addNewSubject()
                    .withKind("ServiceAccount")
                    .withApiGroup("")
                    .withNamespace(CONSOLE_NS)
                    .withName(serviceAccount)
                .endSubject()
                .build())
            .serverSideApply();
    }
}

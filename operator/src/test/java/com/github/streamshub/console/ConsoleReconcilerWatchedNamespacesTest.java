package com.github.streamshub.console;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleRefBuilder;
import io.fabric8.kubernetes.api.model.rbac.SubjectBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.ConsoleBuilder;
import com.github.streamshub.console.api.v1alpha1.status.Condition;
import com.github.streamshub.console.dependents.ConsoleResource;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@QuarkusTest
@TestProfile(ConsoleReconcilerWatchedNamespacesTest.Profile.class)
class ConsoleReconcilerWatchedNamespacesTest extends ConsoleReconcilerTestBase {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            // spaces after the comma are allowed
            return Map.of("quarkus.operator-sdk.namespaces", KAFKA_NS + ", ns3");
        }
    }

    @BeforeEach
    void cleanClusterRoleBindings() {
        delete(client.rbac().clusterRoleBindings()
                .withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER));
    }

    private ConsoleBuilder consoleBuilder() {
        return new ConsoleBuilder()
                .withNewSpec()
                    .withHostname("example.com")
                    .addNewKafkaCluster()
                        .withName(kafkaCR.getMetadata().getName())
                        .withNamespace(kafkaCR.getMetadata().getNamespace())
                        .withListener(kafkaCR.getSpec().getKafka().getListeners().get(0).getName())
                    .endKafkaCluster()
                .endSpec();
    }

    @Test
    void listedNamespacesAreWatched() {
        var effective = operator.getRegisteredControllers().iterator().next()
                .getConfiguration()
                .getEffectiveNamespaces();

        assertEquals(Set.of(KAFKA_NS, "ns3"), effective);
    }

    @Test
    void consoleOutsideWatchedNamespaceGetsNothing() {
        var console = createConsole(consoleBuilder(), CONSOLE_NS);

        await().ignoreException(NullPointerException.class).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var flagged = client.resources(Console.class)
                    .inNamespace(CONSOLE_NS)
                    .withName(CONSOLE_NAME)
                    .get();

            var ready = flagged.getStatus().getCondition(Condition.Types.READY);
            assertEquals("False", ready.getStatus());
            assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
            assertEquals(WatchedNamespaceAudit.message(console, List.of()), ready.getMessage());
        });

        assertNull(client.serviceAccounts()
                .inNamespace(CONSOLE_NS)
                .withName(CONSOLE_NAME + "-console-serviceaccount")
                .get());
        assertNull(client.rbac().clusterRoleBindings()
                .withName(CONSOLE_NS + "-" + CONSOLE_NAME + "-console-clusterrolebinding")
                .get());
    }

    @Test
    void leftoverBindingIsNamedInCondition() {
        var bindingName = CONSOLE_NS + "-" + CONSOLE_NAME + "-console-clusterrolebinding";

        client.resource(new ClusterRoleBindingBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withName(bindingName)
                        .addToLabels(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER)
                        .build())
                .withRoleRef(new RoleRefBuilder()
                        .withApiGroup("rbac.authorization.k8s.io")
                        .withKind("ClusterRole")
                        .withName("view")
                        .build())
                .withSubjects(new SubjectBuilder()
                        .withKind("ServiceAccount")
                        .withApiGroup("")
                        .withNamespace(CONSOLE_NS)
                        .withName(CONSOLE_NAME + "-console-serviceaccount")
                        .build())
                .build())
            .serverSideApply();

        createConsole(consoleBuilder(), CONSOLE_NS);

        await().ignoreException(NullPointerException.class).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var flagged = client.resources(Console.class)
                    .inNamespace(CONSOLE_NS)
                    .withName(CONSOLE_NAME)
                    .get();

            var ready = flagged.getStatus().getCondition(Condition.Types.READY);
            assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
            assertThat(ready.getMessage(), containsString(bindingName));
        });
    }

    @Test
    void noStatusChurnBetweenRuns() {
        createConsole(consoleBuilder(), CONSOLE_NS);

        await().ignoreException(NullPointerException.class).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var flagged = client.resources(Console.class)
                    .inNamespace(CONSOLE_NS)
                    .withName(CONSOLE_NAME)
                    .get();
            assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED,
                    flagged.getStatus().getCondition(Condition.Types.READY).getReason());
        });

        var resourceVersion = client.resources(Console.class)
                .inNamespace(CONSOLE_NS)
                .withName(CONSOLE_NAME)
                .get()
                .getMetadata()
                .getResourceVersion();

        await().atMost(Duration.ofSeconds(4))
                .pollInterval(Duration.ofMillis(250))
                .during(Duration.ofSeconds(3))
                .untilAsserted(() -> {
                    var flagged = client.resources(Console.class)
                            .inNamespace(CONSOLE_NS)
                            .withName(CONSOLE_NAME)
                            .get();
                    assertEquals(resourceVersion, flagged.getMetadata().getResourceVersion());
                });
    }

    @Test
    void consoleInWatchedNamespaceStillReconciles() {
        var console = createConsole(consoleBuilder(), KAFKA_NS);

        // the normal reconciliation path reports dependents, not NamespaceNotWatched
        awaitDependentsNotReady(console, "ConsoleIngress", "PrometheusDeployment");

        var reconciled = client.resources(Console.class)
                .inNamespace(KAFKA_NS)
                .withName(CONSOLE_NAME)
                .get();
        var ready = reconciled.getStatus().getCondition(Condition.Types.READY);
        assertNotNull(ready);
        assertEquals(Condition.Reasons.DEPENDENTS_NOT_READY, ready.getReason());
    }
}

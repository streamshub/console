package com.github.streamshub.console;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.ConsoleBuilder;
import com.github.streamshub.console.api.v1alpha1.status.Condition;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A per-controller namespaces setting takes precedence over the operator-wide
 * CONSOLE_WATCH_NAMESPACES setting, and the audit reports what the controller
 * actually watches.
 */
@QuarkusTest
@TestProfile(ConsoleReconcilerWatchedNamespacesOverrideTest.Profile.class)
class ConsoleReconcilerWatchedNamespacesOverrideTest extends ConsoleReconcilerTestBase {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.operator-sdk.controllers.consolereconciler.namespaces", CONSOLE_NS,
                    "quarkus.operator-sdk.namespaces", KAFKA_NS);
        }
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
    void perControllerOverrideWinsAndIsAudited() {
        var reconciled = createConsole(consoleBuilder(), CONSOLE_NS);

        // the controller watches CONSOLE_NS only, so the Console there reconciles
        awaitDependentsNotReady(reconciled, "ConsoleIngress", "PrometheusDeployment");

        // the Console in the operator-wide namespace is not watched by any controller
        var flagged = createConsole(consoleBuilder(), KAFKA_NS);

        await().ignoreException(NullPointerException.class).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var console = client.resources(Console.class)
                    .inNamespace(KAFKA_NS)
                    .withName(CONSOLE_NAME)
                    .get();

            var ready = console.getStatus().getCondition(Condition.Types.READY);
            assertEquals("False", ready.getStatus());
            assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());

            var reconciledReady = client.resources(Console.class)
                    .inNamespace(CONSOLE_NS)
                    .withName(CONSOLE_NAME)
                    .get()
                    .getStatus()
                    .getCondition(Condition.Types.READY);

            assertEquals(Condition.Reasons.DEPENDENTS_NOT_READY, reconciledReady.getReason());
        });
    }
}

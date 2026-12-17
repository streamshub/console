package io.streamshub.console;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.ConsoleBuilder;
import io.streamshub.console.api.v1alpha1.status.Condition;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * When a selector is configured, the audit only reports Consoles the operator's
 * controller selects, so several operator instances do not report each other's
 * Consoles.
 */
@QuarkusTest
@TestProfile(ConsoleReconcilerWatchedNamespacesSelectorTest.Profile.class)
class ConsoleReconcilerWatchedNamespacesSelectorTest extends ConsoleReconcilerTestBase {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.operator-sdk.namespaces", KAFKA_NS,
                    "console.selector", "team=a");
        }
    }

    private ConsoleBuilder consoleBuilder(String labelValue) {
        var metadata = labelValue == null
                ? new ObjectMetaBuilder().build()
                : new ObjectMetaBuilder().addToLabels("team", labelValue).build();

        return new ConsoleBuilder()
                .withMetadata(metadata)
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
    void consoleNotMatchingSelectorIsIgnored() {
        createConsole(consoleBuilder(null), CONSOLE_NS);

        await().atMost(Duration.ofSeconds(4))
                .pollInterval(Duration.ofMillis(250))
                .during(Duration.ofSeconds(3))
                .untilAsserted(() -> {
                    var console = client.resources(Console.class)
                            .inNamespace(CONSOLE_NS)
                            .withName(CONSOLE_NAME)
                            .get();

                    assertTrue(console.getStatus() == null
                            || console.getStatus().getConditions().stream()
                                    .noneMatch(c -> Condition.Reasons.NAMESPACE_NOT_WATCHED.equals(c.getReason())),
                            () -> "Unexpected conditions: " + console.getStatus());
                });
    }

    @Test
    void consoleMatchingSelectorIsFlagged() {
        createConsole(consoleBuilder("a"), CONSOLE_NS);

        await().ignoreException(NullPointerException.class).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var console = client.resources(Console.class)
                    .inNamespace(CONSOLE_NS)
                    .withName(CONSOLE_NAME)
                    .get();

            var ready = console.getStatus().getCondition(Condition.Types.READY);
            assertEquals("False", ready.getStatus());
            assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
        });
    }
}

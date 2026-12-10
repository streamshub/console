package io.streamshub.console;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.ConsoleBuilder;
import io.streamshub.console.dependents.ConsoleDeployment;
import io.streamshub.console.dependents.PrometheusDeployment;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicyPeerBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the interaction of the operator-wide default
 * ({@code console.network-policy.enabled}) with the {@code enabled} flag in the Console CR.
 */
@QuarkusTest
@TestProfile(ConsoleReconcilerNetworkPolicyDefaultEnabledTest.Profile.class)
class ConsoleReconcilerNetworkPolicyDefaultEnabledTest extends ConsoleReconcilerTestBase {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("console.network-policy.enabled", "true");
        }
    }

    @Test
    void testOperatorDefaultEnabledAppliesWhenCrEnabledUnset() {
        var consoleCR = createNetworkPolicyConsole(null);

        client.resource(consoleCR).create();
        awaitConsoleReady(consoleCR);

        assertNotNull(getNetworkPolicy("console"));
        assertNotNull(getNetworkPolicy("prometheus"));
    }

    @Test
    void testCrExplicitlyDisabledOverridesOperatorDefault() {
        var consoleCR = createNetworkPolicyConsole(false);

        client.resource(consoleCR).create();
        awaitConsoleReady(consoleCR);

        assertTrue(client.network().v1().networkPolicies().inNamespace(CONSOLE_NS).list().getItems().isEmpty(),
                "CR `enabled: false` must override the operator default");
    }

    private Console createNetworkPolicyConsole(Boolean networkPolicyEnabled) {
        return new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withName(CONSOLE_NAME)
                        .withNamespace(CONSOLE_NS)
                        .build())
                .withNewSpec()
                    .withHostname("console.example.com")
                    .withNewNetworking()
                        .withNewNetworkPolicy()
                            .withEnabled(networkPolicyEnabled)
                            .withNewIngress()
                                .withFrom(new NetworkPolicyPeerBuilder()
                                        .withNewNamespaceSelector()
                                            .withMatchLabels(Map.of("kubernetes.io/metadata.name", "my-ingress"))
                                        .endNamespaceSelector()
                                        .build())
                            .endIngress()
                        .endNetworkPolicy()
                    .endNetworking()
                    .addNewKafkaCluster()
                        .withName(kafkaCR.getMetadata().getName())
                        .withNamespace(kafkaCR.getMetadata().getNamespace())
                        .withListener(kafkaCR.getSpec().getKafka().getListeners().get(0).getName())
                    .endKafkaCluster()
                .endSpec()
                .build();
    }

    private void awaitConsoleReady(Console consoleCR) {
        awaitDependentsNotReady(consoleCR, "ConsoleDeployment", "PrometheusDeployment");
        setDeploymentReady(consoleCR, PrometheusDeployment.NAME);
        awaitDependentsNotReady(consoleCR, "ConsoleDeployment");
        setDeploymentReady(consoleCR, ConsoleDeployment.NAME);
        awaitDependentsNotReady(consoleCR, "ConsoleIngress");
        setConsoleIngressReady(consoleCR);
        awaitReady(consoleCR);
    }

    private io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicy getNetworkPolicy(String app) {
        return client.network().v1().networkPolicies()
                .inNamespace(CONSOLE_NS)
                .withName(CONSOLE_NAME + "-" + app + "-network-policy")
                .get();
    }
}

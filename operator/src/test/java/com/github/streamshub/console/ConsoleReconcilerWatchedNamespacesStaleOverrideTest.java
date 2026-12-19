package com.github.streamshub.console;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Generated manifests used to set the per-controller namespaces to all namespaces. A value
 * matching the build-time default is not treated as an override, so the operator-wide
 * setting still applies when such a value is left behind.
 */
@QuarkusTest
@TestProfile(ConsoleReconcilerWatchedNamespacesStaleOverrideTest.Profile.class)
class ConsoleReconcilerWatchedNamespacesStaleOverrideTest extends ConsoleReconcilerTestBase {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.operator-sdk.controllers.consolereconciler.namespaces", "JOSDK_ALL_NAMESPACES",
                    "quarkus.operator-sdk.namespaces", KAFKA_NS);
        }
    }

    @Test
    void operatorWideSettingApplies() {
        var effective = operator.getRegisteredControllers().iterator().next()
                .getConfiguration()
                .getEffectiveNamespaces();

        assertEquals(Set.of(KAFKA_NS), effective);
    }
}

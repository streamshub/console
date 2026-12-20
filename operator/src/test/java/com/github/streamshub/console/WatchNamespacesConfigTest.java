package com.github.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

/**
 * Verifies how {@code CONSOLE_WATCH_NAMESPACES} is mapped onto the operator-wide
 * {@code quarkus.operator-sdk.namespaces} property in the {@code prod} profile.
 */
class WatchNamespacesConfigTest {

    private static final String PROPERTY = "quarkus.operator-sdk.namespaces";

    private static SmallRyeConfig config(String profile, Map<String, String> env) throws Exception {
        URL properties = Thread.currentThread().getContextClassLoader().getResource("application.properties");
        return new SmallRyeConfigBuilder()
                .withProfile(profile)
                .addDefaultInterceptors()
                .addDiscoveredInterceptors()
                .withSources(
                        new PropertiesConfigSource(properties),
                        new EnvConfigSource(env, 300))
                .build();
    }

    /**
     * Resolves the property as a list, which is how the Quarkus Operator SDK reads it. A
     * missing list makes it watch all namespaces, so null here means "fails open".
     */
    private static List<String> resolve(Map<String, String> env) throws Exception {
        return config("prod", env).getOptionalValues(PROPERTY, String.class).orElse(null);
    }

    @Test
    void unsetDefaultsToCurrent() throws Exception {
        assertEquals(List.of("JOSDK_WATCH_CURRENT"), resolve(Map.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", ",", " , ", ",," })
    void noNamespaceFailsClosed(String value) throws Exception {
        assertEquals(List.of("JOSDK_WATCH_CURRENT"), resolve(Map.of("CONSOLE_WATCH_NAMESPACES", value)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "a,b", "a, b", " a , b ", "a,,b", "a,b," })
    void listIsTrimmed(String value) throws Exception {
        assertEquals(List.of("a", "b"), resolve(Map.of("CONSOLE_WATCH_NAMESPACES", value)));
    }

    @Test
    void allNamespacesExplicit() throws Exception {
        assertEquals(List.of("JOSDK_ALL_NAMESPACES"),
                resolve(Map.of("CONSOLE_WATCH_NAMESPACES", "JOSDK_ALL_NAMESPACES")));
    }

    @Test
    void testProfileUnaffected() throws Exception {
        assertTrue(config("test", Map.of()).getOptionalValue(PROPERTY, String.class).isEmpty());
    }
}

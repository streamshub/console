package io.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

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

    private static String resolve(Map<String, String> env) throws Exception {
        return config("prod", env).getOptionalValue(PROPERTY, String.class).orElse(null);
    }

    private static List<String> resolveList(Map<String, String> env) throws Exception {
        return config("prod", env).getValues(PROPERTY, String.class);
    }

    @Test
    void unsetDefaultsToCurrent() throws Exception {
        assertEquals("JOSDK_WATCH_CURRENT", resolve(Map.of()));
    }

    @Test
    void emptyFailsClosed() throws Exception {
        assertEquals("JOSDK_WATCH_CURRENT", resolve(Map.of("CONSOLE_WATCH_NAMESPACES", "")));
    }

    @Test
    void listPassesThrough() throws Exception {
        assertEquals("a,b", resolve(Map.of("CONSOLE_WATCH_NAMESPACES", "a,b")));
    }

    @Test
    void allNamespacesExplicit() throws Exception {
        assertEquals("JOSDK_ALL_NAMESPACES", resolve(Map.of("CONSOLE_WATCH_NAMESPACES", "JOSDK_ALL_NAMESPACES")));
    }

    @Test
    void listWithSpaces() throws Exception {
        // SmallRye does not trim list elements, so namespace names must be given without spaces
        assertEquals(List.of("a", " b"), resolveList(Map.of("CONSOLE_WATCH_NAMESPACES", "a, b")));
    }

    @Test
    void testProfileUnaffected() throws Exception {
        assertTrue(config("test", Map.of()).getOptionalValue(PROPERTY, String.class).isEmpty());
    }
}

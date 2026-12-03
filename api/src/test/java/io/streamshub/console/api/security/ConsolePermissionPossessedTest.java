package io.streamshub.console.api.security;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.streamshub.console.config.security.Privilege;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code namespace/name} resource-name matching semantics that KafkaProxy
 * authorization relies on.
 */
class ConsolePermissionPossessedTest {

    private static final String RESOURCE = "kafkaproxies";

    @Test
    void testExactNameDoesNotCrossNamespaces() {
        ConsolePermissionPossessed possessed = possessed("prod/a");

        assertTrue(possessed.implies(required("prod/a")));
        assertFalse(possessed.implies(required("staging/a")));
    }

    @Test
    void testNamespaceWildcardMatchesOnlyThatNamespace() {
        ConsolePermissionPossessed possessed = possessed("prod/*");

        assertTrue(possessed.implies(required("prod/a")));
        assertFalse(possessed.implies(required("prod-east/a")));
    }

    @Test
    void testPrefixWildcardMatchesSiblingNamespace() {
        // Documents the prod* vs prod/* footgun: a trailing '*' is a plain prefix match.
        ConsolePermissionPossessed possessed = possessed("prod*");

        assertTrue(possessed.implies(required("prod-east/a")));
    }

    @Test
    void testUniversalWildcardMatchesEverything() {
        ConsolePermissionPossessed possessed = possessed("*");

        assertTrue(possessed.implies(required("prod/a")));
        assertTrue(possessed.implies(required("staging/a")));
        assertTrue(possessed.implies(required(null)));
    }

    @Test
    void testRegexName() {
        ConsolePermissionPossessed possessed = possessed("/prod\\/proxy-.*/");

        assertTrue(possessed.implies(required("prod/proxy-a")));
        assertFalse(possessed.implies(required("prod-east/proxy-a")));
        assertFalse(possessed.implies(required("staging/proxy-a")));
    }

    @Test
    void testEmptyResourceNamesMatchesAnyNameAndTheListRequest() {
        ConsolePermissionPossessed possessed = possessed();

        assertTrue(possessed.implies(required("prod/a")));
        assertTrue(possessed.implies(required("staging/a")));
        assertTrue(possessed.implies(required(null)));
    }

    @Test
    void testNamedResourceGrantsTheListRequestButFiltersItems() {
        ConsolePermissionPossessed possessed = possessed("prod/a");

        // No resource name in the request => list endpoint. Granted here, items are
        // filtered later by PermissionService.permitted(...).
        assertTrue(possessed.implies(required(null)));
    }

    private static ConsolePermissionPossessed possessed(String... resourceNames) {
        return new ConsolePermissionPossessed(RESOURCE, List.of(resourceNames), Privilege.LIST);
    }

    private static ConsolePermissionRequired required(String resourceName) {
        return new ConsolePermissionRequired(RESOURCE, null, resourceName, null, Privilege.LIST);
    }
}

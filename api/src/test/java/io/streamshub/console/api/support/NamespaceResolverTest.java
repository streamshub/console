package io.streamshub.console.api.support;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.streamshub.console.config.AutodiscoveryConfig;
import io.streamshub.console.config.AutodiscoveryConfigBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NamespaceResolverTest {

    @Test
    void testNullConfigResolvesToEmpty() {
        assertEquals(List.of(), NamespaceResolver.resolve(null));
    }

    @Test
    void testDisabledConfigResolvesToEmpty() {
        AutodiscoveryConfig config = new AutodiscoveryConfigBuilder().withNamespaces(List.of()).build();
        assertEquals(List.of(), NamespaceResolver.resolve(config));
    }

    @Test
    void testWildcardPassesThrough() {
        AutodiscoveryConfig config = new AutodiscoveryConfigBuilder()
                .withNamespaces(List.of(AutodiscoveryConfig.ALL_NAMESPACES))
                .build();
        assertEquals(List.of("*"), NamespaceResolver.resolve(config));
    }

    @Test
    void testSpecificNamespacesArePreserved() {
        AutodiscoveryConfig config = new AutodiscoveryConfigBuilder()
                .withNamespaces(List.of("ns1", "ns2"))
                .build();
        assertEquals(List.of("ns1", "ns2"), NamespaceResolver.resolve(config));
    }

    @Test
    void testDuplicateNamespacesAreDeduplicated() {
        AutodiscoveryConfig config = new AutodiscoveryConfigBuilder()
                .withNamespaces(List.of("ns1", "ns1"))
                .build();
        assertEquals(List.of("ns1"), NamespaceResolver.resolve(config));
    }

    @Test
    void testNullAndBlankNamespacesAreFiltered() {
        AutodiscoveryConfig config = new AutodiscoveryConfigBuilder()
                .withNamespaces(Arrays.asList(null, "", " ", "ns1"))
                .build();
        assertEquals(List.of("ns1"), NamespaceResolver.resolve(config));
    }
}

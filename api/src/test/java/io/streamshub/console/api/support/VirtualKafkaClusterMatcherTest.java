package io.streamshub.console.api.support;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.ingresses.LoadBalancerIngressPointsBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VirtualKafkaClusterMatcherTest {

    @Test
    void normalizeIsCaseInsensitiveAndTrims() {
        assertEquals("vkc-bootstrap.ns.svc:9092", VirtualKafkaClusterMatcher.normalize("  VKC-Bootstrap.NS.SVC:9092  "));
    }

    @Test
    void normalizeTreatsSvcClusterLocalAsEquivalentToSvc() {
        assertEquals(
                VirtualKafkaClusterMatcher.normalize("vkc-bootstrap.ns.svc:9092"),
                VirtualKafkaClusterMatcher.normalize("vkc-bootstrap.ns.svc.cluster.local:9092"));
    }

    @Test
    void normalizeKeepsBracketedIpv6Hosts() {
        assertEquals("[2001:db8::1]:9092", VirtualKafkaClusterMatcher.normalize("[2001:db8::1]:9092"));
    }

    @Test
    void normalizeReturnsNullForBlankEntries() {
        assertEquals(null, VirtualKafkaClusterMatcher.normalize(null));
        assertEquals(null, VirtualKafkaClusterMatcher.normalize("   "));
    }

    @Test
    void configuredBootstrapAddressesSplitsCommaSeparatedListAndDeduplicates() {
        assertEquals(
                List.of("a.ns.svc:9092", "b.ns.svc:9092"),
                VirtualKafkaClusterMatcher.configuredBootstrapAddresses("a.ns.svc:9092, B.NS.SVC:9092 , a.ns.svc:9092"));
    }

    @Test
    void configuredBootstrapAddressesReturnsEmptyForNull() {
        assertTrue(VirtualKafkaClusterMatcher.configuredBootstrapAddresses(null).isEmpty());
    }

    @Test
    void indexKeysContainOneNormalizedAddressPerIngress() {
        var vkc = vkcWithIngresses("first.ns.svc:9092", "Second.NS.SVC.cluster.local:9292");

        assertEquals(
                List.of("first.ns.svc:9092", "second.ns.svc:9292"),
                VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(vkc));
    }

    @Test
    void indexKeysMatchConfiguredAddressesAcrossNormalization() {
        var vkc = vkcWithIngress("VKC-Bootstrap.NS.SVC.cluster.local:9092");
        var configured = VirtualKafkaClusterMatcher.configuredBootstrapAddresses("vkc-bootstrap.ns.svc:9092");

        assertTrue(VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(vkc).containsAll(configured));
    }

    @Test
    void indexKeysIgnoreIngressesWithoutReportedBootstrapServer() {
        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .withNewStatus()
                    .addNewIngress().withName("pending-ingress").endIngress()
                    .addNewIngress().withName("ready-ingress").withBootstrapServer("ready.ns.svc:9092").endIngress()
                .endStatus()
                .build();

        assertEquals(List.of("ready.ns.svc:9092"), VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(vkc));
    }

    @Test
    void indexKeysIgnoreLoadBalancerIngressPoints() {
        // Load balancer ingress points are deliberately not match candidates: a loadBalancer
        // ingress may be shared by several virtual clusters reporting the same address
        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .withNewStatus()
                    .addNewIngress()
                        .withName("test-ingress")
                        .withBootstrapServer("vkc-bootstrap.ns.svc:9092")
                        .withLoadBalancerIngressPoints(List.of(new LoadBalancerIngressPointsBuilder()
                                .withHostname("shared-lb.example.com")
                                .withIp("203.0.113.5")
                                .build()))
                    .endIngress()
                .endStatus()
                .build();

        assertEquals(List.of("vkc-bootstrap.ns.svc:9092"), VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(vkc));
    }

    @Test
    void indexKeysAreEmptyWithoutStatusOrIngresses() {
        var noStatus = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .build();

        assertTrue(VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(noStatus).isEmpty());
        assertTrue(VirtualKafkaClusterMatcher.bootstrapServerIndexKeys(null).isEmpty());
    }

    private static VirtualKafkaCluster vkcWithIngress(String bootstrapServer) {
        return vkcWithIngresses(bootstrapServer);
    }

    private static VirtualKafkaCluster vkcWithIngresses(String... bootstrapServers) {
        var builder = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .withNewStatus();

        for (int i = 0; i < bootstrapServers.length; i++) {
            builder = builder.addNewIngress()
                    .withName("ingress-" + i)
                    .withBootstrapServer(bootstrapServers[i])
            .endIngress();
        }

        return builder.endStatus().build();
    }
}

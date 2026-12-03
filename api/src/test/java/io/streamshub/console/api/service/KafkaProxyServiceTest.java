package io.streamshub.console.api.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.api.model.kafkaproxy.Proxy;
import io.streamshub.console.api.support.FieldFilter;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceRequirements;
import io.fabric8.kubernetes.api.model.ResourceRequirementsBuilder;
import io.kroxylicious.kubernetes.api.common.Condition;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxySpec;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyStatus;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.Infrastructure;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.infrastructure.ProxyContainer;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxystatus.Clusters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit coverage for the KafkaProxy CR to API model mapping, including the optional
 * spec/status cases that the integration tests do not exercise.
 */
class KafkaProxyServiceTest {

    static final String NS = "prod";
    static final String NAME = "proxy-a";

    KafkaProxyService service;

    @BeforeEach
    void setup() {
        service = new KafkaProxyService();
        service.fieldFilter = new FieldFilter();
        withFields(Proxy.Fields.NAME);
    }

    @Test
    void testNullSpecAndStatusMapToNullAttributes() {
        Proxy proxy = service.map(proxy());

        assertEquals(NAME, proxy.name());
        assertEquals(NS, proxy.namespace());
        assertNull(proxy.conditions());
        assertNull(proxy.replicas());
        assertNull(proxy.virtualClusters());
        assertNull(proxy.resources());
        assertNull(proxy.serviceAccountName());
        assertNull(proxy.manifest());
    }

    @Test
    void testStatusConditionsAndVirtualClusters() {
        KafkaProxy cr = proxy();
        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setReplicas(2);
        status.setConditions(List.of(
                condition(Condition.Type.Ready, Condition.Status.TRUE),
                condition(Condition.Type.Accepted, Condition.Status.TRUE)));
        status.setClusters(List.of(
                cluster("vc-ready", condition(Condition.Type.Ready, Condition.Status.TRUE)),
                cluster("vc-not-ready", condition(Condition.Type.Ready, Condition.Status.FALSE)),
                cluster("vc-no-conditions", null)));
        cr.setStatus(status);

        Proxy proxy = service.map(cr);

        assertEquals(2, proxy.replicas());
        assertEquals(2, proxy.conditions().size());
        assertEquals("Ready", proxy.conditions().get(0).type());
        assertEquals("True", proxy.conditions().get(0).status());
        assertEquals("2026-12-03T00:00:00Z", proxy.conditions().get(0).lastTransitionTime());

        assertEquals(3, proxy.virtualClusters().size());
        assertTrue(proxy.virtualClusters().get(0).ready());
        assertFalse(proxy.virtualClusters().get(1).ready());
        assertNull(proxy.virtualClusters().get(2).ready());
    }

    @Test
    void testVirtualClusterWithoutReadyConditionIsNotReady() {
        KafkaProxy cr = proxy();
        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setClusters(List.of(
                cluster("vc-accepted", condition(Condition.Type.Accepted, Condition.Status.TRUE))));
        cr.setStatus(status);

        Proxy proxy = service.map(cr);

        assertEquals(1, proxy.virtualClusters().size());
        assertFalse(proxy.virtualClusters().get(0).ready());
    }

    @Test
    void testEmptyClustersMapsToEmptyList() {
        KafkaProxy cr = proxy();
        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setClusters(List.of());
        cr.setStatus(status);

        Proxy proxy = service.map(cr);

        assertNotNull(proxy.virtualClusters());
        assertTrue(proxy.virtualClusters().isEmpty());
    }

    @Test
    void testStatusPresentWithNullConditionsAndClusters() {
        KafkaProxy cr = proxy();
        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setReplicas(1);
        cr.setStatus(status);

        Proxy proxy = service.map(cr);

        assertEquals(1, proxy.replicas());
        // Absent lists are reported as null (unknown), not as empty
        assertNull(proxy.conditions());
        assertNull(proxy.virtualClusters());
    }

    @Test
    void testServiceAccountWithoutProxyContainer() {
        KafkaProxy cr = proxy();
        KafkaProxySpec spec = new KafkaProxySpec();
        Infrastructure infrastructure = new Infrastructure();
        infrastructure.setServiceAccountName("proxy-sa");
        spec.setInfrastructure(infrastructure);
        cr.setSpec(spec);

        Proxy proxy = service.map(cr);

        assertEquals("proxy-sa", proxy.serviceAccountName());
        assertNull(proxy.resources());
    }

    @Test
    void testLimitsOnly() {
        Proxy proxy = service.map(proxyWithResources(new ResourceRequirementsBuilder()
                .addToLimits("cpu", new Quantity("500m"))
                .addToLimits("memory", new Quantity("512Mi"))
                .build()));

        assertNotNull(proxy.resources());
        assertEquals("500m", proxy.resources().limits().cpu());
        assertEquals("512Mi", proxy.resources().limits().memory());
        assertNull(proxy.resources().requests());
    }

    @Test
    void testRequestsOnly() {
        Proxy proxy = service.map(proxyWithResources(new ResourceRequirementsBuilder()
                .addToRequests("cpu", new Quantity("250m"))
                .addToRequests("memory", new Quantity("256Mi"))
                .build()));

        assertNotNull(proxy.resources());
        assertNull(proxy.resources().limits());
        assertEquals("250m", proxy.resources().requests().cpu());
        assertEquals("256Mi", proxy.resources().requests().memory());
    }

    @Test
    void testNonCpuMemoryQuantitiesAreIgnored() {
        Proxy proxy = service.map(proxyWithResources(new ResourceRequirementsBuilder()
                .addToLimits("ephemeral-storage", new Quantity("1Gi"))
                .addToRequests("ephemeral-storage", new Quantity("1Gi"))
                .build()));

        assertNull(proxy.resources());
    }

    @Test
    void testManifestOnlyMappedWhenRequested() {
        withFields(Proxy.Fields.NAME);
        assertNull(service.map(proxy()).manifest());

        withFields(Proxy.Fields.NAME, Proxy.Fields.MANIFEST);
        Proxy proxy = service.map(proxy());
        assertNotNull(proxy.manifest());
        assertEquals("KafkaProxy", proxy.manifest().get("kind").asText());
        assertEquals(NAME, proxy.manifest().get("metadata").get("name").asText());
    }

    private void withFields(String... fields) {
        service.fieldFilter.setTypedFields(Map.of(Proxy.FIELDS_PARAM, List.of(fields)));
    }

    private KafkaProxy proxy() {
        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(new ObjectMetaBuilder()
                .withNamespace(NS)
                .withName(NAME)
                .build());
        return proxy;
    }

    private KafkaProxy proxyWithResources(ResourceRequirements requirements) {
        KafkaProxy cr = proxy();
        KafkaProxySpec spec = new KafkaProxySpec();
        Infrastructure infrastructure = new Infrastructure();
        ProxyContainer container = new ProxyContainer();
        container.setResources(requirements);
        infrastructure.setProxyContainer(container);
        spec.setInfrastructure(infrastructure);
        cr.setSpec(spec);
        return cr;
    }

    private Condition condition(Condition.Type type, Condition.Status status) {
        Condition condition = new Condition();
        condition.setType(type);
        condition.setStatus(status);
        condition.setLastTransitionTime(Instant.parse("2026-12-03T00:00:00Z"));
        condition.setObservedGeneration(1L);
        return condition;
    }

    private Clusters cluster(String name, Condition condition) {
        Clusters cluster = new Clusters();
        cluster.setName(name);
        cluster.setConditions(condition == null ? null : List.of(condition));
        return cluster;
    }
}

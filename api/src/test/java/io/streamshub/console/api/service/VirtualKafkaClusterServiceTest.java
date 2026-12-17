package io.streamshub.console.api.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.jboss.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.kroxylicious.kubernetes.api.common.Condition.Status;
import io.kroxylicious.kubernetes.api.common.Condition.Type;
import io.kroxylicious.kubernetes.api.common.ConditionBuilder;
import io.kroxylicious.kubernetes.api.common.Protocol;
import io.kroxylicious.kubernetes.api.common.StrimziKafkaRefBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaServiceBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.Ingresses;
import io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.IngressesBuilder;
import io.strimzi.api.kafka.model.kafka.Kafka;
import io.strimzi.api.kafka.model.kafka.KafkaBuilder;
import io.streamshub.console.api.model.Condition;
import io.streamshub.console.api.model.Gateway;
import io.streamshub.console.api.model.KafkaCluster;
import io.streamshub.console.api.model.TargetCluster;
import io.streamshub.console.api.model.jsonapi.JsonApiError;
import io.streamshub.console.api.security.PermissionService;
import io.streamshub.console.api.support.ContextualExecutorProvider;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.KroxyliciousResourceReader;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Covers the virtual cluster data assembled from a VirtualKafkaCluster and its reads:
 * the per-request proxy reads, the Ready/NotReady status rule, the pass-through
 * conditions, the gateways, the explanatory condition when no VKC can be read, and
 * the matching of a target KafkaService to a console cluster.
 */
class VirtualKafkaClusterServiceTest {

    static final Instant TRANSITION_TIME = Instant.parse("2026-12-17T10:00:00Z");
    static final String READY = VirtualKafkaClusterService.READY;
    static final String NOT_READY = VirtualKafkaClusterService.NOT_READY;

    Logger logger;
    KubernetesClient k8s;
    KroxyliciousResourceService kroxyliciousResourceService;
    ContextualExecutorProvider executorProvider;
    PermissionService permissionService;
    Map<String, KafkaContext> kafkaContexts;
    KroxyliciousResourceReader reader;
    VirtualKafkaClusterService service;
    ExecutorService pool;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        logger = mock(Logger.class);
        k8s = mock(KubernetesClient.class);
        kroxyliciousResourceService = mock(KroxyliciousResourceService.class);
        executorProvider = mock(ContextualExecutorProvider.class);
        permissionService = mock(PermissionService.class);
        kafkaContexts = new HashMap<>();
        reader = mock(KroxyliciousResourceReader.class);

        when(executorProvider.currentContextExecutor()).thenReturn(Runnable::run);
        when(permissionService.permitted(any(), any(Privilege.class), anyString())).thenReturn(true);
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(any())).thenReturn(Optional.empty());

        service = new VirtualKafkaClusterService();
        service.logger = logger;
        service.k8s = k8s;
        service.kroxyliciousResourceService = kroxyliciousResourceService;
        service.executorProvider = executorProvider;
        service.permissionService = permissionService;
        service.kafkaContexts = kafkaContexts;
        service.reader = reader;
    }

    @AfterEach
    void tearDown() {
        if (pool != null) {
            pool.shutdown();
            pool = null;
        }
    }

    static io.kroxylicious.kubernetes.api.common.Condition kroxyCondition(Type type, Status status) {
        return kroxyCondition(type, status, type.getValue(), "");
    }

    static io.kroxylicious.kubernetes.api.common.Condition kroxyCondition(Type type, Status status, String reason, String message) {
        return new ConditionBuilder()
                .withType(type)
                .withStatus(status)
                .withReason(reason)
                .withMessage(message)
                .withLastTransitionTime(TRANSITION_TIME)
                .withObservedGeneration(1L)
                .build();
    }

    static VirtualKafkaClusterBuilder vkcBuilder(String namespace, String name, String proxyName, String serviceName) {
        var builder = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata();

        if (proxyName != null || serviceName != null) {
            var spec = builder.withNewSpec();

            if (proxyName != null) {
                spec.withNewProxyRef().withName(proxyName).endProxyRef();
            }

            if (serviceName != null) {
                spec.withNewTargetKafkaServiceRef().withName(serviceName).endTargetKafkaServiceRef();
            }

            spec.endSpec();
        }

        return builder;
    }

    static VirtualKafkaCluster vkc(String namespace, String name, String proxyName, String serviceName) {
        return vkcBuilder(namespace, name, proxyName, serviceName).build();
    }

    static VirtualKafkaCluster acceptedVkc() {
        var builder = vkcBuilder("ns", "vc", "p", "svc").withNewStatus()
                .addToConditions(kroxyCondition(Type.Accepted, Status.TRUE),
                        kroxyCondition(Type.ResolvedRefs, Status.TRUE));

        return builder.endStatus().build();
    }

    static VirtualKafkaCluster vkcWithConditions(io.kroxylicious.kubernetes.api.common.Condition... conditions) {
        var builder = vkcBuilder("ns", "vc", "p", "svc").withNewStatus()
                .addToConditions(conditions);

        return builder.endStatus().build();
    }

    static VirtualKafkaCluster vkcWithIngresses(Ingresses... ingresses) {
        var builder = vkcBuilder("ns", "vc", "p", "svc").withNewStatus()
                .addToIngresses(ingresses);

        return builder.endStatus().build();
    }

    static Ingresses ingress(String name, Protocol protocol, String bootstrapServer) {
        return new IngressesBuilder()
                .withName(name)
                .withProtocol(protocol)
                .withBootstrapServer(bootstrapServer)
                .build();
    }

    static KafkaProxy proxyWithReplicas(Integer replicas) {
        return new KafkaProxyBuilder()
                .withNewMetadata().withNamespace("ns").withName("p").endMetadata()
                .withNewStatus().withReplicas(replicas).endStatus()
                .build();
    }

    static KafkaProxy proxyWithEmptyStatus() {
        return new KafkaProxyBuilder()
                .withNewMetadata().withNamespace("ns").withName("p").endMetadata()
                .withNewStatus().endStatus()
                .build();
    }

    static KafkaProxy proxyWithoutStatus() {
        return new KafkaProxyBuilder()
                .withNewMetadata().withNamespace("ns").withName("p").endMetadata()
                .build();
    }

    static <T> KroxyliciousResourceReader.Result<T> found(T resource) {
        return new KroxyliciousResourceReader.Found<>(resource);
    }

    static <T> KroxyliciousResourceReader.Result<T> notFound() {
        return new KroxyliciousResourceReader.NotFound<>();
    }

    static <T> KroxyliciousResourceReader.Result<T> failed(RuntimeException cause) {
        return new KroxyliciousResourceReader.Failed<>(cause);
    }

    static KafkaService kafkaServiceByRef(String namespace, String name, String refName, String refNamespace) {
        return kafkaService(namespace, name, refName, refNamespace, null, null);
    }

    static KafkaService kafkaService(String namespace, String name, String refName, String refNamespace,
            String specBootstrap, String statusBootstrap) {

        var builder = new KafkaServiceBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata();

        var spec = builder.withNewSpec();

        if (refName != null) {
            var refBuilder = new StrimziKafkaRefBuilder()
                    .withNewRef().withName(refName).endRef()
                    .withListenerName("plain");

            if (refNamespace != null) {
                refBuilder.withNamespace(refNamespace);
            }

            spec.withStrimziKafkaRef(refBuilder.build());
        }

        if (specBootstrap != null) {
            spec.withBootstrapServers(specBootstrap);
        }

        spec.endSpec();

        if (statusBootstrap != null) {
            builder.withNewStatus().withBootstrapServers(statusBootstrap).endStatus();
        }

        return builder.build();
    }

    static KafkaService kafkaServiceByBootstrap(String namespace, String name, String specBootstrap, String statusBootstrap) {
        var builder = new KafkaServiceBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .withNewSpec().withBootstrapServers(specBootstrap).endSpec();

        if (statusBootstrap != null) {
            builder.withNewStatus().withBootstrapServers(statusBootstrap).endStatus();
        }

        return builder.build();
    }

    static Kafka strimziKafka(String namespace, String name) {
        return new KafkaBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .build();
    }

    KafkaContext context(String clusterId, ClusterKind kind, String bootstrapServers, Kafka resource) {
        KafkaContext context = mock(KafkaContext.class);
        KafkaClusterConfig config = new KafkaClusterConfig();
        config.setName(clusterId);
        config.setKind(kind);

        when(context.clusterId()).thenReturn(clusterId);
        when(context.clusterConfig()).thenReturn(config);
        when(context.configs(Admin.class)).thenReturn(bootstrapServers == null
                ? null
                : Map.of(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers));
        when(context.resource()).thenReturn(resource);

        kafkaContexts.put(clusterId, context);

        return context;
    }

    VirtualKafkaClusterService.Reads reads() {
        return service.startReads(List.of());
    }

    @Test
    void testStartReadsReadsEachDistinctProxyOnceAndResolvesEachContextOnce() {
        var vkcP1 = vkc("ns", "a", "p", "svc");
        var vkcP2 = vkc("ns", "b", "p", "svc");
        var vkcQ = vkc("ns", "c", "q", "svc");

        var c1 = context("c1", null, null, null);
        var c2 = context("c2", null, null, null);
        var c3 = context("c3", null, null, null);
        var c4 = context("c4", null, null, null);

        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1)).thenReturn(Optional.of(vkcP1));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c2)).thenReturn(Optional.of(vkcP2));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c3)).thenReturn(Optional.of(vkcQ));

        var virtualReads = service.startReads(List.of(c1, c2, c3, c4));

        verify(reader, times(1)).kafkaProxy("ns", "p");
        verify(reader, times(1)).kafkaProxy("ns", "q");
        verifyNoMoreInteractions(reader);

        assertEquals(Optional.of(vkcP1), virtualReads.vkc(c1));
        assertEquals(Optional.of(vkcP2), virtualReads.vkc(c2));
        assertEquals(Optional.of(vkcQ), virtualReads.vkc(c3));
        assertTrue(virtualReads.vkc(c4).isEmpty());

        verify(kroxyliciousResourceService, times(1)).resolveVirtualKafkaCluster(c1);
        verify(kroxyliciousResourceService, times(1)).resolveVirtualKafkaCluster(c2);
        verify(kroxyliciousResourceService, times(1)).resolveVirtualKafkaCluster(c3);
        verify(kroxyliciousResourceService, times(1)).resolveVirtualKafkaCluster(c4);
    }

    @Test
    void testProxyReadsOverlap() throws Exception {
        pool = Executors.newFixedThreadPool(2);
        when(executorProvider.currentContextExecutor()).thenReturn(pool::execute);

        var proxyP = proxyWithReplicas(1);
        var proxyQ = proxyWithReplicas(2);
        CountDownLatch both = new CountDownLatch(2);

        // Each read waits for both reads to be running; if the reads ran one
        // after the other, the wait would time out and return NotFound instead
        when(reader.kafkaProxy("ns", "p")).thenAnswer(invocation -> {
            both.countDown();
            return both.await(5, TimeUnit.SECONDS)
                    ? new KroxyliciousResourceReader.Found<>(proxyP)
                    : new KroxyliciousResourceReader.NotFound<KafkaProxy>();
        });
        when(reader.kafkaProxy("ns", "q")).thenAnswer(invocation -> {
            both.countDown();
            return both.await(5, TimeUnit.SECONDS)
                    ? new KroxyliciousResourceReader.Found<>(proxyQ)
                    : new KroxyliciousResourceReader.NotFound<KafkaProxy>();
        });

        var c1 = context("c1", null, null, null);
        var c2 = context("c2", null, null, null);
        var vkcP = vkc("ns", "a", "p", "svc");
        var vkcQ = vkc("ns", "b", "q", "svc");

        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1)).thenReturn(Optional.of(vkcP));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c2)).thenReturn(Optional.of(vkcQ));

        var virtualReads = service.startReads(List.of(c1, c2));

        var foundP = assertInstanceOf(KroxyliciousResourceReader.Found.class, virtualReads.proxy(vkcP));
        assertSame(proxyP, foundP.resource());
        var foundQ = assertInstanceOf(KroxyliciousResourceReader.Found.class, virtualReads.proxy(vkcQ));
        assertSame(proxyQ, foundQ.resource());
    }

    @Test
    void testSameProxyNameInDifferentNamespacesIsReadOnceEach() {
        var vkcOne = vkc("ns-1", "a", "p", "svc");
        var vkcTwo = vkc("ns-2", "b", "p", "svc");

        var c1 = context("c1", null, null, null);
        var c2 = context("c2", null, null, null);

        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1)).thenReturn(Optional.of(vkcOne));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c2)).thenReturn(Optional.of(vkcTwo));

        service.startReads(List.of(c1, c2));

        verify(reader, times(1)).kafkaProxy("ns-1", "p");
        verify(reader, times(1)).kafkaProxy("ns-2", "p");
        verifyNoMoreInteractions(reader);
    }

    @Test
    void testVkcWithoutProxyRefStartsNoReadAndProxyIsNull() {
        var noSpec = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withNamespace("ns").withName("a").endMetadata()
                .build();
        var noProxyRef = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withNamespace("ns").withName("b").endMetadata()
                .withNewSpec().withNewTargetKafkaServiceRef().withName("svc").endTargetKafkaServiceRef().endSpec()
                .build();

        var c1 = context("c1", null, null, null);
        var c2 = context("c2", null, null, null);

        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1)).thenReturn(Optional.of(noSpec));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c2)).thenReturn(Optional.of(noProxyRef));

        var virtualReads = service.startReads(List.of(c1, c2));

        verifyNoInteractions(reader);
        assertNull(virtualReads.proxy(noSpec));
        assertNull(virtualReads.proxy(noProxyRef));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("statusCases")
    void testStatus(String description, VirtualKafkaCluster vkc,
            KroxyliciousResourceReader.Result<KafkaProxy> proxy, String expected) {

        assertEquals(expected, VirtualKafkaClusterService.status(vkc, proxy));
    }

    static Stream<Arguments> statusCases() {
        return Stream.of(
                Arguments.of("accepted and resolved, one replica", acceptedVkc(), found(proxyWithReplicas(1)), READY),
                Arguments.of("accepted and resolved, two replicas", acceptedVkc(), found(proxyWithReplicas(2)), READY),
                Arguments.of("accepted and resolved, zero replicas",
                        acceptedVkc(), found(proxyWithReplicas(0)), NOT_READY),
                Arguments.of("accepted and resolved, replicas unset",
                        acceptedVkc(), found(proxyWithEmptyStatus()), NOT_READY),
                Arguments.of("accepted and resolved, proxy without status",
                        acceptedVkc(), found(proxyWithoutStatus()), NOT_READY),
                Arguments.of("accepted and resolved, proxy not found", acceptedVkc(), notFound(), NOT_READY),
                Arguments.of("accepted and resolved, proxy read forbidden",
                        acceptedVkc(), failed(new KubernetesClientException("forbidden", 403, null)), NOT_READY),
                Arguments.of("accepted and resolved, no proxy read at all", acceptedVkc(), null, NOT_READY),
                Arguments.of("not accepted",
                        vkcWithConditions(kroxyCondition(Type.Accepted, Status.FALSE),
                                kroxyCondition(Type.ResolvedRefs, Status.TRUE)),
                        found(proxyWithReplicas(1)), NOT_READY),
                Arguments.of("refs not resolved",
                        vkcWithConditions(kroxyCondition(Type.Accepted, Status.TRUE),
                                kroxyCondition(Type.ResolvedRefs, Status.FALSE)),
                        found(proxyWithReplicas(1)), NOT_READY),
                Arguments.of("accepted unknown",
                        vkcWithConditions(kroxyCondition(Type.Accepted, Status.UNKNOWN),
                                kroxyCondition(Type.ResolvedRefs, Status.TRUE)),
                        found(proxyWithReplicas(1)), NOT_READY),
                Arguments.of("resolved refs condition absent",
                        vkcWithConditions(kroxyCondition(Type.Accepted, Status.TRUE)),
                        found(proxyWithReplicas(1)), NOT_READY),
                Arguments.of("vkc without status",
                        vkc("ns", "vc", "p", "svc"), found(proxyWithReplicas(1)), NOT_READY));
    }

    @Test
    void testConditionsArePassedThroughUnchangedInVkcOrder() {
        var vkc = vkcWithConditions(
                kroxyCondition(Type.Accepted, Status.TRUE),
                kroxyCondition(Type.ResolvedRefs, Status.FALSE, "RefsNotFound", "KafkaService svc not found"),
                kroxyCondition(Type.DeprecationWarning, Status.TRUE));

        var conditions = VirtualKafkaClusterService.conditions(vkc);

        assertEquals(List.of(
                new Condition("True", "Accepted", "", "Accepted", "2026-12-17T10:00:00Z"),
                new Condition("False", "RefsNotFound", "KafkaService svc not found", "ResolvedRefs", "2026-12-17T10:00:00Z"),
                new Condition("True", "DeprecationWarning", "", "DeprecationWarning", "2026-12-17T10:00:00Z")),
                conditions);
    }

    @Test
    void testVkWithoutStatusHasNoConditionsAndNoGateways() {
        var vkc = vkc("ns", "vc", "p", "svc");

        assertEquals(List.of(), VirtualKafkaClusterService.conditions(vkc));
        assertEquals(List.of(), VirtualKafkaClusterService.gateways(vkc));
    }

    @Test
    void testGatewaysComeFromStatusIngressesInOrder() {
        var vkc = vkcWithIngresses(
                ingress("cluster-ip", Protocol.TCP, "a:9292"),
                ingress("load-balancer", Protocol.TLS, null));

        assertEquals(List.of(
                new Gateway("cluster-ip", "TCP", "a:9292"),
                new Gateway("load-balancer", "TLS", null)),
                VirtualKafkaClusterService.gateways(vkc));
    }

    @Test
    void testGatewaysEmptyWhenStatusHasNoIngresses() {
        var vkc = vkcWithConditions(kroxyCondition(Type.Accepted, Status.TRUE));

        assertEquals(List.of(), VirtualKafkaClusterService.gateways(vkc));
    }

    @Test
    void testGatewayProtocolNullWhenIngressDoesNotReportIt() {
        var vkc = vkcWithIngresses(ingress("cluster-ip", null, "a:9292"));

        assertEquals(List.of(new Gateway("cluster-ip", null, "a:9292")),
                VirtualKafkaClusterService.gateways(vkc));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unresolvedCases")
    void testUnresolvedCondition(String description, KroxyliciousResourceService.VirtualKafkaClusterProblem problem,
            String clusterNamespace, String expectedReason, String expectedMessage) {

        when(kroxyliciousResourceService.virtualKafkaClusterProblem()).thenReturn(problem);

        var cluster = KafkaCluster.fromId("vc-id");
        cluster.name("vc");
        cluster.namespace(clusterNamespace);

        service.addVirtualClusterData(cluster, Optional.empty(), reads());

        assertNull(cluster.status());
        assertNull(cluster.gateways());

        assertEquals(1, cluster.conditions().size());
        var condition = cluster.conditions().get(0);
        assertEquals("False", condition.status());
        assertEquals(expectedReason, condition.reason());
        assertEquals(expectedMessage, condition.message());
        assertEquals("VirtualKafkaClusterResolved", condition.type());
        assertNull(condition.lastTransitionTime());
    }

    static Stream<Arguments> unresolvedCases() {
        return Stream.of(
                Arguments.of("no informer", KroxyliciousResourceService.VirtualKafkaClusterProblem.UNAVAILABLE, "ns",
                        "VirtualKafkaClustersUnavailable",
                        "The console can't read VirtualKafkaCluster resources: the Kubernetes integration is disabled,"
                                + " or the Kroxylicious API was not served by the Kubernetes cluster when the console started"),
                Arguments.of("informer not readable", KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_READABLE, "ns",
                        "VirtualKafkaClustersNotReadable",
                        "The console can't currently read VirtualKafkaCluster resources, for example because it lacks"
                                + " permission to list and watch them; see the console server log"),
                Arguments.of("not found", KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_FOUND, "ns",
                        "VirtualKafkaClusterNotFound",
                        "No VirtualKafkaCluster ns/vc exists; a virtual cluster must be configured with the name and"
                                + " namespace of its VirtualKafkaCluster"),
                Arguments.of("not found, no namespace", KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_FOUND, null,
                        "VirtualKafkaClusterNotFound",
                        "No VirtualKafkaCluster vc exists; a virtual cluster must be configured with the name and"
                                + " namespace of its VirtualKafkaCluster"));
    }

    @Test
    void testUnresolvedDataReplacesStatusAndConditionsSetBefore() {
        when(kroxyliciousResourceService.virtualKafkaClusterProblem())
                .thenReturn(KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_FOUND);

        var cluster = KafkaCluster.fromId("vc-id");
        cluster.name("vc");
        cluster.namespace("ns");
        cluster.status(READY);
        cluster.conditions(List.of(new Condition("True", "Ready", "up", "Ready", "2026-12-17T10:00:00Z")));

        service.addVirtualClusterData(cluster, Optional.empty(), reads());

        assertNull(cluster.status());
        assertEquals(1, cluster.conditions().size());
        assertEquals("VirtualKafkaClusterResolved", cluster.conditions().get(0).type());
    }

    @Test
    void testForbiddenProxyReadWarnsOncePerDistinctProxyPerRequest() {
        when(reader.kafkaProxy("ns", "p"))
                .thenReturn(failed(new KubernetesClientException("forbidden", 403, null)));

        var c1 = context("c1", null, null, null);
        var c2 = context("c2", null, null, null);

        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1))
                .thenReturn(Optional.of(vkc("ns", "a", "p", "svc")));
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c2))
                .thenReturn(Optional.of(vkc("ns", "b", "p", "svc")));

        service.startReads(List.of(c1, c2));

        var format = ArgumentCaptor.forClass(String.class);
        verify(logger, times(1)).warnf(format.capture(), eq("ns"), eq("p"), anyString());
        assertTrue(format.getValue().contains("kafkaproxies.kroxylicious.io"));
    }

    @Test
    void testFailedProxyReadWarnsOnce() {
        when(reader.kafkaProxy("ns", "p")).thenReturn(failed(new IllegalStateException("boom")));

        var c1 = context("c1", null, null, null);
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1))
                .thenReturn(Optional.of(vkc("ns", "a", "p", "svc")));

        service.startReads(List.of(c1));

        verify(logger, times(1)).warnf(any(Throwable.class), anyString(), eq("ns"), eq("p"), anyString());
    }

    @Test
    void testMissingProxyIsNotWarned() {
        when(reader.kafkaProxy("ns", "p")).thenReturn(notFound());

        var c1 = context("c1", null, null, null);
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(c1))
                .thenReturn(Optional.of(vkc("ns", "a", "p", "svc")));

        service.startReads(List.of(c1));

        verify(logger, never()).warnf(anyString(), any(Object[].class));
        verify(logger, never()).warnf(any(Throwable.class), anyString(), any(Object[].class));
    }

    @Test
    void testTargetClusterMatchedByBackingStrimziKafka() {
        context("c1", ClusterKind.STRIMZI_KAFKA, null, strimziKafka("ns", "k"));

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc")).thenReturn(found(kafkaServiceByRef("ns", "svc", "k", null)));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals(1, targets.size());
        var target = targets.get(0);
        assertEquals("ns", target.namespace());
        assertEquals("svc", target.name());
        assertEquals("c1", target.clusterId().getPrimary());
    }

    @Test
    void testBackingStrimziKafkaMatchedByRefNamespaceNotServiceNamespace() {
        context("c1", ClusterKind.STRIMZI_KAFKA, null, strimziKafka("ns", "k"));
        context("c2", ClusterKind.STRIMZI_KAFKA, null, strimziKafka("other", "k"));

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc")).thenReturn(found(kafkaServiceByRef("ns", "svc", "k", "other")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c2", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testTargetClusterMatchedByNormalizedBootstrapAddress() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", null, "K.NS.SVC.cluster.local:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c1", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testBootstrapMatchUsesSpecWhenStatusIsMissingOrBlank() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");

        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", "k.ns.svc:9092", null)));
        assertEquals("c1", service.targetClusters(vkc, reads()).toCompletableFuture().join().get(0).clusterId().getPrimary());

        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", "k.ns.svc:9092", "  ")));
        assertEquals("c1", service.targetClusters(vkc, reads()).toCompletableFuture().join().get(0).clusterId().getPrimary());
    }

    @Test
    void testStatusBootstrapWinsOverSpecBootstrap() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", "other.example.com:9092", "k.ns.svc:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c1", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testBackingStrimziKafkaWinsOverBootstrapMatch() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);
        context("c2", ClusterKind.STRIMZI_KAFKA, null, strimziKafka("ns", "k"));

        var vkc = vkc("ns", "vc", "p", "svc");
        // The ref backs c2 while the status bootstrap address matches c1
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaService("ns", "svc", "k", null, null, "k.ns.svc:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c2", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testUnmatchedBackingStrimziKafkaFallsBackToBootstrapMatch() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");
        // The ref names a Kafka that no context is backed by; the spec bootstrap matches c1
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaService("ns", "svc", "nowhere", null, "k.ns.svc:9092", null)));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c1", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testVirtualClustersAreNeverMatchedAsTargets() {
        var vkc = vkc("ns", "vc", "p", "svc");

        var explicitVirtual = context("c1", ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER, "k.ns.svc:9092", strimziKafka("ns", "k"));
        var markedVirtual = context("c2", null, "k.ns.svc:9092", null);
        when(kroxyliciousResourceService.resolveVirtualKafkaCluster(markedVirtual)).thenReturn(Optional.of(vkc));
        context("c3", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", null, "k.ns.svc:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c3", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testLowestClusterIdWinsWhenSeveralContextsMatch() {
        context("c2", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", null, "K.NS.SVC.cluster.local:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals("c1", targets.get(0).clusterId().getPrimary());
    }

    @Test
    void testClusterIdNullWhenUserMayNotViewTheTarget() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);
        when(permissionService.permitted(ResourceTypes.Global.KAFKAS, Privilege.GET, "c1")).thenReturn(false);

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", null, "k.ns.svc:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertNull(targets.get(0).clusterId());
    }

    @Test
    void testClusterIdNullWhenNothingMatches() {
        context("c1", ClusterKind.STRIMZI_KAFKA, "k.ns.svc:9092", null);

        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(found(kafkaServiceByBootstrap("ns", "svc", null, "elsewhere.example.com:9092")));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertNull(targets.get(0).clusterId());
    }

    @Test
    void testMissingKafkaServiceGivesNullClusterIdWithoutWarning() {
        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc")).thenReturn(notFound());

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        assertEquals(List.of(new TargetCluster("ns", "svc", null)), targets);
        verify(logger, never()).warnf(anyString(), any(Object[].class));
        verify(logger, never()).warnf(any(Throwable.class), anyString(), any(Object[].class));
    }

    @Test
    void testForbiddenKafkaServiceReadGivesErrorInPlaceOfClusterId() {
        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc"))
                .thenReturn(failed(new KubernetesClientException("forbidden", 403, null)));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        JsonApiError error = targets.get(0).clusterId().getAlternate();
        assertEquals("403", error.getStatus());
        assertEquals("Unable to read KafkaService", error.getTitle());
        assertEquals("The console is not permitted to read this KafkaService", error.getDetail());
        assertEquals("error", error.meta("type"));

        var format = ArgumentCaptor.forClass(String.class);
        verify(logger, times(1)).warnf(format.capture(), eq("ns"), eq("svc"), anyString(), anyString());
        assertTrue(format.getValue().contains("kafkaservices.kroxylicious.io"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failedServiceReadCases")
    void testOtherFailedKafkaServiceReadGivesServerError(String description, RuntimeException cause) {
        var vkc = vkc("ns", "vc", "p", "svc");
        when(reader.kafkaService("ns", "svc")).thenReturn(failed(cause));

        var targets = service.targetClusters(vkc, reads()).toCompletableFuture().join();

        JsonApiError error = targets.get(0).clusterId().getAlternate();
        assertEquals("500", error.getStatus());
        assertEquals("Unable to read KafkaService", error.getTitle());
        assertEquals("The KafkaService could not be read", error.getDetail());

        verify(logger, times(1)).warnf(any(Throwable.class), anyString(), eq("ns"), eq("svc"), anyString());
    }

    static Stream<Arguments> failedServiceReadCases() {
        return Stream.of(
                Arguments.of("server error", new KubernetesClientException("boom", 500, null)),
                Arguments.of("other failure", new IllegalStateException("boom")));
    }

    @Test
    void testVkcWithoutTargetKafkaServiceRefReadsNothing() {
        var noSpec = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withNamespace("ns").withName("vc").endMetadata()
                .build();
        var noRef = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withNamespace("ns").withName("vc").endMetadata()
                .withNewSpec().withNewProxyRef().withName("p").endProxyRef().endSpec()
                .build();

        assertEquals(List.of(), service.targetClusters(noSpec, reads()).toCompletableFuture().join());
        assertEquals(List.of(), service.targetClusters(noRef, reads()).toCompletableFuture().join());
        verifyNoInteractions(reader);
    }
}

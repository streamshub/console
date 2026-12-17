package io.streamshub.console.api.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceBuilder;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.streamshub.console.api.model.jsonapi.JsonApiError;
import io.streamshub.console.api.model.kafkaproxy.ProxyFilter;
import io.streamshub.console.api.security.PermissionService;
import io.streamshub.console.api.support.ContextualExecutorProvider;
import io.streamshub.console.api.support.FieldFilter;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.KafkaProtocolFilterReader;
import io.streamshub.console.api.support.KubeManifest;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers the mapping of a virtual cluster's filter chain: chain order, restricted
 * entries, read errors carried in place of values, and the manifest permission gate.
 */
class ProxyFilterServiceTest {

    static final String NAMESPACE = "ns";
    static final String VKC_NAME = "filters-vkc";
    static final Map<String, Object> CONFIG_TEMPLATE = Map.of("rules", List.of("allow"));

    Logger logger;
    FieldFilter fieldFilter;
    PermissionService permissionService;
    KroxyliciousResourceService kroxyliciousService;
    KafkaContext kafkaContext;
    ContextualExecutorProvider executorProvider;
    KafkaProtocolFilterReader reader;
    ProxyFilterService service;
    ExecutorService pool;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        logger = mock(Logger.class);
        fieldFilter = new FieldFilter();
        permissionService = mock(PermissionService.class);
        kroxyliciousService = mock(KroxyliciousResourceService.class);
        kafkaContext = mock(KafkaContext.class);
        executorProvider = mock(ContextualExecutorProvider.class);
        reader = mock(KafkaProtocolFilterReader.class);

        when(executorProvider.currentContextExecutor()).thenReturn(Runnable::run);
        when(kafkaContext.clusterId()).thenReturn("c1");
        when(permissionService.permitted(any(), any(Privilege.class), anyString())).thenReturn(true);
        when(permissionService.<ProxyFilter>addPrivileges(any(), any())).thenAnswer(
                invocation -> UnaryOperator.identity());
        when(permissionService.forbidden(any(), any(), anyString()))
                .thenReturn(new ForbiddenException("Access denied: test"));

        service = new ProxyFilterService();
        service.logger = logger;
        service.fieldFilter = fieldFilter;
        service.permissionService = permissionService;
        service.kroxyliciousService = kroxyliciousService;
        service.kafkaContext = kafkaContext;
        service.executorProvider = executorProvider;
        service.reader = reader;
    }

    @AfterEach
    void tearDown() {
        if (pool != null) {
            pool.shutdown();
            pool = null;
        }
    }

    @Test
    void testChainEntriesInFilterRefsOrder() {
        VirtualKafkaCluster vkc = vkc("a", "b", "c");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        stubRead("b", found("b", "io.example.CustomFilter"));
        stubRead("c", found("c", "SaslInspection"));
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        List<ProxyFilter> filters = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join();

        assertEquals(3, filters.size());
        assertThat(filters.stream().map(ProxyFilter::name).toList(), is(List.of("a", "b", "c")));
        assertThat(filters.stream().map(ProxyFilter::getId).toList(),
                is(List.of(ProxyFilter.id(NAMESPACE, "a"), ProxyFilter.id(NAMESPACE, "b"), ProxyFilter.id(NAMESPACE, "c"))));
        assertThat(filters.stream().map(f -> f.filterType().getPrimary()).toList(),
                is(List.of("Authorization", "io.example.CustomFilter", "SaslInspection")));

        for (ProxyFilter filter : filters) {
            assertThat(filter.manifest(), nullValue());
        }
    }

    @Test
    void testChainOrderKeptWhenReadsFinishOutOfOrder() {
        pool = Executors.newFixedThreadPool(3);
        when(executorProvider.currentContextExecutor()).thenReturn(pool::execute);

        VirtualKafkaCluster vkc = vkc("a", "b", "c");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));

        List<String> readOrder = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latchA = new CountDownLatch(1);
        CountDownLatch latchB = new CountDownLatch(1);
        CountDownLatch latchC = new CountDownLatch(1);

        stubBlockingRead("a", latchA, readOrder);
        stubBlockingRead("b", latchB, readOrder);
        stubBlockingRead("c", latchC, readOrder);
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        CompletableFuture<List<ProxyFilter>> future = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture();

        // The reads are now blocked on the pool threads; release them in reverse order
        // so they genuinely finish c, b, a
        latchC.countDown();
        awaitReadCompleted(readOrder, "c");
        latchB.countDown();
        awaitReadCompleted(readOrder, "b");
        latchA.countDown();
        awaitReadCompleted(readOrder, "a");

        List<ProxyFilter> filters = future.join();

        assertThat(filters.stream().map(ProxyFilter::name).toList(), is(List.of("a", "b", "c")));
    }

    @Test
    void testVkcWithoutSpecOrFilterRefsYieldsEmptyChain() {
        VirtualKafkaCluster noSpec = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(VKC_NAME).withNamespace(NAMESPACE).endMetadata()
                .build();
        VirtualKafkaCluster noRefs = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(VKC_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                .endSpec()
                .build();
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(noSpec));
        assertTrue(service.listFilters(new LinkedHashMap<>()).toCompletableFuture().join().isEmpty());

        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(noRefs));
        assertTrue(service.listFilters(new LinkedHashMap<>()).toCompletableFuture().join().isEmpty());

        verify(reader, never()).read(anyString(), anyString());
    }

    @Test
    void testNoVirtualKafkaClusterYieldsNotFound() {
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.empty());
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        assertCompletesNotFound(() -> service.listFilters(new LinkedHashMap<>()));
        assertCompletesNotFound(() -> service.describeFilter(ProxyFilter.id(NAMESPACE, "a")));
    }

    @Test
    void testManifestIncludedWhenConfigsPermitted() {
        VirtualKafkaCluster vkc = vkc("a");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        GenericKubernetesResource resource = filterResource("a", "Authorization");
        when(reader.read(NAMESPACE, "a")).thenReturn(new KafkaProtocolFilterReader.Found(resource));
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "a"))
                .toCompletableFuture().join();

        var manifest = filter.manifest().getPrimary();
        assertEquals(KubeManifest.clean(resource), manifest);
        assertThat(manifest.get("status"), nullValue());
        assertThat(manifest.get("metadata").get("managedFields"), nullValue());
        assertThat(manifest.at("/spec/configTemplate/rules/0").asText(), is("allow"));
        assertThat(filter.filterType().getPrimary(), is("Authorization"));
    }

    @Test
    void testManifestForbiddenWithoutConfigsPrivilege() {
        VirtualKafkaCluster vkc = vkc("a");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        when(permissionService.permitted(eq(ResourceTypes.Kafka.FILTER_CONFIGS), eq(Privilege.GET), eq("a")))
                .thenReturn(false);
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "a"))
                .toCompletableFuture().join();

        JsonApiError error = filter.manifest().getAlternate();
        assertThat(error.getStatus(), is("403"));
        assertThat(error.getTitle(), is("Unable to describe filter manifest"));
        assertThat(error.getDetail(), startsWith("Access denied:"));
        assertThat(filter.filterType().getPrimary(), is("Authorization"));
    }

    @Test
    void testRestrictedEntryHidesFilterAndSkipsRead() {
        VirtualKafkaCluster vkc = vkc("a", "b", "c");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        stubRead("c", found("c", "SaslInspection"));
        when(permissionService.permitted(eq(ResourceTypes.Kafka.FILTERS), eq(Privilege.LIST), eq("b")))
                .thenReturn(false);
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        List<ProxyFilter> filters = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join();

        assertEquals(3, filters.size());
        ProxyFilter restricted = filters.get(1);
        assertThat(restricted.getId(), is("restricted-1"));
        assertThat(restricted.name(), nullValue());
        assertThat(restricted.filterType(), nullValue());
        assertThat(restricted.manifest(), nullValue());
        assertTrue(restricted.restricted());
        verify(reader, never()).read(NAMESPACE, "b");

        assertThat(filters.get(0).name(), is("a"));
        assertThat(filters.get(2).name(), is("c"));
    }

    @Test
    void testMissingReferencedFilterKeepsItsPosition() {
        VirtualKafkaCluster vkc = vkc("a", "b", "c");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        when(reader.read(NAMESPACE, "b")).thenReturn(new KafkaProtocolFilterReader.NotFound());
        stubRead("c", found("c", "SaslInspection"));
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        List<ProxyFilter> filters = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join();

        ProxyFilter missing = filters.get(1);
        assertThat(missing.name(), is("b"));
        assertThat(missing.getId(), is(ProxyFilter.id(NAMESPACE, "b")));
        JsonApiError error = missing.filterType().getAlternate();
        assertThat(error.getStatus(), is("404"));
        assertThat(error.getTitle(), is("Filter not found"));
        assertThat(error.getDetail(), is("KafkaProtocolFilter b in namespace ns, referenced by"
                + " VirtualKafkaCluster filters-vkc, does not exist"));
        verify(logger, never()).warnf(anyString(), any(Object[].class));
    }

    @Test
    void testMissingFilterErrorAlsoCarriedByManifest() {
        VirtualKafkaCluster vkc = vkc("b");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        when(reader.read(NAMESPACE, "b")).thenReturn(new KafkaProtocolFilterReader.NotFound());
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "b"))
                .toCompletableFuture().join();

        assertThat(filter.manifest().getAlternate().getStatus(), is("404"));
        assertThat(filter.manifest().getAlternate().getTitle(), is("Filter not found"));
    }

    @Test
    void testRefusedReadYieldsForbiddenEntryAndWarns() {
        VirtualKafkaCluster vkc = vkc("b");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        when(reader.read(NAMESPACE, "b")).thenReturn(new KafkaProtocolFilterReader.Failed(
                new KubernetesClientException("service account may not get", 403, null)));
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        ProxyFilter filter = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join().get(0);

        JsonApiError error = filter.filterType().getAlternate();
        assertThat(error.getStatus(), is("403"));
        assertThat(error.getTitle(), is("Unable to read filter"));
        assertThat(error.getDetail(), is("The console is not permitted to read this filter"));
        verify(logger, times(1)).warnf(anyString(), eq(NAMESPACE), eq("b"), eq(VKC_NAME), anyString());
    }

    @Test
    void testOtherReadFailuresYieldServerErrorAndWarn() {
        VirtualKafkaCluster vkc = vkc("a");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        when(reader.read(NAMESPACE, "a")).thenReturn(new KafkaProtocolFilterReader.Failed(
                new KubernetesClientException("boom", 500, null)));
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        ProxyFilter filter = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join().get(0);

        JsonApiError error = filter.filterType().getAlternate();
        assertThat(error.getStatus(), is("500"));
        assertThat(error.getTitle(), is("Unable to read filter"));
        assertThat(error.getDetail(), is("The filter could not be read"));
        verify(logger).warnf(any(Throwable.class), anyString(), eq(NAMESPACE), eq("a"), anyString());

        when(reader.read(NAMESPACE, "a")).thenReturn(new KafkaProtocolFilterReader.Failed(
                new IllegalStateException("boom")));

        filter = service.listFilters(new LinkedHashMap<>()).toCompletableFuture().join().get(0);

        assertThat(filter.filterType().getAlternate().getStatus(), is("500"));
        assertThat(filter.filterType().getAlternate().getDetail(), is("The filter could not be read"));
        verify(logger, times(2)).warnf(any(Throwable.class), anyString(), eq(NAMESPACE), eq("a"), anyString());
    }

    @Test
    void testMissingOrNonStringSpecTypeYieldsServerErrorAndWarns() {
        VirtualKafkaCluster vkc = vkc("a");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        GenericKubernetesResource noType = filterResource("a", null);
        when(reader.read(NAMESPACE, "a")).thenReturn(new KafkaProtocolFilterReader.Found(noType));
        requestFields(ProxyFilter.Fields.LIST_DEFAULT);

        ProxyFilter filter = service.listFilters(new LinkedHashMap<>())
                .toCompletableFuture().join().get(0);

        JsonApiError error = filter.filterType().getAlternate();
        assertThat(error.getStatus(), is("500"));
        assertThat(error.getTitle(), is("Unable to read filter"));
        assertThat(error.getDetail(), is("The filter has no spec.type"));
        verify(logger).warnf(anyString(), eq(NAMESPACE), eq("a"));

        GenericKubernetesResource numericType = filterResource("a", 42);
        when(reader.read(NAMESPACE, "a")).thenReturn(new KafkaProtocolFilterReader.Found(numericType));

        filter = service.listFilters(new LinkedHashMap<>()).toCompletableFuture().join().get(0);

        assertThat(filter.filterType().getAlternate().getDetail(), is("The filter has no spec.type"));
    }

    @Test
    void testForbiddenManifestTakesPrecedenceWithinManifestAttribute() {
        VirtualKafkaCluster vkc = vkc("b");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        when(reader.read(NAMESPACE, "b")).thenReturn(new KafkaProtocolFilterReader.Failed(
                new KubernetesClientException("forbidden", 403, null)));
        when(permissionService.permitted(eq(ResourceTypes.Kafka.FILTER_CONFIGS), eq(Privilege.GET), eq("b")))
                .thenReturn(false);
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "b"))
                .toCompletableFuture().join();

        // filterType holds the 403 read error, manifest holds the forbidden-manifest error
        assertThat(filter.filterType().getAlternate().getStatus(), is("403"));
        assertThat(filter.filterType().getAlternate().getDetail(),
                is("The console is not permitted to read this filter"));
        assertThat(filter.manifest().getAlternate().getStatus(), is("403"));
        assertThat(filter.manifest().getAlternate().getTitle(), is("Unable to describe filter manifest"));
    }

    @Test
    void testDescribeReturnsEntryAndValidatesTheReference() {
        VirtualKafkaCluster vkc = vkc("a", "b");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "a"))
                .toCompletableFuture().join();

        assertThat(filter.name(), is("a"));
        assertThat(filter.filterType().getPrimary(), is("Authorization"));
        assertThat(filter.manifest().getPrimary().get("spec").get("type").asText(), is("Authorization"));

        // Not referenced by the VKC
        assertCompletesNotFound(() -> service.describeFilter(ProxyFilter.id(NAMESPACE, "ghost")));
        // Another namespace
        assertCompletesNotFound(() -> service.describeFilter(ProxyFilter.id("other-ns", "a")));
        // Malformed id
        assertCompletesNotFound(() -> service.describeFilter("%%%"));

        verify(reader, never()).read(anyString(), eq("ghost"));
        verify(reader, never()).read(eq("other-ns"), anyString());
    }

    @Test
    void testDescribeOfMissingReferencedFilterReturnsEntry() {
        VirtualKafkaCluster vkc = vkc("a", "missing");
        when(kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)).thenReturn(Optional.of(vkc));
        stubRead("a", found("a", "Authorization"));
        when(reader.read(NAMESPACE, "missing")).thenReturn(new KafkaProtocolFilterReader.NotFound());
        requestFields(ProxyFilter.Fields.DESCRIBE_DEFAULT);

        ProxyFilter filter = service.describeFilter(ProxyFilter.id(NAMESPACE, "missing"))
                .toCompletableFuture().join();

        assertThat(filter.name(), is("missing"));
        assertThat(filter.filterType().getAlternate().getStatus(), is("404"));
    }

    private void requestFields(String fields) {
        List<String> requested = new ArrayList<>();

        for (String field : fields.split(",")) {
            requested.add(field.strip());
        }

        fieldFilter.setTypedFields(Map.of(ProxyFilter.FIELDS_PARAM, requested));
    }

    private void stubRead(String name, KafkaProtocolFilterReader.Result result) {
        when(reader.read(NAMESPACE, name)).thenReturn(result);
    }

    private void stubBlockingRead(String name, CountDownLatch latch, List<String> readOrder) {
        when(reader.read(NAMESPACE, name)).thenAnswer(invocation -> {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Read of filter " + name + " was never requested");
            }

            readOrder.add(name);
            return found(name, "type-of-" + name);
        });
    }

    private static void awaitReadCompleted(List<String> readOrder, String name) {
        await().atMost(10, TimeUnit.SECONDS).until(() -> readOrder.contains(name));
    }

    private KafkaProtocolFilterReader.Result found(String name, String type) {
        return new KafkaProtocolFilterReader.Found(filterResource(name, type));
    }

    private static GenericKubernetesResource filterResource(String name, Object type) {
        var spec = new LinkedHashMap<String, Object>();

        if (type != null) {
            spec.put("type", type);
        }

        spec.put("configTemplate", CONFIG_TEMPLATE);

        return new GenericKubernetesResourceBuilder()
                .withApiVersion("kroxylicious.io/v1alpha1")
                .withKind("KafkaProtocolFilter")
                .withNewMetadata().withName(name).withNamespace(NAMESPACE).endMetadata()
                .addToAdditionalProperties("spec", spec)
                .build();
    }

    private static VirtualKafkaCluster vkc(String... filterNames) {
        var builder = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(VKC_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef();

        for (String name : filterNames) {
            builder.addNewFilterRef().withName(name).endFilterRef();
        }

        return builder.endSpec().build();
    }

    /**
     * The service completes its stage with the not-found failure instead of throwing
     * synchronously, so the exception surfaces from {@code join} as the cause of a
     * {@link CompletionException}.
     */
    private static void assertCompletesNotFound(Supplier<CompletionStage<?>> stage) {
        var thrown = assertThrows(CompletionException.class, () -> stage.get().toCompletableFuture().join());

        assertInstanceOf(NotFoundException.class, thrown.getCause());
    }
}

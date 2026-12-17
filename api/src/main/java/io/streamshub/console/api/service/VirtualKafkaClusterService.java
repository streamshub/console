package io.streamshub.console.api.service;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.jboss.logging.Logger;

import io.streamshub.console.api.model.Condition;
import io.streamshub.console.api.model.Either;
import io.streamshub.console.api.model.Gateway;
import io.streamshub.console.api.model.KafkaCluster;
import io.streamshub.console.api.model.TargetCluster;
import io.streamshub.console.api.model.jsonapi.JsonApiError;
import io.streamshub.console.api.security.PermissionService;
import io.streamshub.console.api.support.ContextualExecutorProvider;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.KroxyliciousResourceReader;
import io.streamshub.console.api.support.VirtualKafkaClusterMatcher;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.support.RootCause;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.common.KafkaServiceRef;
import io.kroxylicious.kubernetes.api.common.ProxyRef;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyStatus;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaServiceSpec;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaServiceStatus;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterSpec;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterStatus;

/**
 * The VirtualKafkaCluster data of the virtual cluster endpoints: status, conditions,
 * gateways and the target Kafka clusters, read from the informer and single
 * {@code get} calls. Never caches: each request re-reads the resources it needs.
 */
@ApplicationScoped
public class VirtualKafkaClusterService {

    static final String READY = "Ready";
    static final String NOT_READY = "NotReady";
    static final String UNRESOLVED_TYPE = "VirtualKafkaClusterResolved";

    @Inject
    Logger logger;

    @Inject
    KubernetesClient k8s;

    @Inject
    KroxyliciousResourceService kroxyliciousResourceService;

    @Inject
    ContextualExecutorProvider executorProvider;

    @Inject
    PermissionService permissionService;

    @Inject
    /**
     * All Kafka contexts known to the application
     */
    Map<String, KafkaContext> kafkaContexts;

    KroxyliciousResourceReader reader;

    @PostConstruct
    void initialize() {
        reader = new KroxyliciousResourceReader(k8s);
    }

    /**
     * The virtual cluster data one request needs: the VirtualKafkaCluster resolved for each
     * Kafka context, and one KafkaProxy read per distinct managing proxy, all started
     * together so that the reads overlap.
     */
    public static final class Reads {
        private final Map<String, Optional<VirtualKafkaCluster>> vkcs;
        private final Map<String, CompletableFuture<KroxyliciousResourceReader.Result<KafkaProxy>>> proxies;
        final Executor executor;

        Reads(Map<String, Optional<VirtualKafkaCluster>> vkcs,
                Map<String, CompletableFuture<KroxyliciousResourceReader.Result<KafkaProxy>>> proxies,
                Executor executor) {
            this.vkcs = Map.copyOf(vkcs);
            this.proxies = Map.copyOf(proxies);
            this.executor = executor;
        }

        public Optional<VirtualKafkaCluster> vkc(KafkaContext context) {
            return vkcs.getOrDefault(context.clusterId(), Optional.empty());
        }

        /** @return the proxy read for this VKC (waiting for it), or null when the VKC names no proxy */
        KroxyliciousResourceReader.Result<KafkaProxy> proxy(VirtualKafkaCluster vkc) {
            return Optional.ofNullable(proxyKey(vkc))
                    .map(proxies::get)
                    .map(CompletableFuture::join)
                    .orElse(null);
        }
    }

    /**
     * Must be called on the request thread: the executor it captures carries the request context.
     */
    public Reads startReads(Collection<KafkaContext> contexts) {
        Executor executor = executorProvider.currentContextExecutor();
        Map<String, Optional<VirtualKafkaCluster>> vkcs = new HashMap<>();
        Map<String, CompletableFuture<KroxyliciousResourceReader.Result<KafkaProxy>>> proxies = new HashMap<>();

        for (KafkaContext context : contexts) {
            Optional<VirtualKafkaCluster> vkc = kroxyliciousResourceService.resolveVirtualKafkaCluster(context);
            vkcs.put(context.clusterId(), vkc);

            vkc.ifPresent(resolved -> {
                String key = proxyKey(resolved);

                if (key != null) {
                    String namespace = resolved.getMetadata().getNamespace();
                    String name = resolved.getSpec().getProxyRef().getName();
                    proxies.computeIfAbsent(key,
                            k -> CompletableFuture.supplyAsync(() -> readProxy(namespace, name), executor));
                }
            });
        }

        return new Reads(vkcs, proxies, executor);
    }

    static String proxyKey(VirtualKafkaCluster vkc) {
        return Optional.ofNullable(vkc.getSpec())
                .map(VirtualKafkaClusterSpec::getProxyRef)
                .map(ProxyRef::getName)
                .map(name -> Cache.namespaceKeyFunc(vkc.getMetadata().getNamespace(), name))
                .orElse(null);
    }

    KroxyliciousResourceReader.Result<KafkaProxy> readProxy(String namespace, String name) {
        var result = reader.kafkaProxy(namespace, name);

        if (result instanceof KroxyliciousResourceReader.Failed<KafkaProxy>(RuntimeException cause)) {
            String message = RootCause.of(cause).orElse(cause).getMessage();

            if (cause instanceof KubernetesClientException kce && kce.getCode() == 403) {
                logger.warnf("The console is not permitted to get KafkaProxy %s/%s, so the virtual clusters it"
                        + " manages are shown as NotReady; grant `get` on kafkaproxies.kroxylicious.io to the"
                        + " console-server service account: %s", namespace, name, message);
            } else {
                logger.warnf(cause, "Failed to get KafkaProxy %s/%s, so the virtual clusters it manages are"
                        + " shown as NotReady: %s", namespace, name, message);
            }
        } else if (result instanceof KroxyliciousResourceReader.NotFound<KafkaProxy>) {
            logger.debugf("KafkaProxy %s/%s does not exist", namespace, name);
        }

        return result;
    }

    /**
     * Sets status, conditions and gateways for a cluster whose kind is virtual. Overwrites
     * whatever was set before, including a null status when there is no VKC.
     */
    public void addVirtualClusterData(KafkaCluster cluster, Optional<VirtualKafkaCluster> vkc, Reads reads) {
        vkc.ifPresentOrElse(resolved -> {
            cluster.status(status(resolved, reads.proxy(resolved)));
            cluster.conditions(conditions(resolved));
            cluster.gateways(gateways(resolved));
        }, () -> {
            cluster.status(null);
            cluster.conditions(List.of(unresolvedCondition(cluster.namespace(), cluster.name())));
            cluster.gateways(null);
        });
    }

    static String status(VirtualKafkaCluster vkc, KroxyliciousResourceReader.Result<KafkaProxy> proxy) {
        var conditions = vkcConditions(vkc);
        boolean resolved = isTrue(conditions, io.kroxylicious.kubernetes.api.common.Condition.Type.Accepted)
                && isTrue(conditions, io.kroxylicious.kubernetes.api.common.Condition.Type.ResolvedRefs);
        return resolved && proxyServing(proxy) ? READY : NOT_READY;
    }

    static boolean proxyServing(KroxyliciousResourceReader.Result<KafkaProxy> proxy) {
        return proxy instanceof KroxyliciousResourceReader.Found<KafkaProxy>(KafkaProxy found)
                && Optional.ofNullable(found.getStatus())
                        .map(KafkaProxyStatus::getReplicas)
                        .filter(replicas -> replicas >= 1)
                        .isPresent();
    }

    static boolean isTrue(List<io.kroxylicious.kubernetes.api.common.Condition> conditions,
            io.kroxylicious.kubernetes.api.common.Condition.Type type) {
        return conditions.stream().anyMatch(c -> c.getType() == type
                && c.getStatus() == io.kroxylicious.kubernetes.api.common.Condition.Status.TRUE);
    }

    static List<io.kroxylicious.kubernetes.api.common.Condition> vkcConditions(VirtualKafkaCluster vkc) {
        return Optional.ofNullable(vkc.getStatus())
                .map(VirtualKafkaClusterStatus::getConditions)
                .orElseGet(List::of);
    }

    static List<Condition> conditions(VirtualKafkaCluster vkc) {
        return vkcConditions(vkc).stream().map(Condition::new).toList();
    }

    static List<Gateway> gateways(VirtualKafkaCluster vkc) {
        return Optional.ofNullable(vkc.getStatus())
                .map(VirtualKafkaClusterStatus::getIngresses)
                .orElseGet(List::of)
                .stream()
                .map(Gateway::fromIngress)
                .toList();
    }

    Condition unresolvedCondition(String namespace, String name) {
        return switch (kroxyliciousResourceService.virtualKafkaClusterProblem()) {
            case UNAVAILABLE -> new Condition("False", "VirtualKafkaClustersUnavailable",
                    "The console can't read VirtualKafkaCluster resources: the Kubernetes integration is disabled,"
                            + " or the Kroxylicious API was not served by the Kubernetes cluster when the console started",
                    UNRESOLVED_TYPE, null);
            case NOT_READABLE -> new Condition("False", "VirtualKafkaClustersNotReadable",
                    "The console can't currently read VirtualKafkaCluster resources, for example because it lacks"
                            + " permission to list and watch them; see the console server log",
                    UNRESOLVED_TYPE, null);
            case NOT_FOUND -> new Condition("False", "VirtualKafkaClusterNotFound",
                    ("No VirtualKafkaCluster %s exists; a virtual cluster must be configured with the name and"
                            + " namespace of its VirtualKafkaCluster").formatted(Cache.namespaceKeyFunc(namespace, name)),
                    UNRESOLVED_TYPE, null);
        };
    }

    /**
     * One entry per KafkaService the VKC targets (one today), read in parallel and returned in
     * the VKC's order.
     */
    public CompletionStage<List<TargetCluster>> targetClusters(VirtualKafkaCluster vkc, Reads reads) {
        String namespace = vkc.getMetadata().getNamespace();
        List<String> names = Optional.ofNullable(vkc.getSpec())
                .map(VirtualKafkaClusterSpec::getTargetKafkaServiceRef)
                .map(KafkaServiceRef::getName)
                .map(List::of)
                .orElseGet(List::of);

        List<CompletableFuture<TargetCluster>> entries = names.stream()
                .map(name -> CompletableFuture.supplyAsync(() -> reader.kafkaService(namespace, name), reads.executor)
                        .thenApplyAsync(result -> targetCluster(vkc, namespace, name, result), reads.executor))
                .toList();

        return CompletableFuture.allOf(entries.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> entries.stream().map(CompletableFuture::join).toList());
    }

    TargetCluster targetCluster(VirtualKafkaCluster vkc, String namespace, String name,
            KroxyliciousResourceReader.Result<KafkaService> result) {

        return switch (result) {
            case KroxyliciousResourceReader.Found<KafkaService>(KafkaService service) ->
                new TargetCluster(namespace, name, matchClusterId(service)
                        .filter(id -> permissionService.permitted(ResourceTypes.Global.KAFKAS, Privilege.GET, id))
                        .map(id -> Either.<String, JsonApiError>of(id))
                        .orElse(null));
            case KroxyliciousResourceReader.NotFound<KafkaService>() -> {
                logger.debugf("KafkaService %s/%s targeted by VirtualKafkaCluster %s does not exist",
                        namespace, name, vkc.getMetadata().getName());
                yield new TargetCluster(namespace, name, null);
            }
            case KroxyliciousResourceReader.Failed<KafkaService>(RuntimeException cause) -> {
                String message = RootCause.of(cause).orElse(cause).getMessage();
                JsonApiError error;

                if (cause instanceof KubernetesClientException kce && kce.getCode() == 403) {
                    logger.warnf("The console is not permitted to get KafkaService %s/%s (targeted by"
                            + " VirtualKafkaCluster %s); grant `get` on kafkaservices.kroxylicious.io to the"
                            + " console-server service account: %s", namespace, name, vkc.getMetadata().getName(), message);
                    error = TargetCluster.error("403", "Unable to read KafkaService",
                            "The console is not permitted to read this KafkaService");
                } else {
                    logger.warnf(cause, "Failed to get KafkaService %s/%s: %s", namespace, name, message);
                    error = TargetCluster.error("500", "Unable to read KafkaService",
                            "The KafkaService could not be read");
                }

                yield new TargetCluster(namespace, name, Either.ofAlternate(error));
            }
        };
    }

    /**
     * The console cluster behind a KafkaService: the one backed by its strimziKafkaRef Strimzi
     * Kafka, otherwise one whose configured bootstrap servers share an address with the
     * KafkaService's. Never a virtual cluster. Ties go to the lowest cluster id.
     */
    Optional<String> matchClusterId(KafkaService service) {
        List<KafkaContext> candidates = kafkaContexts.values().stream()
                .filter(context -> !isVirtual(context))
                .sorted(Comparator.comparing(KafkaContext::clusterId))
                .toList();

        return backingCluster(service, candidates)
                .or(() -> bootstrapCluster(service, candidates))
                .map(KafkaContext::clusterId);
    }

    static Optional<KafkaContext> backingCluster(KafkaService service, List<KafkaContext> candidates) {
        return Optional.ofNullable(service.getSpec())
                .map(KafkaServiceSpec::getStrimziKafkaRef)
                .filter(ref -> ref.getRef() != null && ref.getRef().getName() != null)
                .flatMap(ref -> {
                    String namespace = Optional.ofNullable(ref.getNamespace())
                            .orElse(service.getMetadata().getNamespace());
                    String key = Cache.namespaceKeyFunc(namespace, ref.getRef().getName());

                    return candidates.stream()
                            .filter(context -> context.resource() != null)
                            .filter(context -> key.equals(Cache.metaNamespaceKeyFunc(context.resource())))
                            .findFirst();
                });
    }

    static Optional<KafkaContext> bootstrapCluster(KafkaService service, List<KafkaContext> candidates) {
        String bootstrapServers = Optional.ofNullable(service.getStatus())
                .map(KafkaServiceStatus::getBootstrapServers)
                .filter(Predicate.not(String::isBlank))
                .or(() -> Optional.ofNullable(service.getSpec()).map(KafkaServiceSpec::getBootstrapServers))
                .orElse(null);
        List<String> addresses = VirtualKafkaClusterMatcher.configuredBootstrapAddresses(bootstrapServers);

        if (addresses.isEmpty()) {
            return Optional.empty();
        }

        return candidates.stream()
                .filter(context -> configuredAddresses(context).stream().anyMatch(addresses::contains))
                .findFirst();
    }

    static List<String> configuredAddresses(KafkaContext context) {
        Map<String, Object> adminConfigs = Optional.ofNullable(context.configs(Admin.class)).orElseGet(Map::of);

        return adminConfigs.get(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG) instanceof String servers
                ? VirtualKafkaClusterMatcher.configuredBootstrapAddresses(servers)
                : List.of();
    }

    /**
     * The same rule addKafkaContextData uses to set the virtual kind.
     */
    boolean isVirtual(KafkaContext context) {
        ClusterKind kind = context.clusterConfig().getKind();

        return kind == ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER
                || kind == null && kroxyliciousResourceService.resolveVirtualKafkaCluster(context).isPresent();
    }
}

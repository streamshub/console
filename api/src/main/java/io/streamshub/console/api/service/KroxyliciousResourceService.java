package io.streamshub.console.api.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.jboss.logging.Logger;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.NamespaceResolver;
import io.streamshub.console.api.support.VirtualKafkaClusterMatcher;
import io.streamshub.console.config.AutodiscoveryConfig;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.support.RootCause;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.Informable;
import io.fabric8.kubernetes.client.informers.ExceptionHandler;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;

@ApplicationScoped
public class KroxyliciousResourceService {

    @Inject
    Logger logger;

    @Inject
    KubernetesClient k8s;

    @Inject
    ConsoleConfig consoleConfig;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> virtualKafkaClusterInformer;

    // Keys: configured cluster key -> signature of the last ambiguity warned about
    Map<String, String> ambiguityState = new ConcurrentHashMap<>();

    /**
     * Create and start the informer for {@link VirtualKafkaCluster} resources in all
     * namespaces, used to auto-mark configured Kafka clusters as virtual.
     *
     * <p>An empty Optional is returned when the cluster does not serve the
     * Kroxylicious API (for example, Kroxylicious is not installed), so that such
     * deployments are not disturbed by informer retry warnings. Installing
     * Kroxylicious after the console has started therefore requires a console
     * restart to enable auto-marking.
     *
     * <p>Otherwise the informer follows the same rules as
     * {@link #startKafkaProxyInformer(String)}: it starts without blocking on the
     * initial list, failures (for example, missing RBAC) are retried in the
     * background, and deserialization errors are not retried but logged as an
     * error when the informer stops.
     *
     * <p>The informer is indexed by the normalized bootstrap addresses reported by
     * each virtual cluster, so that a configured cluster can be resolved by
     * address without rescanning every virtual cluster on each request.
     */
    public Optional<SharedIndexInformer<VirtualKafkaCluster>> informVirtualKafkaClusters() {
        if (!k8s.supports(VirtualKafkaCluster.class)) {
            logger.infof("The Kroxylicious API is not served by this cluster,"
                    + " configured Kafka clusters will not be auto-marked as virtual");
            return Optional.empty();
        }

        SharedIndexInformer<VirtualKafkaCluster> informer = k8s.resources(VirtualKafkaCluster.class)
                .inAnyNamespace()
                .runnableInformer(0);

        informer.addIndexers(Map.of(
                VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX,
                VirtualKafkaClusterMatcher::bootstrapServerIndexKeys));

        AtomicBoolean failureLogged = new AtomicBoolean(false);

        informer.exceptionHandler((isStarted, t) -> retryVirtualKafkaClusterAfterException(isStarted, failureLogged, t));

        informer.stopped().whenComplete((v, t) -> {
            if (t != null) {
                logger.errorf(t, "VirtualKafkaCluster informer stopped, virtual cluster data may be stale or empty");
            }
        });

        informer.start().whenComplete((v, t) -> {
            if (t == null && failureLogged.getAndSet(false)) {
                logger.infof("VirtualKafkaCluster informer started after earlier failures");
            }
        });

        return Optional.of(informer);
    }

    private boolean retryVirtualKafkaClusterAfterException(boolean isStarted, AtomicBoolean failureLogged, Throwable t) {
        if (ExceptionHandler.isDeserializationException(t)) {
            return false;
        }

        String message = RootCause.of(t).orElse(t).getMessage();

        if (!isStarted && failureLogged.compareAndSet(false, true)) {
            logger.warnf("VirtualKafkaCluster informer failed, retrying in the background: %s", message);
        } else {
            logger.debugf("VirtualKafkaCluster informer failed, retrying: %s", message);
        }

        return true;
    }

    public List<SharedIndexInformer<KafkaProxy>> informKafkaProxies() {
        List<SharedIndexInformer<KafkaProxy>> informers = new ArrayList<>();

        for (String ns : NamespaceResolver.resolve(consoleConfig.getAutodiscovery())) {
            try {
                informers.add(startKafkaProxyInformer(ns));
            } catch (KubernetesClientException e) {
                logger.warnf("Failed to create KafkaProxy informer for namespace '%s': %s",
                        ns, RootCause.of(e).orElse(e).getMessage());
            }
        }

        return List.copyOf(informers);
    }

    /**
     * Create and start a KafkaProxy informer without blocking on the initial list.
     *
     * <p>Failures are retried in the background with the client's backoff, including failures
     * before the informer has started (for example, the CRD is not installed yet or the
     * console lacks permission). Installing Kroxylicious or granting access after the console
     * has started therefore does not require a restart, and a slow API server does not block
     * application startup.
     *
     * <p>Deserialization errors are not retried, because retrying cannot fix a resource the
     * typed model cannot parse. The informer then stops and keeps its last cached state, so
     * the stop is logged as an error.
     */
    SharedIndexInformer<KafkaProxy> startKafkaProxyInformer(String ns) {
        Informable<KafkaProxy> resources;

        if (AutodiscoveryConfig.ALL_NAMESPACES.equals(ns)) {
            resources = k8s.resources(KafkaProxy.class).inAnyNamespace();
        } else {
            resources = k8s.resources(KafkaProxy.class).inNamespace(ns);
        }

        SharedIndexInformer<KafkaProxy> informer = resources.runnableInformer(0);
        // Warn once for a startup failure (for example, a missing CRD or RBAC), then log
        // subsequent startup retries at debug. Post-start failures are logged at debug only;
        // fabric8's Reflector already logs a WARN on every retry. The flag is reset when a
        // startup that had failed finally succeeds.
        AtomicBoolean failureLogged = new AtomicBoolean(false);

        informer.exceptionHandler((isStarted, t) -> retryAfterException(ns, isStarted, failureLogged, t));

        informer.stopped().whenComplete((v, t) -> {
            if (t != null) {
                logger.errorf(t, "KafkaProxy informer for namespace '%s' stopped, proxy data may be stale or empty", ns);
            }
        });

        informer.start().whenComplete((v, t) -> {
            if (t == null && failureLogged.getAndSet(false)) {
                logger.infof("KafkaProxy informer for namespace '%s' started after earlier failures", ns);
            }
        });

        return informer;
    }

    boolean retryAfterException(String ns, boolean isStarted, AtomicBoolean failureLogged, Throwable t) {
        if (ExceptionHandler.isDeserializationException(t)) {
            return false;
        }

        String message = RootCause.of(t).orElse(t).getMessage();

        if (!isStarted && failureLogged.compareAndSet(false, true)) {
            logger.warnf("KafkaProxy informer for namespace '%s' failed, retrying in the background: %s",
                    ns, message);
        } else {
            logger.debugf("KafkaProxy informer for namespace '%s' failed, retrying: %s", ns, message);
        }

        return true;
    }

    /**
     * Resolves the {@link VirtualKafkaCluster} backing a configured Kafka cluster, if any.
     *
     * <ul>
     *   <li>{@code kind} explicitly {@code virtualkafkaclusters.kroxylicious.io} - looked up directly
     *       in the informer store using the configured namespace/name, which per
     *       {@code ref-virtual-kafka-clusters.adoc} identify the VKC resource itself. The virtual
     *       cluster is returned whatever its status, so that a cluster which has not been
     *       accepted by the Kroxylicious operator yet (and has no reported bootstrap address)
     *       can still be resolved - this difference from the bootstrap-matching branch is
     *       deliberate and needed by the follow-on virtual cluster features.</li>
     *   <li>{@code kind} unset - matched against discovered VKCs by comparing the configured
     *       bootstrap servers with the bootstrap addresses reported by each VKC. Only a VKC
     *       that has reported a bootstrap address can match. When the configured addresses
     *       match more than one VKC, a warning is logged (once per change of the ambiguous
     *       set) and the candidate ordered first by namespace/name is returned.</li>
     *   <li>any other {@code kind} - not a virtual cluster.</li>
     * </ul>
     */
    public Optional<VirtualKafkaCluster> resolveVirtualKafkaCluster(KafkaContext context) {
        KafkaClusterConfig config = context.clusterConfig();

        if (config.getKind() == ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER) {
            return virtualKafkaClusterInformer.map(informer ->
                    informer.getStore().getByKey(Cache.namespaceKeyFunc(config.getNamespace(), config.getName())));
        }

        if (config.getKind() != null) {
            return Optional.empty();
        }

        Map<String, Object> adminConfigs = Optional.ofNullable(context.configs(Admin.class)).orElseGet(Map::of);

        if (!(adminConfigs.get(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG) instanceof String configuredBootstrapServers)) {
            return Optional.empty();
        }

        return virtualKafkaClusterInformer
                .map(informer -> resolveByBootstrapAddress(informer, config, configuredBootstrapServers))
                .orElseGet(Optional::empty);
    }

    /**
     * Why no VirtualKafkaCluster can be read for a virtual cluster.
     */
    public enum VirtualKafkaClusterProblem {
        /** There is no informer: the Kubernetes integration is disabled, or the Kroxylicious API was not served when the console started. */
        UNAVAILABLE,
        /** The informer has never synced (for example, the console lacks permission to list and watch the resources), or it has stopped. */
        NOT_READABLE,
        /** The informer is synced and running, and no VirtualKafkaCluster matches the cluster's configuration. */
        NOT_FOUND
    }

    /**
     * Explains an empty result from {@link #resolveVirtualKafkaCluster(KafkaContext)} for a
     * virtual cluster. Informer health is checked before "not found", so that a permission
     * problem is not reported as a wrong name.
     */
    public VirtualKafkaClusterProblem virtualKafkaClusterProblem() {
        if (!virtualKafkaClusterInformer.isPresent()) {
            return VirtualKafkaClusterProblem.UNAVAILABLE;
        }

        SharedIndexInformer<VirtualKafkaCluster> informer = virtualKafkaClusterInformer.get();

        if (!informer.hasSynced() || !informer.isRunning()) {
            return VirtualKafkaClusterProblem.NOT_READABLE;
        }

        return VirtualKafkaClusterProblem.NOT_FOUND;
    }

    private Optional<VirtualKafkaCluster> resolveByBootstrapAddress(
            SharedIndexInformer<VirtualKafkaCluster> informer,
            KafkaClusterConfig config,
            String configuredBootstrapServers) {
        // Keyed by namespace/name, so the result is deterministic and the candidate
        // ordered first is picked when the configured addresses match more than one VKC
        SequencedMap<String, VirtualKafkaCluster> candidates = new TreeMap<>();

        for (String address : VirtualKafkaClusterMatcher.configuredBootstrapAddresses(configuredBootstrapServers)) {
            for (VirtualKafkaCluster vkc : informer.getIndexer().byIndex(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX, address)) {
                candidates.putIfAbsent(Cache.metaNamespaceKeyFunc(vkc), vkc);
            }
        }

        if (candidates.isEmpty()) {
            ambiguityState.remove(config.clusterKey());
            return Optional.empty();
        }

        if (candidates.size() == 1) {
            ambiguityState.remove(config.clusterKey());
        } else {
            warnAmbiguity(config, candidates);
        }

        return Optional.of(candidates.firstEntry().getValue());
    }

    private void warnAmbiguity(KafkaClusterConfig config, SequencedMap<String, VirtualKafkaCluster> candidates) {
        String candidateKeys = String.join(", ", candidates.keySet());
        String previous = ambiguityState.put(config.clusterKey(), candidateKeys);

        // The resolver runs on every list request - warn only when the ambiguity
        // first appears or changes, not on every call
        if (!candidateKeys.equals(previous)) {
            logger.warnf("The bootstrap servers of cluster %s match more than one VirtualKafkaCluster (%s),"
                    + " using %s. Set the kind of the cluster explicitly to disambiguate.",
                    config.clusterKey(), candidateKeys, candidates.firstEntry().getKey());
        }
    }
}

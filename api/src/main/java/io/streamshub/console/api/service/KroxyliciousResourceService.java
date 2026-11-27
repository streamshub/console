package io.streamshub.console.api.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import io.streamshub.console.api.support.NamespaceResolver;
import io.streamshub.console.config.AutodiscoveryConfig;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.support.RootCause;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.Informable;
import io.fabric8.kubernetes.client.informers.ExceptionHandler;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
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

    public SharedIndexInformer<VirtualKafkaCluster> informVirtualKafkaClusters() {
        return k8s.resources(VirtualKafkaCluster.class).inAnyNamespace().inform();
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
}

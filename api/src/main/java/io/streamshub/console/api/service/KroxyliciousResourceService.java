package io.streamshub.console.api.service;

import java.util.ArrayList;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import io.streamshub.console.api.support.NamespaceResolver;
import io.streamshub.console.config.AutodiscoveryConfig;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.support.RootCause;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;

@ApplicationScoped
public class KroxyliciousResourceService {

    @Inject
    Logger logger;

    @Inject
    KubernetesClient k8s;

    @Inject
    ConsoleConfig consoleConfig;

    public List<SharedIndexInformer<KafkaProxy>> informKafkaProxies() {
        List<SharedIndexInformer<KafkaProxy>> informers = new ArrayList<>();

        for (String ns : NamespaceResolver.resolve(consoleConfig.getAutodiscovery())) {
            try {
                SharedIndexInformer<KafkaProxy> informer = AutodiscoveryConfig.ALL_NAMESPACES.equals(ns)
                        ? k8s.resources(KafkaProxy.class).inAnyNamespace().inform()
                        : k8s.resources(KafkaProxy.class).inNamespace(ns).inform();
                informers.add(informer);
            } catch (KubernetesClientException e) {
                logger.warnf("Failed to create KafkaProxy informer for namespace '%s': %s",
                        ns, RootCause.of(e).orElse(e).getMessage());
            }
        }

        return List.copyOf(informers);
    }
}

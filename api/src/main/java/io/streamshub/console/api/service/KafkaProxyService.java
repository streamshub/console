package io.streamshub.console.api.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.NotFoundException;

import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceRequirements;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxySpec;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyStatus;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.Infrastructure;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.infrastructure.ProxyContainer;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxystatus.Clusters;
import io.streamshub.console.api.model.Condition;
import io.streamshub.console.api.model.kafkaproxy.Proxy;
import io.streamshub.console.api.model.kafkaproxy.Proxy.ResourceQuantities;
import io.streamshub.console.api.model.kafkaproxy.Proxy.Resources;
import io.streamshub.console.api.model.kafkaproxy.Proxy.VirtualCluster;
import io.streamshub.console.api.security.PermissionService;
import io.streamshub.console.api.support.FieldFilter;
import io.streamshub.console.api.support.KubeManifest;
import io.streamshub.console.api.support.ListRequestContext;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.support.Identifiers;

@ApplicationScoped
public class KafkaProxyService {

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @Inject
    FieldFilter fieldFilter;

    @Inject
    PermissionService permissionService;

    /*
     * Discovered-only today. A future configured source would be merged here, analogous to
     * `KafkaClusterService.listClusters`. Proxies are never declared in the Console custom
     * resource, so there is no configured side yet.
     */
    public List<Proxy> listProxies(ListRequestContext<Proxy> listSupport) {
        permissionService.addPrivileges(listSupport.meta(), ResourceTypes.Global.PROXIES, null);

        return proxyInformers.stream()
                .flatMap(informer -> informer.getStore().list().stream())
                .filter(permissionService.permitted(ResourceTypes.Global.PROXIES, Privilege.LIST,
                        (KafkaProxy cr) -> Proxy.authzName(cr.getMetadata().getNamespace(), cr.getMetadata().getName())))
                .map(this::map)
                .filter(listSupport.filter(Proxy.class))
                .map(listSupport::tally)
                .filter(listSupport::betweenCursors)
                .sorted(listSupport.getSortComparator())
                .dropWhile(listSupport::beforePageBegin)
                .takeWhile(listSupport::pageCapacityAvailable)
                .map(permissionService.addPrivileges(ResourceTypes.Global.PROXIES,
                        proxy -> Proxy.authzName(proxy.namespace(), proxy.name())))
                .toList();
    }

    public Proxy getProxy(String id) {
        String key = Proxy.authzName(id);

        return proxyInformers.stream()
                .map(informer -> informer.getStore().getByKey(key))
                .filter(Objects::nonNull)
                .findFirst()
                .map(this::map)
                .map(permissionService.addPrivileges(ResourceTypes.Global.PROXIES,
                        proxy -> Proxy.authzName(proxy.namespace(), proxy.name())))
                .orElseThrow(() -> new NotFoundException("No such KafkaProxy"));
    }

    /*
     * Package-private so the mapping can be unit-tested without a live informer cache.
     */
    Proxy map(KafkaProxy cr) {
        var metadata = cr.getMetadata();
        String namespace = metadata.getNamespace();
        String name = metadata.getName();

        Proxy proxy = new Proxy(Identifiers.encode("", namespace, name));
        proxy.name(name);
        proxy.namespace(namespace);
        proxy.creationTimestamp(metadata.getCreationTimestamp());

        Optional.ofNullable(cr.getStatus()).ifPresent(status -> {
            proxy.conditions(mapConditions(status.getConditions()));
            proxy.replicas(status.getReplicas());
            proxy.virtualClusters(mapVirtualClusters(status));
        });

        Optional.ofNullable(cr.getSpec())
            .map(KafkaProxySpec::getInfrastructure)
            .ifPresent(infrastructure -> {
                proxy.serviceAccountName(infrastructure.getServiceAccountName());
                proxy.resources(mapResources(infrastructure));
            });

        // The manifest is a whole-CR serialization; only compute it when the field is
        // actually requested (it is excluded from the list default fields).
        if (fieldFilter.isIncluded(Proxy.FIELDS_PARAM, Proxy.Fields.MANIFEST)) {
            proxy.manifest(KubeManifest.clean(cr));
        }

        return proxy;
    }

    // null distinguishes "not reported by the CR" from an empty list; the API schema marks it nullable.
    @SuppressWarnings("java:S1168")
    private List<Condition> mapConditions(List<io.kroxylicious.kubernetes.api.common.Condition> conditions) {
        if (conditions == null) {
            return null;
        }
        return conditions.stream()
                .map(Condition::new)
                .toList();
    }

    // null distinguishes "not reported by the CR" from an empty list; the API schema marks it nullable.
    @SuppressWarnings("java:S1168")
    private List<VirtualCluster> mapVirtualClusters(KafkaProxyStatus status) {
        List<Clusters> clusters = status.getClusters();
        if (clusters == null) {
            return null;
        }
        return clusters.stream()
                .map(cluster -> new VirtualCluster(cluster.getName(), isReady(cluster.getConditions())))
                .toList();
    }

    // null means readiness is unknown (no conditions reported); the API schema marks it nullable.
    @SuppressWarnings("java:S2447")
    private Boolean isReady(List<io.kroxylicious.kubernetes.api.common.Condition> conditions) {
        if (conditions == null) {
            return null;
        }
        return conditions.stream()
                .anyMatch(condition ->
                        condition.getType() == io.kroxylicious.kubernetes.api.common.Condition.Type.Ready
                     && condition.getStatus() == io.kroxylicious.kubernetes.api.common.Condition.Status.TRUE);
    }

    private Resources mapResources(Infrastructure infrastructure) {
        return Optional.ofNullable(infrastructure.getProxyContainer())
                .map(ProxyContainer::getResources)
                .map(this::mapResourceRequirements)
                .orElse(null);
    }

    private Resources mapResourceRequirements(ResourceRequirements requirements) {
        ResourceQuantities limits = mapQuantities(requirements.getLimits());
        ResourceQuantities requests = mapQuantities(requirements.getRequests());

        if (limits == null && requests == null) {
            return null;
        }

        return new Resources(limits, requests);
    }

    private ResourceQuantities mapQuantities(Map<String, Quantity> quantities) {
        if (quantities == null || quantities.isEmpty()) {
            return null;
        }

        String cpu = quantity(quantities, "cpu");
        String memory = quantity(quantities, "memory");

        if (cpu == null && memory == null) {
            return null;
        }

        return new ResourceQuantities(cpu, memory);
    }

    private static String quantity(Map<String, Quantity> quantities, String key) {
        return Optional.ofNullable(quantities.get(key))
                .map(Quantity::toString)
                .orElse(null);
    }
}

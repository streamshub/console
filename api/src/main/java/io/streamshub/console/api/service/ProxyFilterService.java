package io.streamshub.console.api.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.NotFoundException;

import org.jboss.logging.Logger;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.kroxylicious.kubernetes.api.common.FilterRef;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterSpec;
import io.streamshub.console.api.model.Either;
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
import io.streamshub.console.support.RootCause;

@ApplicationScoped
public class ProxyFilterService {

    @Inject
    Logger logger;

    @Inject
    KubernetesClient k8s;

    @Inject
    KafkaContext kafkaContext;

    @Inject
    KroxyliciousResourceService kroxyliciousService;

    @Inject
    PermissionService permissionService;

    @Inject
    FieldFilter fieldFilter;

    @Inject
    ContextualExecutorProvider executorProvider;

    KafkaProtocolFilterReader reader;

    @PostConstruct
    void initialize() {
        reader = new KafkaProtocolFilterReader(k8s);
    }

    /**
     * List the filter chain of the current request's virtual cluster, in
     * {@code filterRefs} order. The chain's order is its meaning, so the entries are
     * collected in list order whatever order the individual reads finish in.
     *
     * @param listMeta the document-level meta object, holding the user's privileges
     * @return a future completed with the chain entries, or an exception when the
     *         current cluster is not a virtual cluster
     */
    public CompletionStage<List<ProxyFilter>> listFilters(Map<String, Object> listMeta) {
        try {
            VirtualKafkaCluster vkc = requireVirtualKafkaCluster();
            permissionService.addPrivileges(listMeta, ResourceTypes.Kafka.FILTERS, null);

            String namespace = vkc.getMetadata().getNamespace();
            boolean manifestRequested = fieldFilter.isIncluded(ProxyFilter.FIELDS_PARAM, ProxyFilter.Fields.MANIFEST);
            Executor executor = executorProvider.currentContextExecutor();

            List<String> names = filterNames(vkc);
            List<CompletableFuture<ProxyFilter>> entries = new ArrayList<>(names.size());

            for (int i = 0; i < names.size(); i++) {
                entries.add(entry(vkc, namespace, names.get(i), i, Privilege.LIST, manifestRequested, executor));
            }

            return CompletableFuture.allOf(entries.toArray(CompletableFuture[]::new))
                    .thenApply(ignored -> entries.stream().map(CompletableFuture::join).toList());
        } catch (NotFoundException e) {
            return CompletableFuture.failedStage(e);
        }
    }

    /**
     * Describe a single filter of the current request's virtual cluster. A filter referenced
     * more than once by the virtual cluster resolves to its first position in the chain.
     *
     * @param filterId the encoded filter identifier
     * @return a future completed with the filter entry, or an exception when the
     *         current cluster is not a virtual cluster, does not reference the filter,
     *         or the identifier is malformed
     */
    public CompletionStage<ProxyFilter> describeFilter(String filterId) {
        try {
            String[] idParts = ProxyFilter.decodeId(filterId);
            VirtualKafkaCluster vkc = requireVirtualKafkaCluster();
            String namespace = vkc.getMetadata().getNamespace();
            String name = idParts[1];
            int position = filterNames(vkc).indexOf(name);

            if (!namespace.equals(idParts[0]) || position < 0) {
                throw new NotFoundException("No such filter");
            }

            boolean manifestRequested = fieldFilter.isIncluded(ProxyFilter.FIELDS_PARAM, ProxyFilter.Fields.MANIFEST);

            return entry(vkc, namespace, name, position, Privilege.GET, manifestRequested,
                    executorProvider.currentContextExecutor());
        } catch (NotFoundException e) {
            return CompletableFuture.failedStage(e);
        }
    }

    /**
     * Build a single chain entry. The permission checks run on the request thread,
     * before going async, so the entry is restricted without reading the filter from
     * Kubernetes at all.
     */
    private CompletableFuture<ProxyFilter> entry(VirtualKafkaCluster vkc, String namespace, String name, int position,
            Privilege privilege, boolean manifestRequested, Executor executor) {

        if (!permissionService.permitted(ResourceTypes.Kafka.FILTERS, privilege, name)) {
            return CompletableFuture.completedFuture(ProxyFilter.restricted(position));
        }

        JsonApiError manifestForbidden = manifestRequested
                && !permissionService.permitted(ResourceTypes.Kafka.FILTER_CONFIGS, Privilege.GET, name)
                        ? forbiddenManifest(name)
                        : null;

        return CompletableFuture.supplyAsync(() -> reader.read(namespace, name), executor)
                .thenApplyAsync(result -> map(vkc, namespace, name, result, manifestRequested, manifestForbidden), executor)
                .thenApply(permissionService.addPrivileges(ResourceTypes.Kafka.FILTERS, ProxyFilter::name));
    }

    /**
     * Map a read result to a chain entry. Read errors never fail the whole request:
     * the error goes in place of the value the entry would otherwise carry.
     */
    ProxyFilter map(VirtualKafkaCluster vkc, String namespace, String name,
            KafkaProtocolFilterReader.Result result, boolean manifestRequested, JsonApiError manifestForbidden) {

        ProxyFilter filter = new ProxyFilter(ProxyFilter.id(namespace, name));
        filter.name(name);

        switch (result) {
            case KafkaProtocolFilterReader.Found(GenericKubernetesResource resource) -> {
                Object type = resource.get("spec", "type");

                if (type instanceof String typeName) {
                    filter.filterType(Either.of(typeName));
                } else {
                    logger.warnf("KafkaProtocolFilter %s/%s has no spec.type", namespace, name);
                    filter.filterType(Either.ofAlternate(
                            ProxyFilter.error("500", "Unable to read filter", "The filter has no spec.type")));
                }

                if (manifestRequested) {
                    filter.manifest(manifestForbidden != null
                            ? Either.ofAlternate(manifestForbidden)
                            : Either.of(KubeManifest.clean(resource)));
                }
            }
            case KafkaProtocolFilterReader.NotFound() -> {
                logger.debugf("KafkaProtocolFilter %s/%s referenced by VirtualKafkaCluster %s does not exist",
                        namespace, name, vkc.getMetadata().getName());
                setError(filter, ProxyFilter.error("404", "Filter not found",
                        "KafkaProtocolFilter %s in namespace %s, referenced by VirtualKafkaCluster %s, does not exist"
                                .formatted(name, namespace, vkc.getMetadata().getName())),
                        manifestRequested, manifestForbidden);
            }
            case KafkaProtocolFilterReader.Failed(RuntimeException cause) -> {
                String message = RootCause.of(cause).orElse(cause).getMessage();

                if (cause instanceof KubernetesClientException kce && kce.getCode() == 403) {
                    logger.warnf("The console is not permitted to get KafkaProtocolFilter %s/%s (referenced by"
                            + " VirtualKafkaCluster %s); grant `get` on kafkaprotocolfilters.kroxylicious.io to the"
                            + " console-server service account: %s",
                            namespace, name, vkc.getMetadata().getName(), message);
                    setError(filter, ProxyFilter.error("403", "Unable to read filter",
                            "The console is not permitted to read this filter"), manifestRequested, manifestForbidden);
                } else {
                    logger.warnf(cause, "Failed to get KafkaProtocolFilter %s/%s: %s", namespace, name, message);
                    setError(filter, ProxyFilter.error("500", "Unable to read filter",
                            "The filter could not be read"), manifestRequested, manifestForbidden);
                }
            }
        }

        return filter;
    }

    private static void setError(ProxyFilter filter, JsonApiError error, boolean manifestRequested, JsonApiError manifestForbidden) {
        filter.filterType(Either.ofAlternate(error));

        if (manifestRequested) {
            filter.manifest(Either.ofAlternate(manifestForbidden != null ? manifestForbidden : error));
        }
    }

    private JsonApiError forbiddenManifest(String name) {
        var forbidden = permissionService.forbidden(ResourceTypes.Kafka.FILTER_CONFIGS, Privilege.GET, name);
        JsonApiError error = JsonApiError.forThrowable(forbidden, "Unable to describe filter manifest");
        error.setStatus("403");
        return error;
    }

    private VirtualKafkaCluster requireVirtualKafkaCluster() {
        return kroxyliciousService.resolveVirtualKafkaCluster(kafkaContext)
                .orElseThrow(() -> new NotFoundException(
                        "No VirtualKafkaCluster found for Kafka cluster " + kafkaContext.clusterId()));
    }

    static List<String> filterNames(VirtualKafkaCluster vkc) {
        return Optional.ofNullable(vkc.getSpec())
                .map(VirtualKafkaClusterSpec::getFilterRefs)
                .orElseGet(List::of)
                .stream()
                .map(FilterRef::getName)
                .toList();
    }
}

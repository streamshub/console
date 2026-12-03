package io.streamshub.console.api.model.kafkaproxy;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import jakarta.json.JsonObject;
import jakarta.ws.rs.NotFoundException;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.SchemaProperty;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFilter;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import io.streamshub.console.api.model.Condition;
import io.streamshub.console.api.model.jsonapi.JsonApiMeta;
import io.streamshub.console.api.model.jsonapi.JsonApiRootData;
import io.streamshub.console.api.model.jsonapi.JsonApiRootDataList;
import io.streamshub.console.api.model.jsonapi.None;
import io.streamshub.console.api.model.kubernetes.KubeApiResource;
import io.streamshub.console.api.model.kubernetes.KubeAttributes;
import io.streamshub.console.api.model.kubernetes.PaginatedKubeResource;
import io.streamshub.console.api.support.ComparatorBuilder;
import io.streamshub.console.api.support.ErrorCategory;
import io.streamshub.console.api.support.ListRequestContext;
import io.streamshub.console.support.Identifiers;

import io.xlate.validation.constraints.Expression;

import static io.streamshub.console.api.support.ComparatorBuilder.nullable;

@Schema(
    name = "KafkaProxy",
    properties = {
        @SchemaProperty(name = "type", enumeration = Proxy.API_TYPE),
        @SchemaProperty(name = "meta", implementation = Proxy.Meta.class)
    })
@Expression(
    value = "self.id != null",
    message = "resource ID is required",
    node = "id",
    payload = ErrorCategory.InvalidResource.class)
@Expression(
    when = "self.type != null",
    value = "self.type == '" + Proxy.API_TYPE + "'",
    message = "resource type conflicts with operation",
    node = "type",
    payload = ErrorCategory.ResourceConflict.class)
public class Proxy extends KubeApiResource<Proxy.Attributes, None> implements PaginatedKubeResource {

    /**
     * The JSON:API resource type. This is deliberately distinct from the URL path and the
     * console authorization resource type, which both use {@code kafkaproxies}. Multi-word
     * JSON:API types are camelCase (for example {@code kafkaRebalances}, {@code kafkaUsers}).
     */
    public static final String API_TYPE = "kafkaProxies";
    public static final String FIELDS_PARAM = "fields[" + API_TYPE + "]";

    public static class Fields {
        public static final String NAME = "name";
        public static final String NAMESPACE = "namespace";
        public static final String CREATION_TIMESTAMP = "creationTimestamp";
        public static final String CONDITIONS = "conditions";
        public static final String REPLICAS = "replicas";
        public static final String VIRTUAL_CLUSTERS = "virtualClusters";
        public static final String RESOURCES = "resources";
        public static final String SERVICE_ACCOUNT_NAME = "serviceAccountName";
        public static final String MANIFEST = "manifest";

        static final Comparator<Proxy> ID_COMPARATOR = nullable(Proxy::getId);

        static final Map<String, Map<Boolean, Comparator<Proxy>>> COMPARATORS =
                ComparatorBuilder.bidirectional(
                        Map.of("id", ID_COMPARATOR,
                                NAME, nullable(Proxy::name),
                                NAMESPACE, nullable(Proxy::namespace),
                                CREATION_TIMESTAMP, nullable(Proxy::creationTimestamp)));

        public static final ComparatorBuilder<Proxy> COMPARATOR_BUILDER =
                new ComparatorBuilder<>(Proxy.Fields::comparator, Proxy.Fields.defaultComparator());

        public static final String LIST_DEFAULT =
                NAME + ", "
                + NAMESPACE + ", "
                + CREATION_TIMESTAMP + ", "
                + CONDITIONS + ", "
                + REPLICAS + ", "
                + VIRTUAL_CLUSTERS + ", "
                + RESOURCES + ", "
                + SERVICE_ACCOUNT_NAME;

        public static final String DESCRIBE_DEFAULT =
                LIST_DEFAULT + ", " + MANIFEST;

        private Fields() {
            // Prevent instances
        }

        public static Comparator<Proxy> defaultComparator() {
            return ID_COMPARATOR;
        }

        public static Comparator<Proxy> comparator(String fieldName, boolean descending) {
            return COMPARATORS.getOrDefault(fieldName, Collections.emptyMap()).get(descending);
        }
    }

    @Schema(name = "KafkaProxyDataList")
    public static final class DataList extends JsonApiRootDataList<Proxy> {
        public DataList(List<Proxy> data, ListRequestContext<Proxy> listSupport) {
            super(data.stream()
                    .map(entry -> {
                        entry.addMeta("page", listSupport.buildPageMeta(entry::toCursor));
                        return entry;
                    })
                    .toList());
            addMeta("page", listSupport.buildPageMeta());
            listSupport.meta().forEach(this::addMeta);
            listSupport.buildPageLinks(Proxy::toCursor).forEach(this::addLink);
        }
    }

    @Schema(name = "KafkaProxyData")
    public static final class Data extends JsonApiRootData<Proxy> {
        @JsonCreator
        public Data(@JsonProperty("data") Proxy data) {
            super(data);
        }
    }

    @Schema(name = "KafkaProxyMeta", additionalProperties = Object.class)
    @JsonInclude(value = Include.NON_NULL)
    static final class Meta extends JsonApiMeta {
    }

    @Schema(name = "KafkaProxyVirtualCluster")
    @JsonInclude(value = Include.NON_NULL)
    public record VirtualCluster(
            @JsonProperty
            String name,
            @JsonProperty
            Boolean ready) {
    }

    @Schema(name = "KafkaProxyResourceQuantities")
    @JsonInclude(value = Include.NON_NULL)
    public record ResourceQuantities(
            @JsonProperty
            String cpu,
            @JsonProperty
            String memory) {
    }

    @Schema(name = "KafkaProxyResources")
    @JsonInclude(value = Include.NON_NULL)
    public record Resources(
            @JsonProperty
            ResourceQuantities limits,
            @JsonProperty
            ResourceQuantities requests) {
    }

    @JsonFilter(FIELDS_PARAM)
    static class Attributes extends KubeAttributes {
        @JsonProperty
        @Schema(readOnly = true, nullable = true)
        List<Condition> conditions;

        @JsonProperty
        @Schema(readOnly = true, nullable = true)
        Integer replicas;

        @JsonProperty
        @Schema(readOnly = true, nullable = true)
        List<VirtualCluster> virtualClusters;

        @JsonProperty
        @Schema(readOnly = true, nullable = true)
        Resources resources;

        @JsonProperty
        @Schema(readOnly = true, nullable = true)
        String serviceAccountName;

        @JsonProperty
        @Schema(readOnly = true, nullable = true,
                description = "The proxy manifest as a user could have authored it, "
                        + "with Kubernetes-managed metadata and status removed.")
        JsonNode manifest;
    }

    public Proxy(String id) {
        super(id, API_TYPE, new Attributes());
    }

    @JsonCreator
    public Proxy(String id, String type, Proxy.Attributes attributes, Meta meta) {
        super(id, type, meta, attributes);
    }

    /**
     * Constructs a "cursor" Proxy from the encoded string representation of the subset
     * of Proxy fields used to compare entities for pagination/sorting.
     */
    public static Proxy fromCursor(JsonObject cursor) {
        return PaginatedKubeResource.fromCursor(cursor, Proxy::new);
    }

    /**
     * Compute the authorization name of a KafkaProxy from its namespace and name.
     * This is also the key used to store the resource in the informer cache.
     *
     * @param namespace the namespace of the KafkaProxy
     * @param name the name of the KafkaProxy
     * @return the authorization name, {@code namespace/name}
     */
    public static String authzName(String namespace, String name) {
        return namespace + "/" + name;
    }

    /**
     * Decode a KafkaProxy identifier into its authorization name, {@code namespace/name}.
     *
     * @param proxyId the encoded KafkaProxy identifier
     * @return the authorization name, {@code namespace/name}
     * @throws NotFoundException if the identifier does not contain exactly a namespace and name
     */
    public static String authzName(String proxyId) {
        String[] idParts = Identifiers.decode(proxyId);

        if (idParts.length != 2) {
            throw new NotFoundException("No such KafkaProxy");
        }

        return authzName(idParts[0], idParts[1]);
    }

    @Override
    public JsonApiMeta metaFactory() {
        return new Meta();
    }

    public List<Condition> conditions() {
        return attributes.conditions;
    }

    public void conditions(List<Condition> conditions) {
        attributes.conditions = conditions;
    }

    public Integer replicas() {
        return attributes.replicas;
    }

    public void replicas(Integer replicas) {
        attributes.replicas = replicas;
    }

    public List<VirtualCluster> virtualClusters() {
        return attributes.virtualClusters;
    }

    public void virtualClusters(List<VirtualCluster> virtualClusters) {
        attributes.virtualClusters = virtualClusters;
    }

    public Resources resources() {
        return attributes.resources;
    }

    public void resources(Resources resources) {
        attributes.resources = resources;
    }

    public String serviceAccountName() {
        return attributes.serviceAccountName;
    }

    public void serviceAccountName(String serviceAccountName) {
        attributes.serviceAccountName = serviceAccountName;
    }

    public void manifest(JsonNode manifest) {
        attributes.manifest = manifest;
    }

    public JsonNode manifest() {
        return attributes.manifest;
    }
}

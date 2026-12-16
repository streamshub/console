package io.streamshub.console.api.model.kafkaproxy;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.NotFoundException;

import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.SchemaProperty;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFilter;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import io.streamshub.console.api.model.Either;
import io.streamshub.console.api.model.jsonapi.JsonApiError;
import io.streamshub.console.api.model.jsonapi.JsonApiMeta;
import io.streamshub.console.api.model.jsonapi.JsonApiResource;
import io.streamshub.console.api.model.jsonapi.JsonApiRootData;
import io.streamshub.console.api.model.jsonapi.JsonApiRootDataList;
import io.streamshub.console.api.model.jsonapi.None;
import io.streamshub.console.support.Identifiers;

@Schema(
    name = "ProxyFilter",
    description = "An entry in a virtual cluster's filter chain. Restricted entries have a placeholder id and no attribute values. "
            + "A filter referenced more than once by the virtual cluster appears once per reference, with the same id in each position.",
    properties = {
        @SchemaProperty(name = "type", enumeration = ProxyFilter.API_TYPE),
        @SchemaProperty(name = "meta", implementation = ProxyFilter.Meta.class)
    })
public class ProxyFilter extends JsonApiResource<ProxyFilter.Attributes, None> {

    public static final String API_TYPE = "kafkaProxyFilters";
    public static final String FIELDS_PARAM = "fields[" + API_TYPE + "]";
    public static final String RESTRICTED = "restricted";
    public static final String RESTRICTED_ID_PREFIX = "restricted-";

    public static class Fields {
        public static final String NAME = "name";
        public static final String FILTER_TYPE = "filterType";
        public static final String MANIFEST = "manifest";

        public static final String LIST_DEFAULT = NAME + ", " + FILTER_TYPE;
        public static final String DESCRIBE_DEFAULT = LIST_DEFAULT + ", " + MANIFEST;

        private Fields() {
            // Prevent instances
        }
    }

    @Schema(name = "ProxyFilterDataList")
    public static final class DataList extends JsonApiRootDataList<ProxyFilter> {
        public DataList(List<ProxyFilter> data, Map<String, Object> meta) {
            super(data);
            meta.forEach(this::addMeta);
        }
    }

    @Schema(name = "ProxyFilterData")
    public static final class Data extends JsonApiRootData<ProxyFilter> {
        @JsonCreator
        public Data(@JsonProperty("data") ProxyFilter data) {
            super(data);
        }
    }

    @Schema(name = "ProxyFilterMeta", additionalProperties = Object.class)
    @JsonInclude(value = Include.NON_NULL)
    static final class Meta extends JsonApiMeta {
    }

    @JsonFilter(FIELDS_PARAM)
    @JsonInclude(Include.NON_NULL)
    static class Attributes {
        @JsonProperty
        @Schema(readOnly = true, nullable = true, description = "The filter's name (metadata.name).")
        String name;

        @JsonProperty
        @Schema(readOnly = true, nullable = true, implementation = Object.class,
                oneOf = { String.class, JsonApiError.class },
                description = "The filter's spec.type exactly as written (a short name or a class name), "
                        + "or an error when the filter could not be read.")
        Either<String, JsonApiError> filterType;

        @JsonProperty
        @Schema(readOnly = true, nullable = true, implementation = Object.class,
                oneOf = { JsonNode.class, JsonApiError.class },
                description = "The filter manifest as a user could have authored it, with Kubernetes-managed "
                        + "metadata and status removed, or an error when it can't be shown.")
        Either<JsonNode, JsonApiError> manifest;
    }

    public ProxyFilter(String id) {
        super(id, API_TYPE, new Attributes());
    }

    @JsonCreator
    public ProxyFilter(String id, String type, Attributes attributes, Meta meta) {
        super(id, type, meta, attributes);
    }

    /**
     * Construct a restricted chain entry: the user's rules do not cover this filter, so
     * its name and type are hidden. The id is a position-derived placeholder that never
     * encodes the filter's name, while the entry remains a valid JSON:API resource object.
     *
     * @param position the filter's position in the chain
     * @return the restricted entry
     */
    public static ProxyFilter restricted(int position) {
        ProxyFilter filter = new ProxyFilter(RESTRICTED_ID_PREFIX + position);
        filter.addMeta(RESTRICTED, true);
        return filter;
    }

    /**
     * Compute the identifier of a filter from its namespace and name.
     *
     * @param namespace the namespace of the KafkaProtocolFilter
     * @param name the name of the KafkaProtocolFilter
     * @return the Base64 encoded identifier of the filter
     */
    public static String id(String namespace, String name) {
        return Identifiers.encode("", namespace, name);
    }

    /**
     * Decode a filter identifier into its namespace and name.
     *
     * @param filterId the encoded filter identifier
     * @return a two-element array of {namespace, name}
     * @throws NotFoundException if the identifier is malformed or does not contain
     *         exactly a namespace and name
     */
    public static String[] decodeId(String filterId) {
        String[] parts;

        try {
            parts = Identifiers.decode(filterId);
        } catch (IllegalArgumentException e) {
            throw new NotFoundException("No such filter");
        }

        if (parts.length != 2) {
            throw new NotFoundException("No such filter");
        }

        return parts;
    }

    /**
     * Extract the plain filter name from the encoded filter identifier, used as the
     * authorization resource name.
     *
     * @param filterId the encoded filter identifier
     * @return the filter's name
     * @throws NotFoundException if the identifier is malformed
     */
    public static String nameFromId(String filterId) {
        return decodeId(filterId)[1];
    }

    /**
     * Build a JSON:API error carried within an attribute in place of the value that
     * could not be read.
     *
     * @param status the HTTP status code applicable to the problem
     * @param title a short, human-readable summary of the problem
     * @param detail a human-readable explanation of the problem
     * @return the error
     */
    public static JsonApiError error(String status, String title, String detail) {
        JsonApiError error = new JsonApiError(title, detail, null);
        error.setStatus(status);
        error.addMeta("type", "error");
        return error;
    }

    @Override
    public JsonApiMeta metaFactory() {
        return new Meta();
    }

    /**
     * @return true when this entry is restricted (the user's rules do not cover it)
     */
    public boolean restricted() {
        return Boolean.TRUE.equals(meta(RESTRICTED));
    }

    public String name() {
        return attributes.name;
    }

    public void name(String name) {
        attributes.name = name;
    }

    public Either<String, JsonApiError> filterType() {
        return attributes.filterType;
    }

    public void filterType(Either<String, JsonApiError> filterType) {
        attributes.filterType = filterType;
    }

    public Either<JsonNode, JsonApiError> manifest() {
        return attributes.manifest;
    }

    public void manifest(Either<JsonNode, JsonApiError> manifest) {
        attributes.manifest = manifest;
    }
}

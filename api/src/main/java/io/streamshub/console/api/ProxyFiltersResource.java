package io.streamshub.console.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;

import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;

import org.eclipse.microprofile.openapi.annotations.enums.Explode;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponseSchema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import io.streamshub.console.api.model.kafkaproxy.ProxyFilter;
import io.streamshub.console.api.security.Authorized;
import io.streamshub.console.api.security.ResourcePrivilege;
import io.streamshub.console.api.service.ProxyFilterService;
import io.streamshub.console.api.support.ErrorCategory;
import io.streamshub.console.api.support.FieldFilter;
import io.streamshub.console.api.support.StringEnumeration;
import io.streamshub.console.config.security.Privilege;

@Path("kafkas/{clusterId}/filters")
@Tag(name = "Kafka Cluster Resources")
public class ProxyFiltersResource {

    @Inject
    ProxyFilterService filterService;

    @Inject
    FieldFilter fieldFilter;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @APIResponseSchema(ProxyFilter.DataList.class)
    @APIResponse(responseCode = "404", ref = "NotFound")
    @APIResponse(responseCode = "500", ref = "ServerError")
    @APIResponse(responseCode = "504", ref = "ServerTimeout")
    @Authorized
    @ResourcePrivilege(Privilege.LIST)
    public CompletionStage<Response> listFilters(
            @Parameter(description = "Cluster identifier")
            @PathParam("clusterId")
            String clusterId,

            @QueryParam(ProxyFilter.FIELDS_PARAM)
            @DefaultValue(ProxyFilter.Fields.LIST_DEFAULT)
            @StringEnumeration(
                    source = ProxyFilter.FIELDS_PARAM,
                    allowedValues = {
                        ProxyFilter.Fields.NAME,
                        ProxyFilter.Fields.FILTER_TYPE,
                        ProxyFilter.Fields.MANIFEST,
                    },
                    message = "list contains a value that is not valid or not available for the operation",
                    payload = ErrorCategory.InvalidQueryParameter.class)
            @Parameter(
                    description = FieldFilter.FIELDS_DESCR,
                    explode = Explode.FALSE,
                    allowEmptyValue = true,
                    schema = @Schema(
                            type = SchemaType.ARRAY,
                            implementation = String.class,
                            enumeration = {
                                ProxyFilter.Fields.NAME,
                                ProxyFilter.Fields.FILTER_TYPE,
                                ProxyFilter.Fields.MANIFEST,
                            }))
            List<String> fields) {

        fieldFilter.setTypedFields(Map.of(ProxyFilter.FIELDS_PARAM, fields));
        Map<String, Object> meta = new LinkedHashMap<>();

        return filterService.listFilters(meta)
                .thenApply(filters -> new ProxyFilter.DataList(filters, meta))
                .thenApply(Response::ok)
                .thenApply(ResponseBuilder::build);
    }

    @GET
    @Path("{filterId}")
    @Produces(MediaType.APPLICATION_JSON)
    @APIResponseSchema(ProxyFilter.Data.class)
    @APIResponse(responseCode = "404", ref = "NotFound")
    @APIResponse(responseCode = "500", ref = "ServerError")
    @APIResponse(responseCode = "504", ref = "ServerTimeout")
    @Authorized
    @ResourcePrivilege(Privilege.GET)
    public CompletionStage<Response> describeFilter(
            @Parameter(description = "Cluster identifier")
            @PathParam("clusterId")
            String clusterId,

            @Parameter(description = "Filter identifier")
            @PathParam("filterId")
            String filterId,

            @QueryParam(ProxyFilter.FIELDS_PARAM)
            @DefaultValue(ProxyFilter.Fields.DESCRIBE_DEFAULT)
            @StringEnumeration(
                    source = ProxyFilter.FIELDS_PARAM,
                    allowedValues = {
                        ProxyFilter.Fields.NAME,
                        ProxyFilter.Fields.FILTER_TYPE,
                        ProxyFilter.Fields.MANIFEST,
                    },
                    payload = ErrorCategory.InvalidQueryParameter.class)
            @Parameter(
                    description = FieldFilter.FIELDS_DESCR,
                    explode = Explode.FALSE,
                    allowEmptyValue = true,
                    schema = @Schema(
                            type = SchemaType.ARRAY,
                            implementation = String.class,
                            enumeration = {
                                ProxyFilter.Fields.NAME,
                                ProxyFilter.Fields.FILTER_TYPE,
                                ProxyFilter.Fields.MANIFEST,
                            }))
            List<String> fields) {

        fieldFilter.setTypedFields(Map.of(ProxyFilter.FIELDS_PARAM, fields));

        return filterService.describeFilter(filterId)
                .thenApply(ProxyFilter.Data::new)
                .thenApply(Response::ok)
                .thenApply(ResponseBuilder::build);
    }
}

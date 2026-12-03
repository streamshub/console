package io.streamshub.console.api;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import org.eclipse.microprofile.openapi.annotations.enums.Explode;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponseSchema;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import io.streamshub.console.api.model.ListFetchParams;
import io.streamshub.console.api.model.kafkaproxy.Proxy;
import io.streamshub.console.api.model.kafkaproxy.ProxyFilterParams;
import io.streamshub.console.api.security.Authorized;
import io.streamshub.console.api.security.ResourcePrivilege;
import io.streamshub.console.api.service.KafkaProxyService;
import io.streamshub.console.api.support.ErrorCategory;
import io.streamshub.console.api.support.FieldFilter;
import io.streamshub.console.api.support.ListRequestContext;
import io.streamshub.console.api.support.StringEnumeration;
import io.streamshub.console.config.security.Privilege;

@Path("kafkaproxies")
@Tag(name = "Kafka Proxy Resources")
public class KafkaProxiesResource {

    @Inject
    UriInfo uriInfo;

    @Inject
    KafkaProxyService proxyService;

    @Inject
    FieldFilter fieldFilter;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @APIResponseSchema(Proxy.DataList.class)
    @APIResponse(responseCode = "500", ref = "ServerError")
    @APIResponse(responseCode = "504", ref = "ServerTimeout")
    @Authorized
    @ResourcePrivilege(Privilege.LIST)
    public Response listKafkaProxies(
            @QueryParam(Proxy.FIELDS_PARAM)
            @DefaultValue(Proxy.Fields.LIST_DEFAULT)
            @StringEnumeration(
                    source = Proxy.FIELDS_PARAM,
                    allowedValues = {
                        Proxy.Fields.NAME,
                        Proxy.Fields.NAMESPACE,
                        Proxy.Fields.CREATION_TIMESTAMP,
                        Proxy.Fields.CONDITIONS,
                        Proxy.Fields.REPLICAS,
                        Proxy.Fields.VIRTUAL_CLUSTERS,
                        Proxy.Fields.RESOURCES,
                        Proxy.Fields.SERVICE_ACCOUNT_NAME,
                        Proxy.Fields.MANIFEST,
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
                                Proxy.Fields.NAME,
                                Proxy.Fields.NAMESPACE,
                                Proxy.Fields.CREATION_TIMESTAMP,
                                Proxy.Fields.CONDITIONS,
                                Proxy.Fields.REPLICAS,
                                Proxy.Fields.VIRTUAL_CLUSTERS,
                                Proxy.Fields.RESOURCES,
                                Proxy.Fields.SERVICE_ACCOUNT_NAME,
                                Proxy.Fields.MANIFEST,
                            }))
            List<String> fields,

            @Valid
            @BeanParam
            ListFetchParams listParams,

            @Valid
            @BeanParam
            ProxyFilterParams filters) {

        fieldFilter.setTypedFields(Map.of(Proxy.FIELDS_PARAM, fields));

        ListRequestContext<Proxy> listSupport = new ListRequestContext<>(
                filters,
                Proxy.Fields.COMPARATOR_BUILDER,
                uriInfo.getRequestUri(),
                listParams,
                Proxy::fromCursor);

        var proxyList = proxyService.listProxies(listSupport);
        var responseEntity = new Proxy.DataList(proxyList, listSupport);

        return Response.ok(responseEntity).build();
    }

    @GET
    @Path("{proxyId}")
    @Produces(MediaType.APPLICATION_JSON)
    @APIResponseSchema(Proxy.Data.class)
    @APIResponse(responseCode = "404", ref = "NotFound")
    @APIResponse(responseCode = "500", ref = "ServerError")
    @APIResponse(responseCode = "504", ref = "ServerTimeout")
    @Authorized
    @ResourcePrivilege(Privilege.GET)
    public Response describeKafkaProxy(
            @Parameter(description = "Kafka proxy identifier")
            @PathParam("proxyId")
            String proxyId,

            @QueryParam(Proxy.FIELDS_PARAM)
            @DefaultValue(Proxy.Fields.DESCRIBE_DEFAULT)
            @StringEnumeration(
                    source = Proxy.FIELDS_PARAM,
                    allowedValues = {
                        Proxy.Fields.NAME,
                        Proxy.Fields.NAMESPACE,
                        Proxy.Fields.CREATION_TIMESTAMP,
                        Proxy.Fields.CONDITIONS,
                        Proxy.Fields.REPLICAS,
                        Proxy.Fields.VIRTUAL_CLUSTERS,
                        Proxy.Fields.RESOURCES,
                        Proxy.Fields.SERVICE_ACCOUNT_NAME,
                        Proxy.Fields.MANIFEST,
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
                                Proxy.Fields.NAME,
                                Proxy.Fields.NAMESPACE,
                                Proxy.Fields.CREATION_TIMESTAMP,
                                Proxy.Fields.CONDITIONS,
                                Proxy.Fields.REPLICAS,
                                Proxy.Fields.VIRTUAL_CLUSTERS,
                                Proxy.Fields.RESOURCES,
                                Proxy.Fields.SERVICE_ACCOUNT_NAME,
                                Proxy.Fields.MANIFEST,
                            }))
            List<String> fields) {

        fieldFilter.setTypedFields(Map.of(Proxy.FIELDS_PARAM, fields));

        var proxy = proxyService.getProxy(proxyId);
        var responseEntity = new Proxy.Data(proxy);

        return Response.ok(responseEntity).build();
    }
}

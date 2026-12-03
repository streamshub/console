package io.streamshub.console.api.model.kafkaproxy;

import jakarta.ws.rs.QueryParam;

import org.eclipse.microprofile.openapi.annotations.enums.Explode;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;

import io.streamshub.console.api.model.FetchFilter;
import io.streamshub.console.api.model.FilterParams;
import io.streamshub.console.api.support.ErrorCategory;

import io.xlate.validation.constraints.Expression;

public class ProxyFilterParams extends FilterParams {

    @QueryParam("filter[name]")
    @Parameter(
        description = "Retrieve only Kafka proxies with a name matching this parameter",
        schema = @Schema(implementation = String[].class, minItems = 2),
        explode = Explode.FALSE)
    @Expression(
        when = "self != null",
        value = "self.operator == 'eq' || self.operator == 'in' || self.operator == 'like'",
        message = "unsupported filter operator, supported values: [ 'eq', 'in', 'like' ]",
        payload = ErrorCategory.InvalidQueryParameter.class,
        node = "filter[name]")
    @Expression(
        when = "self != null",
        value = "self.operands.size() >= 1",
        message = "at least 1 operand is required",
        payload = ErrorCategory.InvalidQueryParameter.class,
        node = "filter[name]")
    FetchFilter nameFilter;

    @QueryParam("filter[namespace]")
    @Parameter(
        description = "Retrieve only Kafka proxies in a namespace matching this parameter",
        schema = @Schema(implementation = String[].class, minItems = 2),
        explode = Explode.FALSE)
    @Expression(
        when = "self != null",
        value = "self.operator == 'eq' || self.operator == 'in' || self.operator == 'like'",
        message = "unsupported filter operator, supported values: [ 'eq', 'in', 'like' ]",
        payload = ErrorCategory.InvalidQueryParameter.class,
        node = "filter[namespace]")
    @Expression(
        when = "self != null",
        value = "self.operands.size() >= 1",
        message = "at least 1 operand is required",
        payload = ErrorCategory.InvalidQueryParameter.class,
        node = "filter[namespace]")
    FetchFilter namespaceFilter;

    @Override
    protected void buildPredicates() {
        maybeAddPredicate(nameFilter, Proxy.class, Proxy::name);
        maybeAddPredicate(namespaceFilter, Proxy.class, Proxy::namespace);
    }
}

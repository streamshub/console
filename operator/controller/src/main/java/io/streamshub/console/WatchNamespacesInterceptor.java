package io.streamshub.console;

import jakarta.annotation.Priority;

import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorContext;
import io.smallrye.config.ConfigValue;

/**
 * Treats an empty {@code quarkus.operator-sdk.namespaces} property as unset so that an empty
 * {@code CONSOLE_WATCH_NAMESPACES} value means the default (the operator's own namespace)
 * instead of every namespace.
 *
 * <p>Without this interceptor the property expression resolves an empty environment variable
 * to an empty value, which the Quarkus Operator SDK treats as "watch all namespaces".</p>
 */
@Priority(5000)
public class WatchNamespacesInterceptor implements ConfigSourceInterceptor {

    static final String NAMESPACES_PROPERTY = "quarkus.operator-sdk.namespaces";
    static final String DEFAULT_NAMESPACES = "JOSDK_WATCH_CURRENT";

    @Override
    public ConfigValue getValue(ConfigSourceInterceptorContext context, String name) {
        ConfigValue value = context.proceed(name);

        if (NAMESPACES_PROPERTY.equals(name)
                && value != null
                && value.getValue() != null
                && value.getValue().isBlank()) {
            return ConfigValue.builder()
                    .withName(name)
                    .withValue(DEFAULT_NAMESPACES)
                    .build();
        }

        return value;
    }
}

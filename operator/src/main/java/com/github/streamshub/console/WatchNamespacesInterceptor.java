package com.github.streamshub.console;

import java.util.Arrays;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import jakarta.annotation.Priority;

import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorContext;
import io.smallrye.config.ConfigValue;

/**
 * Normalizes the {@code quarkus.operator-sdk.namespaces} property so that a value naming no
 * namespace means the default (the operator's own namespace) instead of every namespace.
 *
 * <p>The Quarkus Operator SDK reads the property as a list and watches all namespaces when
 * the list is missing. SmallRye Config treats an empty value, and a list whose entries are
 * all empty (for example {@code ","}), as missing. Entries are also trimmed, so that
 * {@code "a, b"} names the namespaces {@code a} and {@code b}.</p>
 */
@Priority(5000)
public class WatchNamespacesInterceptor implements ConfigSourceInterceptor {

    static final String NAMESPACES_PROPERTY = "quarkus.operator-sdk.namespaces";
    static final String DEFAULT_NAMESPACES = "JOSDK_WATCH_CURRENT";

    @Override
    public ConfigValue getValue(ConfigSourceInterceptorContext context, String name) {
        ConfigValue value = context.proceed(name);

        if (!NAMESPACES_PROPERTY.equals(name) || value == null || value.getValue() == null) {
            return value;
        }

        String namespaces = Arrays.stream(value.getValue().split(","))
                .map(String::trim)
                .filter(Predicate.not(String::isEmpty))
                .collect(Collectors.joining(","));

        return value.withValue(namespaces.isEmpty() ? DEFAULT_NAMESPACES : namespaces);
    }
}

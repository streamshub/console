package io.streamshub.console.api.support;

import java.util.List;

import io.streamshub.console.config.AutodiscoveryConfig;

public final class NamespaceResolver {

    private NamespaceResolver() {
    }

    /**
     * Namespaces to watch for the given config: empty when discovery is off (opt-in);
     * otherwise the configured namespaces, de-duplicated, with the "*" sentinel passed
     * through for the caller to map to an all-namespaces watch.
     *
     * @param config autodiscovery configuration, may be {@code null}
     * @return namespaces to watch, empty when discovery is disabled
     */
    public static List<String> resolve(AutodiscoveryConfig config) {
        if (config == null || !config.isEnabled()) {
            return List.of();
        }

        return config.getNamespaces()
                .stream()
                .filter(namespace -> namespace != null && !namespace.isBlank())
                .distinct()
                .toList();
    }
}

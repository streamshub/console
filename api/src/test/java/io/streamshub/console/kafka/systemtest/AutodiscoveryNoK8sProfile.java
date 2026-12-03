package io.streamshub.console.kafka.systemtest;

import java.util.List;
import java.util.Map;

/**
 * Autodiscovery configured while the Kubernetes client is disabled. The devservices Kubernetes
 * API server is also disabled, because no informer should be created.
 */
public class AutodiscoveryNoK8sProfile extends AutodiscoveryTestProfile {

    @Override
    protected String configResource() {
        return "/config-proxy-nok8s.yaml";
    }

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of();
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "console.config-path", getClass().getResource(configResource()).getPath(),
                "console.security.cache-permissions", "false",
                "quarkus.quinoa", "true",
                "quarkus.quinoa.dev-server", "false",
                "quarkus.kubernetes-client.devservices.enabled", "false");
    }
}

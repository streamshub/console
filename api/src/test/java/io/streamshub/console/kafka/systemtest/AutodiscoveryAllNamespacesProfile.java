package io.streamshub.console.kafka.systemtest;

/**
 * Autodiscovery enabled for all namespaces ({@code autodiscovery.namespaces: ["*"]}).
 */
public class AutodiscoveryAllNamespacesProfile extends AutodiscoveryTestProfile {

    @Override
    protected String configResource() {
        return "/config-proxy-all.yaml";
    }
}

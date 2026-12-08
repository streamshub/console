package io.streamshub.console.kafka.systemtest;

/**
 * Autodiscovery scoped to a single namespace ({@code autodiscovery.namespaces: ["proxy-listed"]}),
 * used to prove per-informer namespace scoping.
 */
public class AutodiscoveryScopedProfile extends AutodiscoveryTestProfile {

    public static final String LISTED_NAMESPACE = "proxy-listed";
    public static final String UNLISTED_NAMESPACE = "proxy-unlisted";

    @Override
    protected String configResource() {
        return "/config-proxy-scoped.yaml";
    }
}

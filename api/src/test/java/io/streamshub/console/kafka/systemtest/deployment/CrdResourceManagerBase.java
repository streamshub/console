package io.streamshub.console.kafka.systemtest.deployment;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Base for test resource managers that install CRDs against the Quarkus devservices Kubernetes
 * API prior to the application starting. Provides the shared plumbing to read the devservices
 * connection properties and build a {@link KubernetesClient} pointed at that API; subclasses
 * implement {@link #start()} to apply the CRDs they need.
 */
public abstract class CrdResourceManagerBase implements QuarkusTestResourceLifecycleManager, DevServicesContext.ContextAware {

    private static final String PREFIX = "quarkus.kubernetes-client.";

    protected DevServicesContext context;
    protected Map<String, String> devConfig;

    @Override
    public void setIntegrationTestContext(DevServicesContext context) {
        this.context = context;
        this.devConfig = context.devServicesProperties();
    }

    <T> Optional<T> get(String key, Function<String, T> mapper) {
        return Optional.ofNullable(devConfig.get(PREFIX + key))
            .map(mapper);
    }

    Optional<String> get(String key) {
        return get(key, Function.identity());
    }

    <T> T get(String key, Function<String, T> mapper, Supplier<T> defaultValue) {
        return get(key, mapper).orElseGet(defaultValue);
    }

    String get(String key, Supplier<String> defaultValue) {
        return get(key, Function.identity())
                .orElseGet(defaultValue);
    }

    Integer durationMs(String key, Supplier<Integer> defaultValue) {
        return get(key, Duration::parse)
                .map(Duration::toMillis)
                .map(Long::intValue)
                .orElseGet(defaultValue);
    }

    @Override
    public void stop() {
        // No-op
    }

    protected KubernetesClient buildClient() {
        Config base = Config.autoConfigure(null);

        return new KubernetesClientBuilder()
            .editOrNewConfig()
                .withTrustCerts(get("trust-certs", Boolean::parseBoolean, base::isTrustCerts))
                .withWatchReconnectLimit(get("watch-reconnect-limit", Integer::parseInt, base::getWatchReconnectLimit))
                .withWatchReconnectInterval(durationMs("watch-reconnect-interval", base::getWatchReconnectInterval))
                .withConnectionTimeout(durationMs("connection-timeout", base::getConnectionTimeout))
                .withRequestTimeout(durationMs("request-timeout", base::getRequestTimeout))
                .withMasterUrl(get("api-server-url").or(() -> get("master-url")).orElseGet(base::getMasterUrl))
                .withNamespace(get("namespace", base::getNamespace))
                .withUsername(get("username", base::getUsername))
                .withPassword(get("password", base::getPassword))
                .withCaCertFile(get("ca-cert-file", base::getCaCertFile))
                .withCaCertData(get("ca-cert-data", base::getCaCertData))
                .withClientCertFile(get("client-cert-file", base::getClientCertFile))
                .withClientCertData(get("client-cert-data", base::getClientCertData))
                .withClientKeyFile(get("client-key-file", base::getClientKeyFile))
                .withClientKeyData(get("client-key-data", base::getClientKeyData))
                .withClientKeyPassphrase(get("client-key-passphrase", base::getClientKeyPassphrase))
                .withClientKeyAlgo(get("client-key-algo", base::getClientKeyAlgo))
                .withHttpProxy(get("http-proxy", base::getHttpProxy))
                .withHttpsProxy(get("https-proxy", base::getHttpsProxy))
                .withProxyUsername(get("proxy-username", base::getProxyUsername))
                .withProxyPassword(get("proxy-password", base::getProxyPassword))
                .withNoProxy(get("no-proxy", s -> s.split(",")).orElseGet(base::getNoProxy))
            .endConfig()
            .build();
    }
}

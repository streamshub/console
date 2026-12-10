package io.streamshub.console.api.support;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import io.streamshub.console.config.ClientTlsConfig;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaConnectConfig;
import io.streamshub.console.config.PrometheusConfig;
import io.streamshub.console.config.SchemaRegistryConfig;
import io.streamshub.console.config.Trustable;
import io.streamshub.console.config.authentication.Authenticated;
import io.streamshub.console.config.security.OidcConfig;

import io.quarkus.oidc.common.runtime.config.OidcCommonConfigBuilder;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.Vertx;

@ApplicationScoped
public class TrustStoreSupport {

    private static final Logger LOGGER = Logger.getLogger(TrustStoreSupport.class);
    private static final String TRUST_PREFIX_KAFKA_CONNECT = "kafka-connect:";
    private static final String TRUST_PREFIX_METRICS = "metrics-source:";
    private static final String TRUST_PREFIX_SCHEMA_REGISTRY = "schema-registry:";
    private static final String TRUST_PREFIX_OIDC_PROVIDER = "oidc-provider:";

    TlsConfigurationRegistry tlsRegistry;

    Vertx vertx;

    @Inject
    public TrustStoreSupport(Vertx vertx, TlsConfigurationRegistry tlsRegistry, ConsoleConfig config) {
        this.vertx = vertx;
        this.tlsRegistry = tlsRegistry;
        registerTrustStores(config);
    }

    /*
     * public for testing only
     */
    public static String trustConfigName(Trustable trustable, Trustable context) {
        Objects.requireNonNull(trustable);

        if (context != null) {
            return trustConfigName(context, null) + ':' + trustable.getName();
        } else if (trustable instanceof KafkaConnectConfig) {
            return TRUST_PREFIX_KAFKA_CONNECT + trustable.getName();
        } else if (trustable instanceof PrometheusConfig) {
            return TRUST_PREFIX_METRICS + trustable.getName();
        } else if (trustable instanceof SchemaRegistryConfig) {
            return TRUST_PREFIX_SCHEMA_REGISTRY + trustable.getName();
        } else if (trustable instanceof OidcConfig) {
            return TRUST_PREFIX_OIDC_PROVIDER + trustable.getName();
        }

        throw new IllegalArgumentException("Unknown trustable: " + trustable);
    }

    public Optional<TlsConfiguration> getTlsConfiguration(Trustable trustable, Trustable context) {
        return tlsRegistry.get(trustConfigName(trustable, context));
    }

    /**
     * Extract trust store and TLS policy (protocols and named groups) configuration
     * and register with the TLS registry. Values given on an individual connection
     * take precedence over the {@link ConsoleConfig#getClientTls() client TLS}
     * defaults. A registry entry is created only when at least one value is present.
     */
    public void registerTrustStores(ConsoleConfig config) {
        var clientTls = config.getClientTls();

        registerTrustStores(config.getKafkaConnectClusters(), null, clientTls);
        registerTrustStores(config.getMetricsSources(), null, clientTls);
        registerTrustStores(config.getSchemaRegistries(), null, clientTls);

        var oidcConfig = config.getSecurity().getOidc();
        if (oidcConfig != null) {
            registerTrustStores(List.of(oidcConfig), null, clientTls);
        }
    }

    private void registerTrustStores(List<? extends Trustable> trustables, Trustable context, ClientTlsConfig clientTls) {
        for (var source : trustables) {
            var trustStore = effective(source, clientTls, Trustable::getTrustStore, ClientTlsConfig::getTrustStore);
            var protocols = effective(source, clientTls, Trustable::getProtocols, ClientTlsConfig::getProtocols);
            var namedGroups = effective(source, clientTls, Trustable::getNamedGroups, ClientTlsConfig::getNamedGroups);

            if (trustStore != null || protocols != null || namedGroups != null) {
                String name = trustConfigName(source, context);
                var tlsConfig = new TrustedTlsConfiguration(name, vertx, trustStore, protocols, namedGroups);
                this.tlsRegistry.register(name, tlsConfig);
            }

            if (source instanceof Authenticated auth) {
                auth.getTrustableAuthentication()
                    .ifPresent(trustableAuth -> registerTrustStores(List.of(trustableAuth), source, clientTls));
            }
        }
    }

    /**
     * Select the value configured on the connection itself, falling back to the
     * client TLS default when the connection has no value.
     */
    private static <T> T effective(Trustable source, ClientTlsConfig clientTls,
            Function<Trustable, T> fromSource, Function<ClientTlsConfig, T> fromDefaults) {

        T value = fromSource.apply(source);

        if (value == null && clientTls != null) {
            value = fromDefaults.apply(clientTls);
        }

        return value;
    }

    public void configureTruststoreFile(Trustable trustable, Trustable context, OidcCommonConfigBuilder<?> builder) {
        final String bucketName = trustConfigName(trustable, context);

        tlsRegistry.get(bucketName).ifPresentOrElse(
            tlsBucket -> builder.tlsConfigurationName(bucketName),
            () -> {
                if (trustable.getTrustStore() != null) {
                    LOGGER.warnf("No truststore found for bucket '%s'", bucketName);
                }
            }
        );
    }
}

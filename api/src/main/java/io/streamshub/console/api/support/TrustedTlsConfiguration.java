package io.streamshub.console.api.support;

import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

import io.streamshub.console.config.TrustStoreConfig;
import io.streamshub.console.config.TrustStoreConfig.Type;
import io.streamshub.console.config.Value;

import io.quarkus.tls.BaseTlsConfiguration;
import io.quarkus.tls.TrustStoreAndTrustOptions;
import io.quarkus.tls.runtime.CertificateRecorder;
import io.quarkus.tls.runtime.config.JKSTrustStoreConfig;
import io.quarkus.tls.runtime.config.KeyStoreConfig;
import io.quarkus.tls.runtime.config.OtherTrustStoreConfig;
import io.quarkus.tls.runtime.config.P12TrustStoreConfig;
import io.quarkus.tls.runtime.config.PemCertsConfig;
import io.quarkus.tls.runtime.config.PqcEnforcementPolicy;
import io.quarkus.tls.runtime.config.SslEngineType;
import io.quarkus.tls.runtime.config.TrustStoreCredentialProviderConfig;
import io.vertx.core.Vertx;
import io.vertx.core.net.SSLOptions;
import io.vertx.core.net.TrustOptions;

/**
 * TLS configuration to be used by various clients in the console, e.g.
 * Prometheus and Apicurio registry.
 *
 * This class is based on the Quarkus
 * {@link io.quarkus.tls.runtime.VertxCertificateHolder VertxCertificateHolder},
 * but with support only for trust stores. Instances are created based on the
 * console configuration YAML and registered with the Quarkus
 * {@link io.quarkus.tls.TlsConfigurationRegistry TlsConfigurationRegistry} at
 * runtime.
 * <p>
 * The trust store is optional. When it is omitted, the JVM default trust
 * managers are used. The enabled protocols and named groups (key exchange
 * schemes) are optional as well, defaulting to {@code TLSv1.3} and
 * {@code TLSv1.2} with the JVM default named groups.
 */
class TrustedTlsConfiguration extends BaseTlsConfiguration {

    static final Set<String> DEFAULT_PROTOCOLS = Set.of("TLSv1.3", "TLSv1.2");

    private final Vertx vertx;
    private final TrustOptions trustOptions;
    private final KeyStore trustStore;
    private final BucketConfig bucketConfig;

    /**
     * @param name        name of the TLS configuration in the registry
     * @param vertx       Vert.x instance used to load the trust store
     * @param config      trust store configuration, may be {@code null}
     * @param protocols   enabled TLS protocols, may be {@code null} or empty
     * @param namedGroups enabled TLS named groups, may be {@code null} or empty
     */
    public TrustedTlsConfiguration(String name, Vertx vertx, TrustStoreConfig config,
            List<String> protocols, List<String> namedGroups) {
        this.vertx = vertx;
        this.bucketConfig = new BucketConfig(config, protocols, namedGroups);

        var trustStoreResult = load(name, vertx);

        if (trustStoreResult != null) {
            trustOptions = trustStoreResult.options;
            trustStore = trustStoreResult.trustStore;
        } else {
            trustOptions = null;
            trustStore = null;
        }
    }

    TrustStoreAndTrustOptions load(String name, Vertx vertx) {
        return CertificateRecorder.getTrustStore(bucketConfig, vertx, name);
    }

    @Override
    public TrustOptions getTrustStoreOptions() {
        return trustOptions;
    }

    @Override
    public KeyStore getTrustStore() {
        return trustStore;
    }

    @Override
    public synchronized SSLOptions getSSLOptions() {
        SSLOptions options = new SSLOptions();
        options.setTrustOptions(trustOptions);
        options.setUseAlpn(bucketConfig.alpn());
        options.setSslHandshakeTimeoutUnit(TimeUnit.SECONDS);
        options.setSslHandshakeTimeout(bucketConfig.handshakeTimeout().toSeconds());
        options.setEnabledSecureTransportProtocols(bucketConfig.protocols());
        bucketConfig.keyExchangeGroups().ifPresent(options::setKeyExchangeGroups);
        options.setPqcEnforcementPolicy(toVertxPqcPolicy(bucketConfig.pqcEnforcementPolicy()));
        return options;
    }

    private static io.vertx.core.net.PqcEnforcementPolicy toVertxPqcPolicy(PqcEnforcementPolicy policy) {
        return switch (policy) {
            case STRICT -> io.vertx.core.net.PqcEnforcementPolicy.STRICT;
            case CLIENT_NEGOTIATED -> io.vertx.core.net.PqcEnforcementPolicy.CLIENT_NEGOTIATED;
            case RELAXED -> io.vertx.core.net.PqcEnforcementPolicy.RELAXED;
        };
    }

    @Override
    public synchronized SSLContext createSSLContext() throws Exception {
        TrustManager[] trustManagers = null;

        if (trustOptions != null) {
            TrustManagerFactory trustManagerFactory = trustOptions.getTrustManagerFactory(vertx);
            trustManagers = trustManagerFactory.getTrustManagers();
        }

        // Null trust managers cause the JVM default trust managers to be used
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trustManagers, new SecureRandom());
        return sslContext;
    }

    private static class BucketConfig implements io.quarkus.tls.runtime.config.TlsBucketConfig {
        private final Optional<io.quarkus.tls.runtime.config.TrustStoreConfig> tsConfig;
        private final Set<String> protocols;
        private final Optional<List<String>> namedGroups;

        BucketConfig(TrustStoreConfig config, List<String> protocols, List<String> namedGroups) {
            this.tsConfig = Optional.ofNullable(config).map(CommonTrustStoreConfig::new);
            this.protocols = protocols == null || protocols.isEmpty()
                    ? DEFAULT_PROTOCOLS
                    : new LinkedHashSet<>(protocols);
            this.namedGroups = Optional.ofNullable(namedGroups).filter(groups -> !groups.isEmpty());
        }

        @Override
        public Optional<KeyStoreConfig> keyStore() {
            return Optional.empty();
        }

        @Override
        public Optional<io.quarkus.tls.runtime.config.TrustStoreConfig> trustStore() {
            return tsConfig;
        }

        @Override
        public Optional<List<String>> cipherSuites() {
            return Optional.empty();
        }

        @Override
        public Set<String> protocols() {
            return protocols;
        }

        @Override
        public Duration handshakeTimeout() {
            return Duration.ofSeconds(10);
        }

        @Override
        public boolean alpn() {
            return true;
        }

        @Override
        public Optional<List<Path>> certificateRevocationList() {
            return Optional.empty();
        }

        @Override
        public boolean trustAll() {
            return false;
        }

        @Override
        public Optional<String> hostnameVerificationAlgorithm() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> reloadPeriod() {
            return Optional.empty();
        }

        /**
         * Derived from the configured named groups: enforced when groups are
         * configured, otherwise no enforcement.
         */
        @Override
        public PqcEnforcementPolicy pqcEnforcementPolicy() {
            return namedGroups.isPresent() ? PqcEnforcementPolicy.STRICT : PqcEnforcementPolicy.RELAXED;
        }

        @Override
        public Optional<List<String>> keyExchangeGroups() {
            return namedGroups;
        }

        @Override
        public Optional<SslEngineType> sslEngine() {
            return Optional.empty();
        }
    }

    private static class CommonTrustStoreConfig implements io.quarkus.tls.runtime.config.TrustStoreConfig,
            JKSTrustStoreConfig, P12TrustStoreConfig, PemCertsConfig {
        private final TrustStoreConfig config;
        private final TrustStoreConfig.Type type;
        private final Value content;

        CommonTrustStoreConfig(TrustStoreConfig config) {
            this.config = config;
            this.type = config.getType();
            this.content = config.getContent();
        }

        @Override
        public TrustStoreCredentialProviderConfig credentialsProvider() {
            return null;
        }

        @Override
        public CertificateExpiryPolicy certificateExpirationPolicy() {
            return CertificateExpiryPolicy.WARN;
        }

        private <C> Optional<C> optionalType(Type type, Class<C> target) {
            return this.type != type ? Optional.empty() : Optional.of(target.cast(this));
        }

        // Methods for PEM trust stores

        @Override
        public Optional<PemCertsConfig> pem() {
            return optionalType(Type.PEM, PemCertsConfig.class);
        }

        @Override
        public Optional<List<Path>> certs() {
            return Optional.of(List.of(Path.of(content.getValueFrom())));
        }

        // Methods for JKS and P12 trust stores

        @Override
        public Optional<JKSTrustStoreConfig> jks() {
            return optionalType(Type.JKS, JKSTrustStoreConfig.class);
        }

        @Override
        public Optional<P12TrustStoreConfig> p12() {
            return optionalType(Type.PKCS12, P12TrustStoreConfig.class);
        }

        @Override
        public Path path() {
            return Path.of(content.getValueFrom());
        }

        @Override
        public Optional<String> password() {
            return Value.getOptional(config.getPassword());
        }

        @Override
        public Optional<String> alias() {
            return Optional.ofNullable(config.getAlias());
        }

        @Override
        public Optional<String> provider() {
            return Optional.empty();
        }

        @Override
        public Optional<List<Path>> certDirs() {
            return Optional.empty();
        }

        @Override
        public Optional<OtherTrustStoreConfig> other() {
            return Optional.empty();
        }
    }
}

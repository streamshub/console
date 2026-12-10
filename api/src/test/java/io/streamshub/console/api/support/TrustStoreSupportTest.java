package io.streamshub.console.api.support;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.config.ClientTlsConfig;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaConnectConfig;
import io.streamshub.console.config.SchemaRegistryConfig;
import io.streamshub.console.config.security.OidcConfig;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.Vertx;
import io.vertx.core.net.PqcEnforcementPolicy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class TrustStoreSupportTest {

    @Inject
    Vertx vertx;

    ConsoleConfig config;
    Map<String, TlsConfiguration> registered;
    TlsConfigurationRegistry registry;

    @BeforeEach
    void setup() {
        config = new ConsoleConfig();
        registered = new HashMap<>();
        registry = new TlsConfigurationRegistry() {
            @Override
            public Optional<TlsConfiguration> get(String name) {
                return Optional.ofNullable(registered.get(name));
            }

            @Override
            public Optional<TlsConfiguration> getDefault() {
                return Optional.empty();
            }

            @Override
            public void register(String name, TlsConfiguration configuration) {
                registered.put(name, configuration);
            }
        };
    }

    private TrustStoreSupport support() {
        return new TrustStoreSupport(vertx, registry, config);
    }

    private static KafkaConnectConfig connect(String name) {
        var connect = new KafkaConnectConfig();
        connect.setName(name);
        connect.setUrl("https://connect.example.com");
        return connect;
    }

    private static SchemaRegistryConfig registry(String name) {
        var registry = new SchemaRegistryConfig();
        registry.setName(name);
        registry.setUrl("https://registry.example.com");
        return registry;
    }

    @Test
    void testNothingConfiguredRegistersNoTlsConfiguration() {
        config.getKafkaConnectClusters().add(connect("connect1"));

        var support = support();

        assertTrue(registered.isEmpty());
        assertTrue(support.getTlsConfiguration(connect("connect1"), null).isEmpty());
    }

    @Test
    void testConnectionValuesAreApplied() {
        var connect = connect("connect1");
        connect.setProtocols(List.of("TLSv1.3"));
        connect.setNamedGroups(List.of("X25519MLKEM768"));
        config.getKafkaConnectClusters().add(connect);

        var sslOptions = support().getTlsConfiguration(connect, null).orElseThrow().getSSLOptions();

        assertEquals(Set.of("TLSv1.3"), sslOptions.getEnabledSecureTransportProtocols());
        assertEquals(List.of("X25519MLKEM768"), sslOptions.getKeyExchangeGroups());
        assertEquals(PqcEnforcementPolicy.STRICT, sslOptions.getPqcEnforcementPolicy());
    }

    @Test
    void testClientTlsDefaultsAppliedWhenConnectionHasNoValues() {
        var clientTls = new ClientTlsConfig();
        clientTls.setProtocols(List.of("TLSv1.3"));
        clientTls.setNamedGroups(List.of("X25519MLKEM768"));
        config.setClientTls(clientTls);

        var connect = connect("connect1");
        var registry = registry("registry1");
        config.getKafkaConnectClusters().add(connect);
        config.getSchemaRegistries().add(registry);

        var support = support();

        for (var trustable : List.of(connect, registry)) {
            var sslOptions = support.getTlsConfiguration(trustable, null).orElseThrow().getSSLOptions();
            assertEquals(Set.of("TLSv1.3"), sslOptions.getEnabledSecureTransportProtocols());
            assertEquals(List.of("X25519MLKEM768"), sslOptions.getKeyExchangeGroups());
        }
    }

    @Test
    void testConnectionValuesTakePrecedenceOverClientTlsPerField() {
        var clientTls = new ClientTlsConfig();
        clientTls.setProtocols(List.of("TLSv1.3"));
        clientTls.setNamedGroups(List.of("X25519MLKEM768"));
        config.setClientTls(clientTls);

        // Overrides only the protocols, named groups are inherited
        var connect = connect("connect1");
        connect.setProtocols(List.of("TLSv1.2", "TLSv1.3"));
        config.getKafkaConnectClusters().add(connect);

        var sslOptions = support().getTlsConfiguration(connect, null).orElseThrow().getSSLOptions();

        assertEquals(Set.of("TLSv1.2", "TLSv1.3"), sslOptions.getEnabledSecureTransportProtocols());
        assertEquals(List.of("X25519MLKEM768"), sslOptions.getKeyExchangeGroups());
    }

    @Test
    void testDefaultProtocolsAndRelaxedPqcWhenOnlyNamedGroupsAbsent() {
        var clientTls = new ClientTlsConfig();
        clientTls.setProtocols(List.of("TLSv1.3"));
        config.setClientTls(clientTls);

        var connect = connect("connect1");
        config.getKafkaConnectClusters().add(connect);

        var sslOptions = support().getTlsConfiguration(connect, null).orElseThrow().getSSLOptions();

        assertEquals(Set.of("TLSv1.3"), sslOptions.getEnabledSecureTransportProtocols());
        assertTrue(sslOptions.getKeyExchangeGroups() == null || sslOptions.getKeyExchangeGroups().isEmpty());
        assertEquals(PqcEnforcementPolicy.RELAXED, sslOptions.getPqcEnforcementPolicy());
    }

    @Test
    void testUnsetProtocolsFallBackToTlsDefaults() {
        var connect = connect("connect1");
        connect.setNamedGroups(List.of("X25519MLKEM768"));
        config.getKafkaConnectClusters().add(connect);

        var sslOptions = support().getTlsConfiguration(connect, null).orElseThrow().getSSLOptions();

        assertEquals(Set.of("TLSv1.3", "TLSv1.2"), sslOptions.getEnabledSecureTransportProtocols());
    }

    @Test
    void testOidcProviderReceivesClientTlsDefaults() {
        var clientTls = new ClientTlsConfig();
        clientTls.setProtocols(List.of("TLSv1.3"));
        config.setClientTls(clientTls);

        var oidc = new OidcConfig();
        config.getSecurity().setOidc(oidc);

        var sslOptions = support().getTlsConfiguration(oidc, null).orElseThrow().getSSLOptions();

        assertEquals(Set.of("TLSv1.3"), sslOptions.getEnabledSecureTransportProtocols());
    }
}

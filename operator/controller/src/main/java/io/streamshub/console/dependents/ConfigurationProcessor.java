package io.streamshub.console.dependents;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.AbstractConfig;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.config.SslConfigs;
import org.jboss.logging.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.streamshub.console.ReconciliationException;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.spec.Credentials;
import io.streamshub.console.api.v1alpha1.spec.KafkaCluster;
import io.streamshub.console.api.v1alpha1.spec.KafkaConnect;
import io.streamshub.console.api.v1alpha1.spec.SchemaRegistry;
import io.streamshub.console.api.v1alpha1.spec.TrustStore;
import io.streamshub.console.api.v1alpha1.spec.Value;
import io.streamshub.console.api.v1alpha1.spec.authentication.Authentication;
import io.streamshub.console.api.v1alpha1.spec.metrics.MetricsSource;
import io.streamshub.console.api.v1alpha1.spec.metrics.MetricsSource.Type;
import io.streamshub.console.api.v1alpha1.spec.metrics.MetricsSourceAuthentication;
import io.streamshub.console.api.v1alpha1.spec.security.GlobalSecurity;
import io.streamshub.console.api.v1alpha1.spec.security.Oidc;
import io.streamshub.console.api.v1alpha1.spec.security.Security;
import io.streamshub.console.api.v1alpha1.status.Condition.Reasons;
import io.streamshub.console.api.v1alpha1.status.Condition.Types;
import io.streamshub.console.api.v1alpha1.status.ConditionBuilder;
import io.streamshub.console.api.v1alpha1.status.ConsoleStatus;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.config.KafkaConnectConfig;
import io.streamshub.console.config.PrometheusConfig;
import io.streamshub.console.config.SchemaRegistryConfig;
import io.streamshub.console.config.TlsConfigBuilder;
import io.streamshub.console.config.TrustStoreConfig;
import io.streamshub.console.config.TrustStoreConfigBuilder;
import io.streamshub.console.config.ValueBuilder;
import io.streamshub.console.config.authentication.Authenticated;
import io.streamshub.console.config.authentication.AuthenticationConfigBuilder;
import io.streamshub.console.config.authentication.OIDC;
import io.streamshub.console.config.security.AuditConfigBuilder;
import io.streamshub.console.config.security.Decision;
import io.streamshub.console.config.security.GlobalSecurityConfig;
import io.streamshub.console.config.security.OidcConfig;
import io.streamshub.console.config.security.OidcConfigBuilder;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.RoleConfigBuilder;
import io.streamshub.console.config.security.RuleConfigBuilder;
import io.streamshub.console.config.security.SecurityConfig;
import io.streamshub.console.config.security.SubjectConfigBuilder;
import io.streamshub.console.dependents.support.ConfigSupport;
import io.streamshub.console.dependents.support.DexConfig;
import io.streamshub.console.support.KafkaConfigs;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.EventBuilder;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.openshift.api.model.Route;
import io.fabric8.openshift.api.model.RouteIngress;
import io.javaoperatorsdk.operator.api.reconciler.Context;
import io.javaoperatorsdk.operator.api.reconciler.dependent.DependentResource;
import io.javaoperatorsdk.operator.api.reconciler.dependent.ReconcileResult;
import io.javaoperatorsdk.operator.processing.dependent.workflow.Condition;
import io.strimzi.api.kafka.model.kafka.Kafka;
import io.strimzi.api.kafka.model.kafka.KafkaStatus;
import io.strimzi.api.kafka.model.kafka.listener.GenericKafkaListener;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthentication;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthenticationCustom;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthenticationScramSha512;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthenticationTls;
import io.strimzi.api.kafka.model.kafka.listener.ListenerStatus;
import io.strimzi.api.kafka.model.user.KafkaUser;
import io.strimzi.api.kafka.model.user.KafkaUserAuthentication;
import io.strimzi.api.kafka.model.user.KafkaUserScramSha512ClientAuthentication;
import io.strimzi.api.kafka.model.user.KafkaUserSpec;
import io.strimzi.api.kafka.model.user.KafkaUserStatus;
import io.strimzi.api.kafka.model.user.KafkaUserTlsClientAuthentication;

import static io.streamshub.console.dependents.support.ConfigSupport.getResource;
import static io.streamshub.console.dependents.support.ConfigSupport.getValue;
import static io.streamshub.console.dependents.support.ConfigSupport.resourceSupported;
import static io.streamshub.console.dependents.support.ConfigSupport.setConfigVars;

/**
 * Virtual resource that is a dependency of all other resources (directly or
 * indirectly). This resource handles the processing of the configuration stored
 * in the Console custom resource, mapping it to the corresponding console
 * application configurations or other Kubernetes resources (e.g. Volumes and
 * VolumeMounts) that will be used later in the reconciliation process.
 */
@ApplicationScoped
public class ConfigurationProcessor extends BaseVirtualResource {

    public static final String NAME = "ConfigurationProcessor"; // NOSONAR

    private static final Logger LOGGER = Logger.getLogger(ConfigurationProcessor.class);
    private static final Set<String> ILLEGAL_KAFKA_PROPERTIES = Set.of(AbstractConfig.CONFIG_PROVIDERS_CONFIG);
    private static final String EMBEDDED_METRICS_NAME = "streamshub.console.embedded-prometheus";
    private static final String OIDC_PROVIDER_TRUST_NAME = "oidc-provider";
    private static final String NETWORK_POLICY_EDGE_UNKNOWN_MESSAGE = """
            NetworkPolicy is enabled, but the source of ingress traffic to the console cannot be determined. \
            The console and Dex NetworkPolicies were not created. \
            Configure spec.networking.networkPolicy.ingress.from to create them.""";
    private static final String CONFIG_KEY = "console-config.yaml";
    private static final Random RANDOM = new SecureRandom();

    @Inject
    Validator validator;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    ConsoleSecret consoleSecret;

    @Inject
    DexService dexService;

    @Inject
    DexServiceAccount dexServiceAccount;

    @Inject
    PrometheusService prometheusService;

    public static class Postcondition implements Condition<HasMetadata, Console> {
        @Override
        public boolean isMet(DependentResource<HasMetadata, Console> dependentResource,
                Console primary,
                Context<Console> context) {

            return context.managedWorkflowAndDependentResourceContext().getMandatory(NAME, Boolean.class);
        }
    }

    public ConfigurationProcessor() {
        super(NAME);
    }

    @Override
    public ReconcileResult<HasMetadata> reconcile(Console primary, Context<Console> context) {
        if (buildSecretData(primary, context)) {
            LOGGER.debugf("Validation gate passed: %s/%s",
                    primary.getMetadata().getNamespace(),
                    primary.getMetadata().getName());
            context.managedWorkflowAndDependentResourceContext().put(NAME, Boolean.TRUE);
        } else {
            LOGGER.debugf("Validation gate failed: %s/%s; %s",
                    primary.getMetadata().getNamespace(),
                    primary.getMetadata().getName(),
                    primary.getStatus().getCondition(Types.ERROR).getMessage());
            context.managedWorkflowAndDependentResourceContext().put(NAME, Boolean.FALSE);
        }

        return ReconcileResult.noOperation(primary);
    }

    private boolean buildSecretData(Console primary, Context<Console> context) {
        ConsoleStatus status = primary.getOrCreateStatus();
        Map<String, String> desiredData = new LinkedHashMap<>();
        Map<String, String> currentData = consoleSecret.getSecondaryResource(primary, context)
                .map(Secret::getData)
                .orElseGet(Collections::emptyMap);

        try {
            buildDexSecretData(primary, context);
            buildConsoleConfig(primary, context, currentData, desiredData);
            buildClientSecrets(primary, context, desiredData);
        } catch (Exception e) {
            if (!(e instanceof ReconciliationException)) {
                LOGGER.warnf(e, "Exception processing console configuration from %s/%s", primary.getMetadata().getNamespace(), primary.getMetadata().getName());
            }
            status.updateCondition(new ConditionBuilder()
                    .withType(Types.ERROR)
                    .withStatus("True")
                    .withLastTransitionTime(Instant.now().toString())
                    .withReason(Reasons.RECONCILIATION_EXCEPTION)
                    .withMessage(e.getMessage())
                    .build());
        }

        context.managedWorkflowAndDependentResourceContext().put("ConsoleSecretData", desiredData);
        return !status.hasActiveCondition(Types.ERROR);
    }

    /**
     * Builds the hostname-independent portion of the Dex config.yaml and stores it
     * in the workflow context under {@code "DexSecretData"} for {@code DexSecret} to
     * finalise once the console hostname is known.
     * <p>
     * Called only when {@code spec.security.openshift} or {@code spec.security.ldap}
     * is present; otherwise the context key is not set.
     */
    private void buildDexSecretData(Console primary, Context<Console> context) {
        if (!ConfigSupport.dexIntegrationEnabled(primary)) {
            return;
        }

        var security = primary.getSpec().getSecurity();
        String host = getAttribute(context, "host", String.class);
        String namespace = primary.getMetadata().getNamespace();
        Map<String, String> dexData = new LinkedHashMap<>();
        DexConfig dexConfig;

        if (security.getOpenshift() != null) {
            validateOpenshiftSecurity(context);

            boolean customCA = putDexCA(context, namespace, "openshift", security.getOpenshift().getTrustStore(), dexData);
            String apiServerUrl = context.getClient().getMasterUrl().toString();
            // Strip trailing slash that getMasterUrl() may include
            if (apiServerUrl.endsWith("/")) {
                apiServerUrl = apiServerUrl.substring(0, apiServerUrl.length() - 1);
            }
            String saClientId = "system:serviceaccount:" + namespace + ":" + dexServiceAccount.instanceName(primary);
            dexConfig = DexConfig.forOpenshift(host, security.getOpenshift(), apiServerUrl, saClientId, customCA);
        } else {
            validateLdapSecurity(context);

            var ldap = security.getLdap();
            boolean customCA = putDexCA(context, namespace, "ldap", ldap.getTrustStore(), dexData);
            boolean hasBindPW = false;

            // The bind credentials are passed to Dex as environment variables sourced from
            // the Dex Secret, not written into config.yaml (see DexConfig.forLdap).
            if (ldap.getBindDN() != null) {
                dexData.put(DexConfig.LDAP_BIND_DN_KEY, encodeString(ldap.getBindDN()));
            }

            if (ldap.getBindSecret() != null) {
                byte[] secret = getValue(context, namespace, ldap.getBindSecret());

                if (secret == null || secret.length == 0) {
                    // Do not continue with a bindDN and no password, which some servers
                    // would treat as an unauthenticated bind.
                    throw new ReconciliationException(
                            "spec.security.ldap.bindSecret was specified, but did not resolve to a value");
                }

                dexData.put(DexConfig.LDAP_BIND_PW_KEY, ConfigSupport.encodeBytes(secret));
                hasBindPW = true;
            }
            boolean dexTls = resourceSupported(context, Route.class);
            dexConfig = DexConfig.forLdap(host, dexTls, ldap, hasBindPW, customCA);
        }

        String configYaml;

        try {
            configYaml = objectMapper.copyWith(YAMLFactory.builder().build()).writeValueAsString(dexConfig);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }

        dexData.put(DexSecret.CONFIG_KEY, encodeString(configYaml));

        context.managedWorkflowAndDependentResourceContext().put("DexSecretData", dexData);
    }

    private void validateOpenshiftSecurity(Context<Console> context) {
        if (!resourceSupported(context, Route.class)) {
            throw new ReconciliationException(
                    "spec.security.openshift is only supported when the cluster is OpenShift");
        }
        if (!ConfigSupport.routeExternalCertificateSupported(context)) {
            throw new ReconciliationException(
                    "spec.security.openshift requires OpenShift version 4.19 or above, or the RouteExternalCertificate feature gate enabled");
        }
    }

    private void validateLdapSecurity(Context<Console> context) {
        if (resourceSupported(context, Route.class) && !ConfigSupport.routeExternalCertificateSupported(context)) {
            throw new ReconciliationException(
                    "spec.security.ldap on OpenShift requires platform version 4.19 or above, or the RouteExternalCertificate feature gate enabled");
        }
    }

    /**
     * Add the PEM encoded CA certificates of the given trust store (if any) to the Dex
     * Secret data so that Dex can verify the upstream identity provider.
     *
     * @return true if a CA bundle was added to {@code dexData}
     */
    private boolean putDexCA(Context<Console> context, String namespace, String name,
            TrustStore trustStore, Map<String, String> dexData) {

        if (trustStore == null) {
            return false;
        }

        byte[] password = getValue(context, namespace, trustStore.getPassword());
        byte[] content = getValue(context, namespace, trustStore.getContent());

        if (content == null || content.length == 0) {
            throw new ReconciliationException("spec.security.%s.trustStore content must resolve to a value".formatted(name));
        }

        if (trustStore.getType() != TrustStore.Type.PEM) {
            content = pemEncode(name, trustStore, password, content);
        }

        dexData.put(DexConfig.CA_KEY, ConfigSupport.encodeBytes(content));
        return true;
    }

    private void buildConsoleConfig(Console primary, Context<Console> context,
            Map<String, String> currentData,
            Map<String, String> desiredData) {

        final var yaml = objectMapper.copyWith(YAMLFactory.builder().build());
        final ConsoleConfig currentConfig;

        if (currentData.containsKey(CONFIG_KEY)) {
            var decoded = decodeString(currentData.get(CONFIG_KEY));

            try {
                currentConfig = yaml.readValue(decoded, ConsoleConfig.class);
            } catch (JsonProcessingException e) {
                throw new UncheckedIOException(e);
            }
        } else {
            currentConfig = new ConsoleConfig();
        }

        final var consoleConfig = buildConfig(primary, context, currentConfig);

        if (valid(primary, context, consoleConfig)) {
            try {
                desiredData.put(CONFIG_KEY, encodeString(yaml.writeValueAsString(consoleConfig)));
            } catch (JsonProcessingException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private boolean valid(Console primary, Context<Console> context, ConsoleConfig consoleConfig) {
        boolean missingHost = false;

        // Check if the hostname is required and present
        if (!resourceSupported(context, Route.class)) {
            String host = primary.getSpec().getHostname();

            if (host == null || host.isBlank()) {
                missingHost = true;
                addErrorCondition(primary, "spec.hostname is required for Ingress");
            }
        }

        // Run bean validation against the configuration model and handle violations
        var violations = validator.validate(consoleConfig);

        for (var violation : violations) {
            StringBuilder message = new StringBuilder();
            if (!violation.getPropertyPath().toString().isBlank()) {
                message.append(violation.getPropertyPath().toString());
                message.append(' ');
            }
            message.append(violation.getMessage());
            addErrorCondition(primary, message.toString());
        }

        // Determine if any illegal Kafka configuration properties are specified
        var illegalProperties = getIllegalKafkaPropertiesMessage(consoleConfig);

        if (!illegalProperties.isEmpty()) {
            addErrorCondition(primary, illegalProperties);
        }

        validateNetworking(primary, context);

        return !missingHost && violations.isEmpty() && illegalProperties.isEmpty();
    }

    private void validateNetworking(Console primary, Context<Console> context) {
        if (!ConfigSupport.networkPolicyEnabled(primary)
                // Same check that gates the console and Dex policies, so the warning and policies cannot drift
                || ConfigSupport.networkPolicyEdgeSourceKnown(primary, context)) {
            return;
        }

        primary.getOrCreateStatus().updateCondition(new ConditionBuilder()
                .withType(Types.WARNING)
                .withStatus("True")
                .withLastTransitionTime(Instant.now().toString())
                .withReason(Reasons.INDETERMINATE_INGRESS_SOURCE)
                .withMessage(NETWORK_POLICY_EDGE_UNKNOWN_MESSAGE)
                .build());

        emitNetworkPolicyWarningEvent(primary, context);
    }

    /**
     * Emit a Kubernetes Event, in addition to the status condition, so the warning is
     * visible in {@code kubectl describe}. A fixed event name is used so the Event is
     * created once rather than on every reconciliation.
     */
    private void emitNetworkPolicyWarningEvent(Console primary, Context<Console> context) {
        String namespace = primary.getMetadata().getNamespace();
        String name = primary.getMetadata().getName() + "." + Reasons.INDETERMINATE_INGRESS_SOURCE.toLowerCase(Locale.ROOT);
        var events = context.getClient().v1().events().inNamespace(namespace);

        try {
            if (events.withName(name).get() != null) {
                return;
            }

            events.resource(new EventBuilder()
                    .withNewMetadata()
                        .withName(name)
                        .withNamespace(namespace)
                    .endMetadata()
                    .withType("Warning")
                    .withReason(Reasons.INDETERMINATE_INGRESS_SOURCE)
                    .withMessage(NETWORK_POLICY_EDGE_UNKNOWN_MESSAGE)
                    .withAction("Reconcile")
                    .withNewInvolvedObject()
                        .withApiVersion(primary.getApiVersion())
                        .withKind(primary.getKind())
                        .withName(primary.getMetadata().getName())
                        .withNamespace(namespace)
                        .withUid(primary.getMetadata().getUid())
                    .endInvolvedObject()
                    .withNewSource()
                        .withComponent(ConsoleResource.MANAGER)
                    .endSource()
                    .withFirstTimestamp(Instant.now().toString())
                    .withLastTimestamp(Instant.now().toString())
                    .withCount(1)
                    .build())
                .create();
        } catch (KubernetesClientException e) {
            // Failing to emit an Event must not fail reconciliation; the condition is still set
            LOGGER.debugf(e, "Failed to create Event %s/%s", namespace, name);
        }
    }

    private String getIllegalKafkaPropertiesMessage(ConsoleConfig consoleConfig) {
        return consoleConfig.getKafka().getClusters().stream()
            .map(k -> {
                var illegalProperties = Stream.of(k.getProperties(),
                        k.getAdminProperties(),
                        k.getConsumerProperties(),
                        k.getProducerProperties())
                    .map(Map::keySet)
                    .flatMap(Collection::stream)
                    .filter(ILLEGAL_KAFKA_PROPERTIES::contains)
                    .toList();

                if (!illegalProperties.isEmpty()) {
                    return "Kafka cluster %s uses illegal configuration properties: %s".formatted(
                            k.clusterKey(),
                            illegalProperties);
                }
                return null;
            })
            .filter(Objects::nonNull)
            .collect(Collectors.joining("; "));
    }

    private static void addErrorCondition(Console primary, String message) {
        primary.getStatus().updateCondition(new ConditionBuilder()
                .withType(Types.ERROR)
                .withStatus("True")
                .withLastTransitionTime(Instant.now().toString())
                .withReason(Reasons.INVALID_CONFIGURATION)
                .withMessage(message)
                .build());
    }

    /**
     * Generate additional entries in the secret for metric source trust stores. Also, this
     * method will add to the context the resources to be added to the console deployment to
     * access the secret entries.
     */
    private void buildClientSecrets(Console primary, Context<Console> context, Map<String, String> data) {
        if (!ConfigSupport.dexIntegrationEnabled(primary)) {
            var tls = primary.getSpec().getTls();

            if (tls != null) {
                String namespace = primary.getMetadata().getNamespace();
                maybePutSecretEntry(data, "console-tls-certificate.txt",
                    getValue(context, namespace, tls.getCertificate()));
                maybePutSecretEntry(data, "console-tls-key.txt",
                    getValue(context, namespace, tls.getKey()));
            }
        }

        Optional.ofNullable(primary.getSpec().getSecurity())
            .map(GlobalSecurity::getOidc)
            .map(Oidc::getTrustStore)
            .ifPresent(trustStore -> buildTrustStore(
                    context,
                    primary.getMetadata().getNamespace(),
                    OIDC_PROVIDER_TRUST_NAME,
                    trustStore,
                    data
            ));

        coalesce(primary.getSpec().getMetricsSources(), Collections::emptyList).forEach(
            source -> buildClientSecrets(
                context,
                primary.getMetadata().getNamespace(),
                "metrics-source-" + source.getName(),
                source.getAuthentication(),
                source.getTrustStore(),
                data
            ));

        coalesce(primary.getSpec().getSchemaRegistries(), Collections::emptyList).forEach(
            source -> buildClientSecrets(
                context,
                primary.getMetadata().getNamespace(),
                "schema-registry-" + source.getName(),
                source.getAuthentication(),
                source.getTrustStore(),
                data
            ));

        coalesce(primary.getSpec().getKafkaConnectClusters(), Collections::emptyList).forEach(
            connect -> buildClientSecrets(
                context,
                primary.getMetadata().getNamespace(),
                "kafka-connect-" + connect.getName(),
                connect.getAuthentication(),
                connect.getTrustStore(),
                data
            ));
    }

    private void buildClientSecrets(Context<Console> context, String namespace, String name, Authentication authentication, TrustStore trustStore, Map<String, String> data) {
        if (authentication != null) {
            buildAuthSecrets(
                context,
                namespace,
                name,
                authentication,
                data
            );
        }
        if (trustStore != null) {
            buildTrustStore(
                context,
                namespace,
                name,
                trustStore,
                data
            );
        }
    }

    private void buildAuthSecrets(Context<Console> context, String namespace, String name, Authentication authentication, Map<String, String> data) {
        if (authentication.hasBasic()) {
            var basic = authentication.getBasic();
            byte[] password = getValue(context, namespace, basic.getPassword());
            maybePutSecretEntry(data, name + "-basic-password.txt", password);
        } else if (authentication.hasBearer()) {
            var bearer = authentication.getBearer();
            byte[] token = getValue(context, namespace, bearer.getToken());
            maybePutSecretEntry(data, name + "-bearer-token.txt", token);
        } else if (authentication.hasOIDC()) {
            var oidc = authentication.getOidc();
            byte[] clientSecret = getValue(context, namespace, oidc.getClientSecret());
            maybePutSecretEntry(data, name + "-oidc-clientsecret.txt", clientSecret);

            var trustStore = oidc.getTrustStore();

            if (trustStore != null) {
                buildTrustStore(context, namespace, name + "-oidc", trustStore, data);
            }
        }
    }

    private void buildTrustStore(Context<Console> context, String namespace, String name, TrustStore trustStore, Map<String, String> data) {
        byte[] password = getValue(context, namespace, trustStore.getPassword());
        byte[] content = getValue(context, namespace, trustStore.getContent());
        TrustStore.Type type = trustStore.getType();

        if (OIDC_PROVIDER_TRUST_NAME.equals(name) && type != TrustStore.Type.PEM) {
            // OIDC CAs must be PEM encoded for use by the UI container
            content = pemEncode(name, trustStore, password, content);
            type = TrustStore.Type.PEM;
            password = null;
        }

        String key = "truststore-%s-content.%s".formatted(name, type);
        data.put(key, ConfigSupport.encodeBytes(content));
        maybePutSecretEntry(data, "truststore-%s-password.txt".formatted(name), password);
    }

    private byte[] pemEncode(String name, TrustStore trustStore, byte[] password, byte[] content) {
        KeyStore keystore;

        try (InputStream in = new ByteArrayInputStream(content)) {
            keystore = KeyStore.getInstance(trustStore.getType().toString());
            char[] secret = password != null
                    ? new String(password, StandardCharsets.UTF_8).toCharArray() : null;

            keystore.load(in, secret);
        } catch (Exception e) {
            throw new ReconciliationException("Truststore %s could not be loaded. %s"
                    .formatted(name, e.getMessage()));
        }

        String alias = trustStore.getAlias();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        try {
            if (alias != null) {
                var certificate = keystore.getCertificate(alias);
                encodeCertificate(buffer, certificate);
            } else {
                for (var aliases = keystore.aliases().asIterator(); aliases.hasNext(); ) {
                    alias = aliases.next();

                    if (keystore.isCertificateEntry(alias)) {
                        var certificate = keystore.getCertificate(alias);
                        encodeCertificate(buffer, certificate);
                    }
                }
            }
        } catch (KeyStoreException | IOException | CertificateEncodingException e) {
            throw new ReconciliationException("Truststore %s could not be loaded. %s"
                    .formatted(name, e.getMessage()));
        }

        return buffer.toByteArray();
    }

    private void encodeCertificate(OutputStream buffer, Certificate certificate) throws IOException, CertificateEncodingException {
        buffer.write("-----BEGIN CERTIFICATE-----\n".getBytes(StandardCharsets.UTF_8));
        buffer.write(Base64.getMimeEncoder(80, new byte[] {'\n'}).encode(certificate.getEncoded()));
        buffer.write("\n-----END CERTIFICATE-----\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String generateRandomBase64EncodedSecret(int length) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        RANDOM.ints().limit(length).forEach(value -> {
            try (OutputStream out = Base64.getEncoder().wrap(buffer)) {
                out.write(value);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });

        return new String(buffer.toByteArray()).substring(0, length);
    }

    private void maybePutSecretEntry(Map<String, String> data, String key, byte[] value) {
        if (value != null) {
            data.put(key, ConfigSupport.encodeBytes(value));
        }
    }

    private ConsoleConfig buildConfig(Console primary, Context<Console> context, ConsoleConfig currentConfig) {
        ConsoleConfig config = new ConsoleConfig();

        if (ConfigSupport.userProvidedPassthroughTLS(primary)) {
            var tls = primary.getSpec().getTls();

            // On plain Kubernetes or when Dex is not enabled the route uses passthrough
            // termination: the user provided a cert/key and the pod serves TLS directly.
            // Values are stored in the console secret and referenced by path under /deployments/config.
            config.setTls(new TlsConfigBuilder()
                .withCertificate(mapValue(tls.getCertificate(), "console-tls-certificate"))
                .withKey(mapValue(tls.getKey(), "console-tls-key"))
                .build());
        } else if (ConfigSupport.servingCertificateReencryptTLS(primary, context)) {
            // On OpenShift the route uses reencrypt termination: the service CA controller
            // issues a serving cert for the pod, mounted at /etc/tls by ConsoleDeployment.
            // Any user-provided cert/key applies only to the edge (browser-facing) TLS on
            // the route itself, not to the pod's serving cert.
            config.setTls(new TlsConfigBuilder()
                .withCertificate(new ValueBuilder().withValueFrom("/etc/tls/tls.crt").build())
                .withKey(new ValueBuilder().withValueFrom("/etc/tls/tls.key").build())
                .build());
        }

        addSecurity(primary, config, currentConfig, context);
        addMetricsSources(primary, config, context);
        addSchemaRegistries(primary, config);
        addKafkaConnectClusters(primary, config);

        for (var kafkaRef : primary.getSpec().getKafkaClusters()) {
            if (kafkaUserAccessDenied(context, kafkaRef)) {
                LOGGER.warnf(
                        "Kafka cluster %s/%s excluded from deployment of Console %s/%s because access to its KafkaUser Secret was denied",
                        kafkaRef.getNamespace(),
                        kafkaRef.getName(),
                        primary.getMetadata().getNamespace(),
                        primary.getMetadata().getName()
                );
            } else {
                var kafkaConfig = addConfig(primary, context, config, kafkaRef);
                addSecurity(kafkaRef.getSecurity(), kafkaConfig.getSecurity());
            }
        }

        var kafkaClusters = config.getKafka().getClusters();

        if (!kafkaClusters.isEmpty()) {
            // Enable the Kubernetes client when any added Kafka or Connect cluster is in a namespace, regardless of list order
            config.getKubernetes().setEnabled(
                    kafkaClusters.stream().anyMatch(KafkaClusterConfig::hasNamespace)
                    || config.getKafkaConnectClusters().stream().anyMatch(KafkaConnectConfig::hasNamespace));
        }

        return config;
    }

    private void addSecurity(Console primary, ConsoleConfig config,
            ConsoleConfig currentConfig, Context<Console> context) {

        var security = primary.getSpec().getSecurity();

        if (security == null) {
            return;
        }

        var securityConfig = config.getSecurity();
        var oidc = security.getOidc();

        if (oidc != null) {
            String clientSecret = Optional
                    .ofNullable(getValue(context, primary.getMetadata().getNamespace(), oidc.getClientSecret()))
                    .map(String::new)
                    .orElse(null);

            securityConfig.setOidc(new OidcConfigBuilder()
                    .withAuthServerUrl(oidc.getAuthServerUrl())
                    .withIssuer(oidc.getIssuer())
                    .withClientId(oidc.getClientId())
                    .withClientSecret(clientSecret)
                    .withScopes(oidc.getScopes())
                    .withTrustStore(buildTrustStoreConfig(oidc.getTrustStore(), OIDC_PROVIDER_TRUST_NAME))
                    .withPkceRequired(oidc.isPkceRequired())
                    // The current PKCE state secret is unchanged if it exists and
                    // PKCE is required. Otherwise, the secret is removed.
                    .withStateSecret(currentOrNewStateSecret(oidc, currentConfig))
                    // The session cookie encryption secret is always retained, if it exists,
                    // so that user sessions survive restarts and are valid across replicas.
                    .withSessionSecret(currentOrNewSessionSecret(currentConfig))
                    // Indicates to Quarkus OIDC to perform redirects using HTTPS. The created
                    // ingress or route uses Edge TLS termination, making the OIDC framework unaware
                    // of TLS being used by the client's browser.
                    .withForceRedirectHttpsScheme(Boolean.TRUE)
                    .build());
        } else if (ConfigSupport.dexIntegrationEnabled(primary)) {
            // Auto-wire the Console OIDC config to point at the Dex broker.
            // No clientSecret — the Dex client is public and PKCE secures the flow.
            // On OpenShift, Dex serves HTTPS with a service CA certificate, trusted
            // via the CA bundle mounted from ConsoleTrustBundle.
            boolean dexTls = resourceSupported(context, Route.class);
            var dexTrustStore = dexTls
                    ? new TrustStoreConfigBuilder()
                        .withType(TrustStoreConfig.Type.PEM)
                        .withNewContent()
                            .withValueFrom("%s/%s".formatted(
                                    ConsoleTrustBundle.MOUNT_PATH,
                                    ConsoleTrustBundle.CA_BUNDLE_KEY))
                        .endContent()
                        .build()
                    : null;

            securityConfig.setOidc(new OidcConfigBuilder()
                    .withAuthServerUrl("%s://%s.%s.svc.cluster.local:5556/dex".formatted(
                            dexTls ? "https" : "http",
                            dexService.instanceName(primary),
                            primary.getMetadata().getNamespace()))
                    .withTrustStore(dexTrustStore)
                    .withClientId("streamshub-console")
                    // Dex only issues refresh tokens when offline_access is requested. The
                    // Console API refreshes expired sessions, so without it users must log in
                    // again whenever the ID token expires. Both the OpenShift and LDAP
                    // connectors implement refresh.
                    .withScopes("openid email profile groups offline_access")
                    .withPkceRequired(Boolean.TRUE)
                    .withStateSecret(currentOrNewStateSecret(currentConfig))
                    .withSessionSecret(currentOrNewSessionSecret(currentConfig))
                    .withForceRedirectHttpsScheme(Boolean.TRUE)
                    .withOverrideDiscoveredEndpoints(Boolean.TRUE)
                    .build());
        }

        addSecurity(security, securityConfig);
    }

    private TrustStoreConfig buildTrustStoreConfig(TrustStore trustStore, String name) {
        TrustStoreConfig trustStoreConfig = null;

        if (trustStore != null) {
            TrustStore.Type type;
            String alias;
            io.streamshub.console.config.Value password;

            if (OIDC_PROVIDER_TRUST_NAME.equals(name)) {
                // OIDC CAs are always converted to PEM to allow use by the UI container
                type = TrustStore.Type.PEM;
                alias = null;
                password = null;
            } else {
                type = trustStore.getType();
                alias = trustStore.getAlias();
                password = Optional
                    .ofNullable(trustStore.getPassword())
                    .map(p -> new ValueBuilder()
                            .withValueFrom("/deployments/config/truststore-%s-password.txt".formatted(name))
                            .build())
                    .orElse(null);
            }

            trustStoreConfig = new TrustStoreConfigBuilder()
                    .withType(TrustStoreConfig.Type.valueOf(type.name()))
                    .withNewContent()
                        .withValueFrom("/deployments/config/truststore-%s-content.%s"
                                .formatted(name, type.toString()))
                    .endContent()
                    .withPassword(password)
                    .withAlias(alias)
                    .build();
        }

        return trustStoreConfig;
    }

    private String currentOrNewStateSecret(Oidc oidc, ConsoleConfig currentConfig) {
        if (!Boolean.FALSE.equals(oidc.isPkceRequired())) { // true by default
            return currentOrNewStateSecret(currentConfig);
        }
        return null;
    }
    
    private String currentOrNewStateSecret(ConsoleConfig currentConfig) {
        return currentOrNewSecret(currentConfig, OidcConfig::getStateSecret);
    }

    private String currentOrNewSessionSecret(ConsoleConfig currentConfig) {
        return currentOrNewSecret(currentConfig, OidcConfig::getSessionSecret);
    }

    private String currentOrNewSecret(ConsoleConfig currentConfig, Function<OidcConfig, String> getter) {
        return Optional.ofNullable(currentConfig.getSecurity())
                .map(GlobalSecurityConfig::getOidc)
                .map(getter)
                .orElseGet(() -> generateRandomBase64EncodedSecret(32));
    }

    private void addSecurity(Security source, SecurityConfig target) {
        if (source == null) {
            return;
        }

        var subjects = coalesce(source.getSubjects(), Collections::emptyList);

        for (var subject : subjects) {
            target.getSubjects().add(new SubjectConfigBuilder()
                    .withClaim(subject.getClaim())
                    .withInclude(subject.getInclude())
                    .withRoleNames(subject.getRoleNames())
                    .build());
        }

        var roles = coalesce(source.getRoles(), Collections::emptyList);

        for (var role : roles) {
            var rules = coalesce(role.getRules(), Collections::emptyList)
                    .stream()
                    .map(rule -> new RuleConfigBuilder()
                        .withResources(rule.getResources())
                        .withResourceNames(rule.getResourceNames())
                        .withPrivileges(rule.getPrivileges()
                                .stream()
                                .map(Enum::name)
                                .map(Privilege::valueOf)
                                .toList())
                        .build())
                    .toList();

            target.getRoles().add(new RoleConfigBuilder()
                    .withName(role.getName())
                    .withRules(rules)
                    .build());
        }

        var audits = coalesce(source.getAudit(), Collections::emptyList);

        for (var audit : audits) {
            target.getAudit().add(new AuditConfigBuilder()
                    .withDecision(Decision.valueOf(audit.getDecision().name()))
                    .withResources(audit.getResources())
                    .withResourceNames(audit.getResourceNames())
                    .withPrivileges(audit.getPrivileges()
                            .stream()
                            .map(Enum::name)
                            .map(Privilege::valueOf)
                            .toList())
                    .build());
        }
    }

    private void addMetricsSources(Console primary, ConsoleConfig config, Context<Console> context) {
        var metricsSources = coalesce(primary.getSpec().getMetricsSources(), Collections::emptyList);

        if (metricsSources.isEmpty()) {
            var prometheusConfig = new PrometheusConfig();
            prometheusConfig.setName(EMBEDDED_METRICS_NAME);
            prometheusConfig.setUrl(prometheusService.getUrl(primary, context));
            config.getMetricsSources().add(prometheusConfig);
            return;
        }

        for (MetricsSource metricsSource : metricsSources) {
            String name = metricsSource.getName();
            String qualifiedName = "metrics-source-" + name;
            var prometheusConfig = new PrometheusConfig();
            prometheusConfig.setName(name);

            if (metricsSource.getType() == Type.OPENSHIFT_MONITORING) {
                prometheusConfig.setType(PrometheusConfig.Type.OPENSHIFT_MONITORING);
                prometheusConfig.setUrl(getOpenShiftMonitoringUrl(context));
            } else {
                // embedded Prometheus used like standalone by console
                prometheusConfig.setType(PrometheusConfig.Type.STANDALONE);

                if (metricsSource.getType() == Type.EMBEDDED) {
                    prometheusConfig.setUrl(prometheusService.getUrl(primary, context));
                } else {
                    prometheusConfig.setUrl(metricsSource.getUrl());
                }
            }

            var metricsAuthn = metricsSource.getAuthentication();

            if (metricsAuthn != null) {
                addAuthentication(metricsAuthn, prometheusConfig, qualifiedName);
            }

            prometheusConfig.setTrustStore(buildTrustStoreConfig(
                    metricsSource.getTrustStore(),
                    qualifiedName
            ));

            config.getMetricsSources().add(prometheusConfig);
        }
    }

    private String getOpenShiftMonitoringUrl(Context<Console> context) {
        Route thanosQuerier = getResource(context, Route.class, "openshift-monitoring", "thanos-querier");

        String host = thanosQuerier.getStatus()
                .getIngress()
                .stream()
                .map(RouteIngress::getHost)
                .findFirst()
                .orElseThrow(() -> new ReconciliationException(
                        "Ingress host not found on openshift-monitoring/thanos-querier route"));

        return "https://" + host;
    }

    private void addAuthentication(MetricsSourceAuthentication metricsAuthn, PrometheusConfig prometheusConfig, String name) {
        if (!addAuthentication((Authentication) metricsAuthn, prometheusConfig, name)) {
            if (metricsAuthn.getToken() != null) {
                prometheusConfig.setAuthentication(new AuthenticationConfigBuilder()
                    .withNewBearer()
                        .withToken(mapValue(new io.streamshub.console.api.v1alpha1.spec.ValueBuilder()
                            .withValue(metricsAuthn.getToken())
                            .build(), name))
                    .endBearer()
                    .build());
            } else {
                prometheusConfig.setAuthentication(new AuthenticationConfigBuilder()
                    .withNewBasic()
                        .withUsername(metricsAuthn.getUsername())
                        .withPassword(mapValue(new io.streamshub.console.api.v1alpha1.spec.ValueBuilder()
                            .withValue(metricsAuthn.getPassword())
                            .build(), name))
                    .endBasic()
                    .build());
            }
        }
    }

    private void addSchemaRegistries(Console primary, ConsoleConfig config) {
        for (SchemaRegistry registry : coalesce(primary.getSpec().getSchemaRegistries(), Collections::emptyList)) {
            String name = registry.getName();
            String qualifiedName = "schema-registry-" + name;
            var registryConfig = new SchemaRegistryConfig();
            registryConfig.setName(name);
            registryConfig.setUrl(registry.getUrl());
            registryConfig.setTrustStore(buildTrustStoreConfig(
                    registry.getTrustStore(),
                    qualifiedName
            ));

            var authentication = registry.getAuthentication();

            if (authentication != null) {
                addAuthentication(authentication, registryConfig, qualifiedName);
            }

            config.getSchemaRegistries().add(registryConfig);
        }
    }

    private boolean addAuthentication(Authentication authn, Authenticated authenticated, String name) {
        if (authn.hasBasic()) {
            authenticated.setAuthentication(new AuthenticationConfigBuilder()
                .withNewBasic()
                    .withUsername(authn.getBasic().getUsername())
                    .withPassword(mapValue(authn.getBasic().getPassword(), name + "-basic-password"))
                .endBasic()
                .build());
            return true;
        } else if (authn.hasBearer()) {
            authenticated.setAuthentication(new AuthenticationConfigBuilder()
                .withNewBearer()
                    .withToken(mapValue(authn.getBearer().getToken(), name + "-bearer-token"))
                .endBearer()
                .build());
            return true;
        } else if (authn.hasOIDC()) {
            var oidc = authn.getOidc();
            authenticated.setAuthentication(new AuthenticationConfigBuilder()
                .withNewOidc()
                    .withAuthServerUrl(oidc.getAuthServerUrl())
                    .withTokenPath(oidc.getTokenPath())
                    .withClientId(oidc.getClientId())
                    .withClientSecret(mapValue(oidc.getClientSecret(), name + "-oidc-clientsecret"))
                    .withMethod(mapEnumByName(oidc.getMethod(), OIDC.Method::valueOf, null))
                    .withScopes(oidc.getScopes())
                    .withAbsoluteExpiresIn(oidc.isAbsoluteExpiresIn())
                    .withGrantType(mapEnumByName(oidc.getGrantType(), OIDC.GrantType::valueOf, OIDC.GrantType.CLIENT))
                    .withGrantOptions(oidc.getGrantOptions())
                    .withTrustStore(buildTrustStoreConfig(oidc.getTrustStore(), name + "-oidc"))
                .endOidc()
                .build());
            return true;
        }

        return false;
    }

    private io.streamshub.console.config.Value mapValue(Value value, String name) {
        if (value != null) {
            return new ValueBuilder()
                .withValueFrom("/deployments/config/%s.txt".formatted(name))
                .build();
        }
        return null;
    }

    private <E extends Enum<E>> E mapEnumByName(Enum<?> source, Function<String, E> mapper, E defaultValue) {
        if (source != null) {
            return mapper.apply(source.name());
        }
        return defaultValue;
    }

    private boolean kafkaUserAccessDenied(Context<Console> context, KafkaCluster kafkaRef) {
        return Optional.ofNullable(kafkaRef.getCredentials())
            .map(Credentials::getKafkaUser)
            .map(user ->
                getKafkaUser(
                        context,
                        Optional.ofNullable(user.getNamespace()).orElseGet(kafkaRef::getNamespace),
                        user.getName()
                ).isEmpty() // user is not in the context, access was denied
            ).orElse(false);
    }

    private KafkaClusterConfig addConfig(Console primary, Context<Console> context, ConsoleConfig config, KafkaCluster kafkaRef) {
        String namespace = kafkaRef.getNamespace();
        String name = kafkaRef.getName();
        String listenerName = kafkaRef.getListener();

        KafkaClusterConfig kcConfig = new KafkaClusterConfig();
        kcConfig.setId(kafkaRef.getId());
        kcConfig.setNamespace(namespace);
        kcConfig.setName(name);
        kcConfig.setListener(listenerName);
        kcConfig.setKind(mapEnumByName(kafkaRef.getKind(), ClusterKind::valueOf, null));
        kcConfig.setSchemaRegistry(kafkaRef.getSchemaRegistry());

        if (kafkaRef.getMetricsSource() == null) {
            if (config.getMetricsSources().stream().anyMatch(src -> src.getName().equals(EMBEDDED_METRICS_NAME))) {
                kcConfig.setMetricsSource(EMBEDDED_METRICS_NAME);
            }
        } else {
            kcConfig.setMetricsSource(kafkaRef.getMetricsSource());
        }

        config.getKafka().getClusters().add(kcConfig);

        setConfigVars(primary, context, kcConfig.getProperties(), kafkaRef.getProperties());
        setConfigVars(primary, context, kcConfig.getAdminProperties(), kafkaRef.getAdminProperties());
        setConfigVars(primary, context, kcConfig.getConsumerProperties(), kafkaRef.getConsumerProperties());
        setConfigVars(primary, context, kcConfig.getProducerProperties(), kafkaRef.getProducerProperties());

        if (namespace != null && listenerName != null) {
            // Changes in the Kafka resource picked up during periodic reconciliation
            Kafka kafka = getResource(context, Kafka.class, namespace, name);
            setListenerConfig(kcConfig.getProperties(), kafka, listenerName);
        }

        Optional.ofNullable(kafkaRef.getCredentials())
            .map(Credentials::getKafkaUser)
            .flatMap(user -> getKafkaUser(
                    context,
                    Optional.ofNullable(user.getNamespace()).orElse(namespace),
                    user.getName()
            ))
            .ifPresent(kafkaUser -> setKafkaUserConfig(
                    context,
                    kafkaUser,
                    kcConfig.getProperties()
            ));

        return kcConfig;
    }

    void setListenerConfig(Map<String, String> properties, Kafka kafka, String listenerName) {
        GenericKafkaListener listenerSpec = kafka.getSpec()
                .getKafka()
                .getListeners()
                .stream()
                .filter(l -> l.getName().equals(listenerName))
                .findFirst()
                .orElseThrow(() -> new ReconciliationException("Listener '%s' not found on Kafka %s/%s"
                        .formatted(listenerName, kafka.getMetadata().getNamespace(), kafka.getMetadata().getName())));

        String authenticationType = Optional.ofNullable(listenerSpec.getAuth())
                .map(KafkaListenerAuthentication::getType)
                .orElse("");

        switch (authenticationType) {
            case KafkaListenerAuthenticationScramSha512.SCRAM_SHA_512:
                properties.putIfAbsent(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, saslType(listenerSpec));
                properties.putIfAbsent(SaslConfigs.SASL_MECHANISM, "SCRAM-SHA-512");
                break;
            case KafkaListenerAuthenticationTls.TYPE_TLS:
                properties.putIfAbsent(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SSL");
                break;
            case KafkaListenerAuthenticationCustom.TYPE_CUSTOM:
                KafkaListenerAuthenticationCustom custom = (KafkaListenerAuthenticationCustom) listenerSpec.getAuth();
                String saslMechanism = KafkaConfigs.saslMechanism(custom.getListenerConfig());

                if (KafkaConfigs.MECHANISM_OAUTHBEARER.equals(saslMechanism)) {
                    properties.putIfAbsent(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, saslType(listenerSpec));
                    properties.putIfAbsent(SaslConfigs.SASL_MECHANISM, "OAUTHBEARER");
                }

                break;
            default:
                // Nothing yet
                break;
        }

        Optional<ListenerStatus> listenerStatus = Optional.ofNullable(kafka.getStatus())
                .map(KafkaStatus::getListeners)
                .orElseGet(Collections::emptyList)
                .stream()
                .filter(l -> l.getName().equals(listenerName))
                .findFirst();

        properties.computeIfAbsent(
                CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG,
                key -> listenerStatus.map(ListenerStatus::getBootstrapServers)
                    .orElseThrow(() -> new ReconciliationException("""
                            Bootstrap servers could not be found for listener '%s' on Kafka %s/%s \
                            and no configuration was given in the Console resource"""
                            .formatted(listenerName, kafka.getMetadata().getNamespace(), kafka.getMetadata().getName()))));

        listenerStatus.map(ListenerStatus::getCertificates)
                .filter(Objects::nonNull)
                .filter(Predicate.not(Collection::isEmpty))
                .map(certificates -> String.join("\n", certificates).trim())
                .ifPresent(certificates -> maybeAddTrustedCertificates(properties, certificates));
    }

    private String saslType(GenericKafkaListener listenerSpec) {
        if (listenerSpec.isTls()) {
            return "SASL_SSL";
        }
        return "SASL_PLAINTEXT";
    }

    void maybeAddTrustedCertificates(Map<String, String> properties, String certificates) {
        if (hasNone(properties, SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG, SslConfigs.SSL_TRUSTSTORE_CERTIFICATES_CONFIG)) {
            properties.put(SslConfigs.SSL_TRUSTSTORE_CERTIFICATES_CONFIG, certificates);
            properties.put(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG, "PEM");
        }
    }

    Optional<KafkaUser> getKafkaUser(Context<Console> context, String namespace, String name) {
        @SuppressWarnings("unchecked")
        Map<String, Map<String, KafkaUser>> accessibleUsers = getAttribute(
                context,
                ConsoleServiceAccountAccessReview.ALLOWED_USERS,
                Map.class
        );

        var user = accessibleUsers.getOrDefault(namespace, Collections.emptyMap()).get(name);

        return Optional.ofNullable(user);
    }

    void setKafkaUserConfig(Context<Console> context, KafkaUser user, Map<String, String> properties) {
        var authenticationType = Optional.ofNullable(user.getSpec())
                .map(KafkaUserSpec::getAuthentication)
                .map(KafkaUserAuthentication::getType)
                .orElse("");

        // Changes in the KafkaUser resource and referenced Secret picked up during periodic reconciliation

        switch (authenticationType) {
            case KafkaUserScramSha512ClientAuthentication.TYPE_SCRAM_SHA_512: {
                String secretNs = user.getMetadata().getNamespace();
                String secretName = getSecretName(user);
                var secretData = getResource(context, Secret.class, secretNs, secretName).getData();
                String jaasConfig = getDataEntry(secretData, SaslConfigs.SASL_JAAS_CONFIG, secretNs, secretName);
                properties.putIfAbsent(SaslConfigs.SASL_JAAS_CONFIG, jaasConfig);
                break;
            }

            case KafkaUserTlsClientAuthentication.TYPE_TLS: {
                if (hasNone(properties, SslConfigs.SSL_KEYSTORE_CERTIFICATE_CHAIN_CONFIG,
                        SslConfigs.SSL_KEYSTORE_TYPE_CONFIG,
                        SslConfigs.SSL_KEYSTORE_KEY_CONFIG)) {
                    String secretNs = user.getMetadata().getNamespace();
                    String secretName = getSecretName(user);
                    var secretData = getResource(context, Secret.class, secretNs, secretName).getData();
                    String truststore = getDataEntry(secretData, "ca.crt", secretNs, secretName);
                    String userKey = getDataEntry(secretData, "user.key", secretNs, secretName);
                    String userCertificates = getDataEntry(secretData, "user.crt", secretNs, secretName);

                    maybeAddTrustedCertificates(properties, truststore);

                    properties.put(SslConfigs.SSL_KEYSTORE_KEY_CONFIG, userKey);
                    properties.put(SslConfigs.SSL_KEYSTORE_TYPE_CONFIG, "PEM");
                    properties.put(SslConfigs.SSL_KEYSTORE_CERTIFICATE_CHAIN_CONFIG, userCertificates);
                }

                properties.putIfAbsent(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SSL");
                break;
            }

            default:
                throw new ReconciliationException("Unsupported authentication type for KafkaUser %s/%s: '%s'"
                        .formatted(user.getMetadata().getNamespace(), user.getMetadata().getName(), authenticationType));
        }
    }

    static String getSecretName(KafkaUser user) {
        return Optional.ofNullable(user.getStatus())
            .map(KafkaUserStatus::getSecret)
            .orElseThrow(() -> new ReconciliationException("KafkaUser %s/%s missing .status.secret"
                    .formatted(user.getMetadata().getNamespace(), user.getMetadata().getName())));
    }

    private String getDataEntry(Map<String, String> secretData, String key, String secretNs, String secretName) {
        String value = secretData.get(key);

        if (value == null) {
            throw new ReconciliationException("Secret %s/%s missing key '%s'"
                    .formatted(secretNs, secretName, key));
        }

        return decodeString(value);
    }

    private static boolean hasNone(Map<String, String> properties, String... keys) {
        return Arrays.stream(keys).noneMatch(properties::containsKey);
    }

    private void addKafkaConnectClusters(Console primary, ConsoleConfig config) {
        for (KafkaConnect connect : coalesce(primary.getSpec().getKafkaConnectClusters(), Collections::emptyList)) {
            String name = connect.getName();
            String qualifiedName = "kafka-connect-" + name;
            var connectConfig = new KafkaConnectConfig();
            connectConfig.setName(name);
            connectConfig.setNamespace(connect.getNamespace());
            connectConfig.setUrl(connect.getUrl());
            connectConfig.setMirrorMaker(Optional.ofNullable(connect.getMirrorMaker()).orElse(Boolean.FALSE));
            connectConfig.setKafkaClusters(coalesce(connect.getKafkaClusters(), Collections::emptyList));
            connectConfig.setTrustStore(buildTrustStoreConfig(connect.getTrustStore(), qualifiedName));

            var authentication = connect.getAuthentication();
            if (authentication != null) {
                addAuthentication(authentication, connectConfig, qualifiedName);
            }

            config.getKafkaConnectClusters().add(connectConfig);
        }
    }
}
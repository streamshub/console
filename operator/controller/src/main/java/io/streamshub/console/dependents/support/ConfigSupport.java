package io.streamshub.console.dependents.support;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.microprofile.config.ConfigProvider;

import io.streamshub.console.ReconciliationException;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.spec.ConfigVars;
import io.streamshub.console.api.v1alpha1.spec.Value;
import io.streamshub.console.api.v1alpha1.spec.ValueReference;
import io.streamshub.console.api.v1alpha1.spec.networking.NetworkPolicyIngressSpec;
import io.streamshub.console.api.v1alpha1.spec.networking.NetworkPolicySpec;
import io.streamshub.console.api.v1alpha1.spec.networking.Networking;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapEnvSource;
import io.fabric8.kubernetes.api.model.ConfigMapKeySelector;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.SecretEnvSource;
import io.fabric8.kubernetes.api.model.SecretKeySelector;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.openshift.api.model.Route;
import io.fabric8.openshift.api.model.config.v1.ClusterVersion;
import io.fabric8.openshift.api.model.config.v1.ClusterVersionStatus;
import io.fabric8.openshift.api.model.config.v1.FeatureGate;
import io.fabric8.openshift.api.model.config.v1.FeatureGateAttributes;
import io.fabric8.openshift.api.model.config.v1.FeatureGateDetails;
import io.fabric8.openshift.api.model.config.v1.FeatureGateStatus;
import io.fabric8.openshift.api.model.config.v1.Release;
import io.javaoperatorsdk.operator.api.reconciler.Context;

public class ConfigSupport {

    private ConfigSupport() {
    }

    public static String encodeString(String value) {
        return encodeBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String encodeBytes(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }

    public static String decodeString(String encodedValue) {
        return new String(decodeBytes(encodedValue), StandardCharsets.UTF_8);
    }

    public static byte[] decodeBytes(String encodedValue) {
        return Base64.getDecoder().decode(encodedValue);
    }

    public static void setConfigVars(Console primary, Context<Console> context, Map<String, String> target, ConfigVars source) {
        String namespace = primary.getMetadata().getNamespace();

        source.getValuesFrom().forEach(fromSource -> {
            String prefix = fromSource.getPrefix();
            var configMapRef = fromSource.getConfigMapRef();
            var secretRef = fromSource.getSecretRef();

            if (configMapRef != null) {
                copyData(target, getData(context, namespace, configMapRef), prefix, false);
            }

            if (secretRef != null) {
                copyData(target, getData(context, namespace, secretRef), prefix, true);
            }
        });

        source.getValues().forEach(configVar -> target.put(configVar.getName(), configVar.getValue()));
    }

    private static void copyData(Map<String, String> target, Map<String, String> source, String prefix, boolean decode) {
        source.forEach((key, value) -> {
            if (prefix != null) {
                key = prefix + key;
            }
            target.put(key, decode ? decodeString(value) : value);
        });
    }

    /**
     * Fetch the value from the given valueSpec. The return value
     * will be the decoded raw bytes from the data source.
     */
    public static byte[] getValue(Context<Console> context, String namespace, Value valueSpec) {
        if (valueSpec == null) {
            return null; // NOSONAR : empty array is not wanted when the valueSpec is null
        }

        return Optional.ofNullable(valueSpec.getValue())
                .map(ConfigSupport::toBytes)
            .or(() -> Optional.ofNullable(valueSpec.getValueFrom())
                    .map(ValueReference::getConfigMapKeyRef)
                    .flatMap(ref -> getValue(context, namespace, ref)))
            .or(() -> Optional.ofNullable(valueSpec.getValueFrom())
                    .map(ValueReference::getSecretKeyRef)
                    .flatMap(ref -> getValue(context, namespace, ref)))
            .orElse(null);
    }

    private static byte[] toBytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static Optional<byte[]> getValue(Context<Console> context,
            String namespace,
            ConfigMapKeySelector ref) {

        ConfigMap source = getResource(context, ConfigMap.class, namespace, ref.getName(), Boolean.TRUE.equals(ref.getOptional()));

        if (source != null) {
            return Optional.ofNullable(source.getData())
                    .map(data -> data.get(ref.getKey()))
                    .map(ConfigSupport::toBytes)
                .or(() -> Optional.ofNullable(source.getBinaryData())
                    .map(data -> data.get(ref.getKey()))
                    .map(ConfigSupport::decodeBytes));
        }

        return Optional.empty();
    }

    private static Map<String, String> getData(Context<Console> context,
            String namespace,
            ConfigMapEnvSource ref) {

        ConfigMap source = getResource(context, ConfigMap.class, namespace, ref.getName(), Boolean.TRUE.equals(ref.getOptional()));

        return Optional.ofNullable(source)
                .map(ConfigMap::getData)
                .orElseGet(Collections::emptyMap);
    }

    private static Optional<byte[]> getValue(Context<Console> context,
            String namespace,
            SecretKeySelector ref) {

        Secret source = getResource(context, Secret.class, namespace, ref.getName(), Boolean.TRUE.equals(ref.getOptional()));

        if (source != null) {
            return Optional.ofNullable(source.getData())
                    .map(data -> data.get(ref.getKey()))
                    .map(ConfigSupport::decodeBytes);
        }

        return Optional.empty();
    }

    private static Map<String, String> getData(Context<Console> context,
            String namespace,
            SecretEnvSource ref) {

        Secret source = getResource(context, Secret.class, namespace, ref.getName(), Boolean.TRUE.equals(ref.getOptional()));

        return Optional.ofNullable(source)
                .map(Secret::getData)
                .orElseGet(Collections::emptyMap);
    }

    public static <T extends HasMetadata> boolean resourceSupported(Context<Console> context, Class<T> resourceType) {
        return context.getClient().supports(resourceType);
    }

    public static <T extends HasMetadata> T getResource(
            Context<Console> context, Class<T> resourceType, String namespace, String name) {
        return getResource(context, resourceType, namespace, name, false);
    }

    public static <T extends HasMetadata> T getResource(
            Context<Console> context, Class<T> resourceType, String namespace, String name, boolean optional) {

        T resource;

        try {
            var operation = context.getClient().resources(resourceType);
            resource = (namespace != null ? operation.inNamespace(namespace) : operation)
                .withName(name)
                .get();
        } catch (KubernetesClientException e) {
            throw new ReconciliationException("Failed to retrieve %s resource: %s/%s. Message: %s"
                    .formatted(resourceType.getSimpleName(), namespace, name, e.getMessage()));
        }

        if (resource == null && !optional) {
            throw new ReconciliationException("No such %s resource: %s/%s".formatted(resourceType.getSimpleName(), namespace, name));
        }

        return resource;
    }

    public static boolean routeExternalCertificateSupported(Context<Console> context) {
        if (!resourceSupported(context, Route.class)) {
            return false;
        }

        if (resourceSupported(context, ClusterVersion.class)) {
            String version = Optional.ofNullable(getResource(context, ClusterVersion.class, null, "version", true))
                    .map(ClusterVersion::getStatus)
                    .map(ClusterVersionStatus::getDesired)
                    .map(Release::getVersion)
                    .orElse("");

            // RouteExternalCertificate is GA on 4.19 and after
            if (isOpenShiftVersionAtLeast(version, 4, 19)) {
                return true;
            }
        }

        if (resourceSupported(context, FeatureGate.class)) {
            // Check whether the cluster-scope "cluster" FeatureGate CR has enabled RouteExternalCertificate
            return Optional.ofNullable(getResource(context, FeatureGate.class, null, "cluster", true))
                    .map(FeatureGate::getStatus)
                    .map(FeatureGateStatus::getFeatureGates)
                    .map(Collection::stream)
                    .orElseGet(Stream::empty)
                    .map(FeatureGateDetails::getEnabled)
                    .filter(Objects::nonNull)
                    .flatMap(Collection::stream)
                    .map(FeatureGateAttributes::getName)
                    .anyMatch("RouteExternalCertificate"::equals);
        }

        return false;
    }

    static boolean isOpenShiftVersionAtLeast(String version, int minMajor, int minMinor) {
        var matcher = Pattern.compile("^(\\d+)\\.(\\d+)").matcher(version);
        if (matcher.find()) {
            int major = Integer.parseInt(matcher.group(1));
            int minor = Integer.parseInt(matcher.group(2));
            return major > minMajor || major == minMajor && minor >= minMinor;
        }
        return false;
    }

    public static boolean networkPolicyEnabled(Console primary) {
        return Optional.ofNullable(primary.getSpec().getNetworking())
                .map(Networking::getNetworkPolicy)
                .map(NetworkPolicySpec::getEnabled)
                .orElseGet(() -> ConfigProvider.getConfig()
                        .getOptionalValue("console.network-policy.enabled", Boolean.class)
                        .orElse(false));
    }

    /**
     * Whether the source of ingress traffic to the console (and Dex) can be determined,
     * either from the operator-derived default (OpenShift router namespaces) or from
     * the peers declared in {@code spec.networking.networkPolicy.ingress.from}.
     */
    public static boolean networkPolicyEdgeSourceKnown(Console primary, Context<Console> context) {
        var ingress = Optional.ofNullable(primary.getSpec().getNetworking())
                .map(Networking::getNetworkPolicy)
                .map(NetworkPolicySpec::getIngress);

        boolean disableDefaultFrom = ingress
                .map(NetworkPolicyIngressSpec::getDisableDefaultFrom)
                .orElse(false);

        boolean hasCustomPeers = ingress
                .map(NetworkPolicyIngressSpec::getFrom)
                .filter(Predicate.not(Collection::isEmpty))
                .isPresent();

        return hasCustomPeers || !disableDefaultFrom && resourceSupported(context, Route.class);
    }

    public static boolean dexIntegrationEnabled(Console primary) {
        var security = primary.getSpec().getSecurity();

        if (security == null) {
            return false;
        }

        return security.getOpenshift() != null || security.getLdap() != null;
    }

    public static boolean dexOpenshiftIntegrationEnabled(Console primary) {
        var security = primary.getSpec().getSecurity();

        if (security == null) {
            return false;
        }

        return security.getOpenshift() != null;
    }

    /**
     * Check whether user-provided pass-through TLS is in effect for the Console CR.
     * This is the case when the TLS certificate has been provided in the CR and Dex
     * is not enabled (i.e. there is no need to have two routes with pass-based
     * routing and re-encrypt TLS).
     */
    public static boolean userProvidedPassthroughTLS(Console primary) {
        return !dexIntegrationEnabled(primary) && primary.getSpec().getTls() != null;
    }

    /**
     * Check whether an OpenShift Route with re-encrypt TLS is in effect for the Console
     * CR. This will be used when the operator is running in OpenShift and either Dex is
     * enabled (we need to re-encrypt for path-based routing) or not user-provided TLS 
     * certificate is available (we re-encrypt the backend where the user-facing ingress
     * is using the OpenShift provided certificate).
     */
    public static boolean servingCertificateReencryptTLS(Console primary, Context<Console> context) {
        return !userProvidedPassthroughTLS(primary) && resourceSupported(context, Route.class);
    }
}

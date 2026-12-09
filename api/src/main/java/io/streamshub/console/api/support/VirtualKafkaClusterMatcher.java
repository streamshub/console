package io.streamshub.console.api.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.Ingresses;

/**
 * Normalizes bootstrap addresses so that the {@code bootstrap.servers} configured
 * for a Kafka cluster can be compared with the bootstrap addresses reported by
 * discovered {@link VirtualKafkaCluster} resources.
 *
 * <p>Normalization is textual only: addresses are trimmed and lowercased, and a
 * {@code .svc.cluster.local} host suffix is shortened to {@code .svc} so that the
 * two common forms of an in-cluster Service address compare equal. Host names are
 * never resolved, so no DNS lookups are performed and addresses that cannot be
 * resolved from the console process still match. A textual miss only means the
 * cluster is not auto-marked as virtual - the {@code kind} of the cluster can
 * always be set explicitly instead.
 *
 * <p>Load balancer ingress points are deliberately not used as match candidates:
 * a {@code loadBalancer} ingress may be shared by several virtual clusters, which
 * all report the same load balancer address, and the proxy distinguishes them by
 * the hostname of the address the client connects with, so a bare load balancer
 * address cannot identify a single virtual cluster anyway. Only the
 * {@code bootstrapServer} reported for each ingress, which is unique per virtual
 * cluster, is matched.
 */
public final class VirtualKafkaClusterMatcher {

    /**
     * Name of the informer index holding, for each virtual cluster, the normalized
     * {@code status.ingresses[].bootstrapServer} values it reports.
     */
    public static final String BOOTSTRAP_SERVER_INDEX = "bootstrapServer";

    private static final String CLUSTER_LOCAL_SUFFIX = ".svc.cluster.local";
    private static final String SVC_SUFFIX = ".svc";

    private VirtualKafkaClusterMatcher() {
    }

    /**
     * Index keys for a virtual cluster: one normalized
     * {@code status.ingresses[].bootstrapServer} value per ingress that has
     * reported one. A virtual cluster that has not reported a bootstrap address
     * yet (for example, before being accepted) has no keys.
     *
     * @param vkc virtual cluster, may be {@code null}
     *
     * @return the normalized bootstrap addresses reported by the virtual cluster
     */
    public static List<String> bootstrapServerIndexKeys(VirtualKafkaCluster vkc) {
        List<String> keys = new ArrayList<>();

        if (vkc == null || vkc.getStatus() == null || vkc.getStatus().getIngresses() == null) {
            return keys;
        }

        for (Ingresses ingress : vkc.getStatus().getIngresses()) {
            if (ingress == null || ingress.getBootstrapServer() == null) {
                continue;
            }

            String key = normalize(ingress.getBootstrapServer());

            if (key != null && !keys.contains(key)) {
                keys.add(key);
            }
        }

        return keys;
    }

    /**
     * Normalized entries of a configured {@code bootstrap.servers} value, which is
     * a comma-separated list of {@code host:port} addresses.
     *
     * @param bootstrapServers configured {@code bootstrap.servers}, may be {@code null}
     *
     * @return the normalized addresses, deduplicated, order preserved
     */
    public static List<String> configuredBootstrapAddresses(String bootstrapServers) {
        List<String> addresses = new ArrayList<>();

        if (bootstrapServers == null) {
            return addresses;
        }

        for (String entry : bootstrapServers.split(",")) {
            String address = normalize(entry);

            if (address != null && !addresses.contains(address)) {
                addresses.add(address);
            }
        }

        return addresses;
    }

    /**
     * Normalizes a single {@code host:port} address: trimmed, lowercased, and with
     * a {@code .svc.cluster.local} host suffix shortened to {@code .svc}. IPv6
     * hosts must be bracketed, as in {@code [2001:db8::1]:9092}, which is also
     * the form used in {@code bootstrap.servers}.
     *
     * @param address address to normalize, may be {@code null}
     *
     * @return the normalized address, or {@code null} when blank
     */
    public static String normalize(String address) {
        if (address == null) {
            return null;
        }

        String normalized = address.strip().toLowerCase(Locale.ROOT);

        if (normalized.isEmpty()) {
            return null;
        }

        int portSeparator = normalized.lastIndexOf(':');
        String host = portSeparator >= 0 ? normalized.substring(0, portSeparator) : normalized;
        String port = portSeparator >= 0 ? normalized.substring(portSeparator) : "";

        if (host.endsWith(CLUSTER_LOCAL_SUFFIX)) {
            host = host.substring(0, host.length() - CLUSTER_LOCAL_SUFFIX.length()) + SVC_SUFFIX;
        }

        return host + port;
    }
}

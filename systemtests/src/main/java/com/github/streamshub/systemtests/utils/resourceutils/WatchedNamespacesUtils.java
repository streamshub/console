package com.github.streamshub.systemtests.utils.resourceutils;

import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.Logger;

import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.status.Condition;
import com.github.streamshub.systemtests.logs.LogWrapper;

import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.skodjob.kubetest4j.resources.KubeResourceManager;

/**
 * Helpers for checking what the operator reports about the namespaces it watches.
 */
public class WatchedNamespacesUtils {
    private static final Logger LOGGER = LogWrapper.getLogger(WatchedNamespacesUtils.class);

    public static final String MANAGED_BY_LABEL = "app.kubernetes.io/managed-by";
    public static final String MANAGER = "streamshub-console-operator";
    public static final String READY_CONDITION = "Ready";
    public static final String NAMESPACE_NOT_WATCHED = "NamespaceNotWatched";
    private static final Pattern WATCHING_NAMESPACES_PATTERN = Pattern.compile("watching namespaces \\[([^]]*)]");

    private WatchedNamespacesUtils() {
    }

    /**
     * Returns the Ready condition of the Console, or null when the Console has no
     * Ready condition yet.
     */
    public static Condition getReadyCondition(String namespace, String name) {
        var console = ResourceUtils.getKubeResource(Console.class, namespace, name);

        if (console.getStatus() == null) {
            return null;
        }

        return console.getStatus().getConditions().stream()
                .filter(c -> READY_CONDITION.equals(c.getType()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Removes the finalizers from the Console instances in the namespace without
     * waiting for them to become ready. Consoles outside the watched namespaces never
     * reach Ready=True, so the waiting variant does not work for them.
     */
    public static void removeConsoleInstancesFinalizersWithoutWait(String namespace) {
        var client = ResourceUtils.getKubeResourceClient(Console.class);

        for (Console console : client.inNamespace(namespace).list().getItems()) {
            var finalizers = console.getMetadata().getFinalizers();

            if (finalizers == null || finalizers.isEmpty()) {
                continue;
            }

            LOGGER.info("Removing finalizers from Console instance '{}/{}'", namespace, console.getMetadata().getName());
            console.getMetadata().setFinalizers(null);
            client.inNamespace(namespace).withName(console.getMetadata().getName()).edit(c -> console);
        }
    }

    /**
     * Operator-managed ClusterRoleBindings with any ServiceAccount subject in the
     * given namespace.
     */
    public static List<ClusterRoleBinding> clusterRoleBindingsWithSubjectNamespace(String namespace) {
        return KubeResourceManager.get().kubeClient().getClient().rbac().clusterRoleBindings()
                .withLabel(MANAGED_BY_LABEL, MANAGER)
                .list()
                .getItems()
                .stream()
                .filter(crb -> crb.getSubjects().stream()
                        .anyMatch(s -> "ServiceAccount".equals(s.getKind()) && namespace.equals(s.getNamespace())))
                .toList();
    }

    /**
     * Reads the log of the newest running pod of the named Deployment.
     */
    public static String getOperatorPodLog(String namespace, String deploymentName) {
        var client = KubeResourceManager.get().kubeClient().getClient();
        var deployment = client.apps().deployments().inNamespace(namespace).withName(deploymentName).get();

        if (deployment == null) {
            throw new NoSuchElementException("Deployment '%s' not found in namespace '%s'".formatted(deploymentName, namespace));
        }

        var pod = client.pods()
                .inNamespace(namespace)
                .withLabels(deployment.getSpec().getSelector().getMatchLabels())
                .list()
                .getItems()
                .stream()
                .filter(p -> "Running".equals(p.getStatus().getPhase()))
                .max(Comparator.comparing(p -> p.getStatus().getStartTime()))
                .orElseThrow(() -> new NoSuchElementException("No running pod found for Deployment '%s' in namespace '%s'".formatted(deploymentName, namespace)));

        LOGGER.debug("Reading operator pod log: {}/{}", namespace, pod.getMetadata().getName());
        return client.pods().inNamespace(namespace).withName(pod.getMetadata().getName()).getLog();
    }

    /**
     * The watched namespaces reported by the operator's most recent startup log line,
     * for example "Controller consolereconciler watching namespaces [a, b]".
     */
    public static Set<String> watchedNamespacesFromLog(String log) {
        Matcher matcher = WATCHING_NAMESPACES_PATTERN.matcher(log);
        Set<String> namespaces = Set.of();

        while (matcher.find()) {
            namespaces = Set.of(matcher.group(1).split(",\s*"));
        }

        return namespaces;
    }
}

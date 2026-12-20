package com.github.streamshub.systemtests.upgrade;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.spec.KafkaClusterBuilder;
import com.github.streamshub.systemtests.TestCaseConfig;
import com.github.streamshub.systemtests.constants.Constants;
import com.github.streamshub.systemtests.setup.console.ConsoleInstanceSetup;
import com.github.streamshub.systemtests.setup.console.ConsoleOperatorSetup;
import com.github.streamshub.systemtests.setup.console.InstallConfig;
import com.github.streamshub.systemtests.setup.strimzi.KafkaSetup;
import com.github.streamshub.systemtests.utils.Utils;
import com.github.streamshub.systemtests.utils.playwright.PwUtils;
import com.github.streamshub.systemtests.utils.resourceutils.NamespaceUtils;
import com.github.streamshub.systemtests.utils.resourceutils.ResourceUtils;
import com.github.streamshub.systemtests.utils.resourceutils.WatchedNamespacesUtils;
import com.github.streamshub.systemtests.utils.resourceutils.console.ConsoleUtils;
import com.github.streamshub.systemtests.utils.resourceutils.kafka.KafkaTopicUtils;
import com.github.streamshub.systemtests.utils.testchecks.TopicChecks;

import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.PolicyRule;
import io.skodjob.kubetest4j.resources.KubeResourceManager;
import io.skodjob.kubetest4j.wait.Wait;

import static com.github.streamshub.systemtests.utils.Utils.getTestCaseConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the upgrade from an operator version that watches every namespace to one that
 * watches only the namespaces listed in CONSOLE_WATCH_NAMESPACES.
 *
 * <p>The watched namespaces are configured before the old version is installed: the old
 * operator ignores the settings, which is how an admin prepares for this upgrade. One
 * Console stays in a watched namespace, three are frozen by the upgrade and one is created
 * after it. A frozen Console is deleted and the operator removes what was created for it,
 * without its namespace being watched again. The other frozen Consoles are then re-watched
 * and frozen again, and the namespace of the last one is deleted.</p>
 */
abstract class AbstractWatchedNamespacesUpgradeST extends AbstractUpgradeST {
    private static final Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(AbstractWatchedNamespacesUpgradeST.class);

    protected static final String FROZEN = "frozen";
    protected static final String REMOVED = "removed";
    protected static final String KEPT = "kept";
    protected static final String LATE = "late";
    protected static final String GONE = "gone";

    protected static final long AUDIT_INTERVAL_MS = 15_000L;
    private static final String FINALIZER = "consoles.console.streamshub.github.com/finalizer";

    protected TestCaseConfig tcc;
    protected String keptNamespace;
    protected String goneNamespace;
    protected ConsoleOperatorSetup consoleOperatorSetup = new ConsoleOperatorSetup(Constants.CO_NAMESPACE);

    /**
     * Installs the old operator version, honouring the given operator env.
     */
    protected abstract void installOldOperator(List<EnvVar> env);

    /**
     * Upgrades to the new operator version, keeping the given operator env.
     */
    protected abstract void upgradeOperator(List<EnvVar> env);

    /**
     * Waits until the operator Deployment reports the new operator version.
     */
    protected abstract void awaitNewOperatorVersion();

    /**
     * True when the operator is installed from YAML manifests.
     */
    protected abstract boolean isYamlInstall();

    protected List<EnvVar> operatorEnv(String... namespaces) {
        return List.of(
                new EnvVar(InstallConfig.WATCH_NAMESPACES_ENV, String.join(",", namespaces), null),
                new EnvVar(InstallConfig.AUDIT_INTERVAL_ENV, AUDIT_INTERVAL_MS / 1000 + "s", null));
    }

    void createConsoles() {
        // the UI checks open the Console at the test case's default hostname
        var promiseFrozen = Utils.runAsyncWithContext(() -> {
            ConsoleInstanceSetup.setupIfNeeded(ConsoleInstanceSetup.getDefaultConsoleInstance(
                    tcc.namespace(), FROZEN, tcc.kafkaName(), tcc.kafkaUserName())
                .editSpec()
                    .withHostname(ConsoleUtils.getConsoleUiHostname(tcc.consoleInstanceName()))
                .endSpec()
                .build());
        });
        var promiseRemoved = Utils.runAsyncWithContext(() -> {
            createDefaultConsole(tcc.namespace(), REMOVED);
        });
        var promiseKept = Utils.runAsyncWithContext(() -> {
            createConsoleUsingPlainListener(keptNamespace, KEPT);
        });
        var promiseGone = Utils.runAsyncWithContext(() -> {
            createConsoleUsingPlainListener(goneNamespace, GONE);
        });

        CompletableFuture.allOf(promiseFrozen, promiseRemoved, promiseKept, promiseGone).join();    }

    @Test
    void testUpgradeToWatchedNamespaces() {
        var watchedEnv = operatorEnv(Constants.CO_NAMESPACE, keptNamespace);

        // 1. install the old version; it ignores the settings and watches everything
        LOGGER.info("Installing old Console Operator watching only '{}' and '{}' after the upgrade", Constants.CO_NAMESPACE, keptNamespace);
        installOldOperator(watchedEnv);

        createConsoles();

        awaitConsoleReady(tcc.namespace(), FROZEN);
        awaitConsoleReady(tcc.namespace(), REMOVED);
        awaitConsoleReady(keptNamespace, KEPT);
        awaitConsoleReady(goneNamespace, GONE);

        var frozenBindings = recordedBindingNames(tcc.namespace(), FROZEN);
        var removedBindings = recordedBindingNames(tcc.namespace(), REMOVED);

        // 2. upgrade
        LOGGER.info("Upgrading the Console Operator with watched namespaces '{}' and '{}'", Constants.CO_NAMESPACE, keptNamespace);
        upgradeOperator(watchedEnv);
        awaitNewOperatorVersion();
        // the version label changes before the new pod runs, so wait for the rollout
        awaitOperatorRolledOut();

        // 3. the operator now watches exactly the configured namespaces
        var operatorLog = WatchedNamespacesUtils.getOperatorPodLog(Constants.CO_NAMESPACE,
                consoleOperatorSetup.getDeploymentName());
        assertEquals(Set.of(Constants.CO_NAMESPACE, keptNamespace),
                WatchedNamespacesUtils.watchedNamespacesFromLog(operatorLog),
                () -> "Operator log does not report the expected watched namespaces");

        // kept stays ready throughout, never reported as not watched
        assertConsoleNeverNotWatched(keptNamespace, KEPT, 2 * AUDIT_INTERVAL_MS);

        awaitConsoleNotWatched(tcc.namespace(), FROZEN);
        awaitConsoleNotWatched(tcc.namespace(), REMOVED);
        awaitConsoleNotWatched(goneNamespace, GONE);

        assertConditionNamesBindings(tcc.namespace(), FROZEN, frozenBindings);
        assertConditionNamesBindings(tcc.namespace(), REMOVED, removedBindings);

        // the resources created for the frozen Consoles remain
        for (var consoleName : List.of(FROZEN, REMOVED)) {
            for (var bindingName : consoleName.equals(FROZEN) ? frozenBindings : removedBindings) {
                assertNotNull(getClusterRoleBinding(bindingName));
            }

            assertNotNull(getClusterRole(tcc.namespace() + "-" + consoleName + "-console-clusterrole"));
            assertNotNull(getClusterRole(tcc.namespace() + "-" + consoleName + "-prometheus-clusterrole"));
            assertNotNull(ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.ServiceAccount.class,
                    tcc.namespace(), consoleName + "-console-serviceaccount"));
            assertNotNull(ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.ServiceAccount.class,
                    tcc.namespace(), consoleName + "-prometheus-serviceaccount"));
        }

        assertTrue(isDeploymentReady(tcc.namespace(), ConsoleUtils.getConsoleDeploymentName(FROZEN)),
                "The frozen Console's deployment is no longer ready");

        // the frozen Console's UI keeps working
        PwUtils.login(tcc);
        TopicChecks.checkOverviewPageTopicState(tcc, tcc.kafkaName(), TOTAL_TOPICS_COUNT, TOTAL_TOPICS_COUNT,
                TOTAL_REPLICATED_TOPICS_COUNT, UNDER_REPLICATED_TOPICS_COUNT, UNAVAILABLE_TOPICS_COUNT);
        TopicChecks.checkTopicsPageTopicState(tcc, tcc.kafkaName(), TOTAL_TOPICS_COUNT,
                TOTAL_REPLICATED_TOPICS_COUNT, UNDER_REPLICATED_TOPICS_COUNT, UNAVAILABLE_TOPICS_COUNT);

        // and its status does not change between audit runs
        assertResourceVersionStable(tcc.namespace(), FROZEN, 2 * AUDIT_INTERVAL_MS);

        if (isYamlInstall()) {
            var deployment = ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.apps.Deployment.class,
                    Constants.CO_NAMESPACE, consoleOperatorSetup.getDeploymentName());
            assertTrue(deployment.getSpec().getTemplate().getSpec().getContainers().getFirst().getEnv().stream()
                            .noneMatch(e -> e.getName().equals(VersionModificationDataLoader.PER_CONTROLLER_NAMESPACES_ENV)),
                    "The upgraded operator Deployment still pins the controller namespaces");
        }

        // 4. a Console created after the upgrade gets nothing
        createConsoleWithoutWait(tcc.namespace(), LATE);
        awaitConsoleNotWatched(tcc.namespace(), LATE);

        var lateReady = WatchedNamespacesUtils.getReadyCondition(tcc.namespace(), LATE);
        assertTrue(lateReady.getMessage().contains("No resources were created for it."),
                () -> "Unexpected message on the late Console: " + lateReady.getMessage());
        assertNothingCreatedForLateConsole();

        // 5. deleting a frozen Console removes what was created for it, without watching its namespace
        var frozenVersion = getConsole(tcc.namespace(), FROZEN).getMetadata().getResourceVersion();
        deleteConsole(tcc.namespace(), REMOVED);

        Wait.until("Deleted Console is removed by the operator", 1000, 2 * AUDIT_INTERVAL_MS + 10000,
                () -> getConsole(tcc.namespace(), REMOVED) == null);

        assertResourcesRemoved(REMOVED, removedBindings);

        // nothing was created for the late Console and the other frozen Console is untouched
        assertNothingCreatedForLateConsole();

        var frozen = getConsole(tcc.namespace(), FROZEN);
        assertEquals(frozenVersion, frozen.getMetadata().getResourceVersion());
        assertTrue(frozen.getMetadata().getFinalizers().contains(FINALIZER));
        for (var bindingName : frozenBindings) {
            assertNotNull(getClusterRoleBinding(bindingName));
        }

        // 6. watching the namespace again reconciles the frozen Consoles
        LOGGER.info("Adding '{}' to the watched namespaces", tcc.namespace());
        consoleOperatorSetup.editEnv(env -> replaceWatchNamespaces(env, Constants.CO_NAMESPACE, keptNamespace, tcc.namespace()));

        // reconciled again with one Ready condition; readiness is not awaited because the new
        // operator's default API image may not be pullable for a snapshot build
        awaitConsoleReconciled(tcc.namespace(), FROZEN);
        awaitConsoleReconciled(tcc.namespace(), LATE);
        assertEquals(1, countReadyConditions(tcc.namespace(), FROZEN));
        assertEquals(1, countReadyConditions(tcc.namespace(), LATE));

        // the Prometheus ClusterRole grants nodes/metrics, not nodes/proxy
        var prometheusRole = getClusterRole(tcc.namespace() + "-" + FROZEN + "-prometheus-clusterrole");
        var grantedResources = prometheusRole.getRules().stream()
                .map(PolicyRule::getResources)
                .flatMap(List::stream)
                .toList();
        assertTrue(grantedResources.contains("nodes/metrics"),
                () -> "Expected the Prometheus ClusterRole to grant nodes/metrics: " + prometheusRole);
        assertFalse(grantedResources.contains("nodes/proxy"),
                () -> "Expected the Prometheus ClusterRole not to grant nodes/proxy: " + prometheusRole);

        // removing the namespace again freezes the re-watched Consoles
        LOGGER.info("Removing '{}' from the watched namespaces again", tcc.namespace());
        consoleOperatorSetup.editEnv(env -> replaceWatchNamespaces(env, Constants.CO_NAMESPACE, keptNamespace));

        awaitConsoleNotWatched(tcc.namespace(), FROZEN);
        awaitConsoleNotWatched(tcc.namespace(), LATE);

        // the Console in a watched namespace is not reported, whatever its readiness
        var keptReady = WatchedNamespacesUtils.getReadyCondition(keptNamespace, KEPT);
        assertFalse(WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED.equals(keptReady.getReason()),
                () -> "Console in a watched namespace was reported as not watched: " + keptReady.getMessage());

        // 7. deleting the namespace of a frozen Console completes
        deleteNamespaceWithFrozenConsole();
    }

    private void assertNothingCreatedForLateConsole() {
        assertNull(ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.ServiceAccount.class,
                tcc.namespace(), LATE + "-console-serviceaccount"));
        assertTrue(WatchedNamespacesUtils.clusterRoleBindingsWithSubjectNamespace(tcc.namespace()).stream()
                        .noneMatch(crb -> crb.getSubjects().stream()
                                .anyMatch(s -> s.getName().startsWith(LATE + "-"))),
                "No ClusterRoleBindings were expected for the late Console");
    }

    private void assertResourcesRemoved(String consoleName, Set<String> bindingNames) {
        for (var bindingName : bindingNames) {
            assertNull(getClusterRoleBinding(bindingName));
        }

        assertNull(getClusterRole(tcc.namespace() + "-" + consoleName + "-console-clusterrole"));
        assertNull(getClusterRole(tcc.namespace() + "-" + consoleName + "-prometheus-clusterrole"));
        // namespaced resources are garbage collected through their owner references
        Wait.until("ServiceAccounts of the deleted Console are garbage collected", 1000, 60000,
                () -> ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.ServiceAccount.class,
                        tcc.namespace(), consoleName + "-console-serviceaccount") == null
                    && ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.ServiceAccount.class,
                        tcc.namespace(), consoleName + "-prometheus-serviceaccount") == null);
    }

    private void deleteNamespaceWithFrozenConsole() {
        var goneBindings = recordedBindingNames(goneNamespace, GONE);
        assertFalse(goneBindings.isEmpty(), "Expected ClusterRoleBindings for the Console in " + goneNamespace);
        LOGGER.info("Deleting namespace '{}' with a frozen Console", goneNamespace);
        ResourceUtils.getKubeResourceClient(io.fabric8.kubernetes.api.model.Namespace.class)
                .withName(goneNamespace)
                .delete();

        Wait.until("Namespace with a frozen Console is deleted", 1000, 2 * AUDIT_INTERVAL_MS + 180000,
                () -> ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.Namespace.class, goneNamespace) == null);

        for (var bindingName : goneBindings) {
            assertNull(getClusterRoleBinding(bindingName));
        }
    }

    /**
     * Waits until the operator Deployment's latest generation is fully rolled out and the
     * pods of earlier generations are gone, so that the operator log read next comes from
     * the new pod.
     */
    private void awaitOperatorRolledOut() {
        var deploymentName = consoleOperatorSetup.getDeploymentName();

        Wait.until("Operator Deployment '%s' is rolled out".formatted(deploymentName), 1000, 300000, () -> {
            var deployment = ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.apps.Deployment.class,
                    Constants.CO_NAMESPACE, deploymentName);
            var status = deployment.getStatus();
            int replicas = Optional.ofNullable(deployment.getSpec().getReplicas()).orElse(1);

            if (status == null || status.getObservedGeneration() == null
                    || status.getObservedGeneration() < deployment.getMetadata().getGeneration()) {
                return false;
            }

            var pods = ResourceUtils.getKubeResourceClient(io.fabric8.kubernetes.api.model.Pod.class)
                    .inNamespace(Constants.CO_NAMESPACE)
                    .withLabels(deployment.getSpec().getSelector().getMatchLabels())
                    .list()
                    .getItems();

            return Objects.equals(status.getUpdatedReplicas(), replicas)
                    && Objects.equals(status.getAvailableReplicas(), replicas)
                    && Objects.equals(status.getReplicas(), replicas)
                    && pods.size() == replicas;
        });
    }

    private void createDefaultConsole(String namespace, String name) {
        ConsoleInstanceSetup.setupIfNeeded(ConsoleInstanceSetup.getDefaultConsoleInstance(
                namespace, name, tcc.kafkaName(), tcc.kafkaUserName()).build());
    }

    private void createConsoleWithoutWait(String namespace, String name) {
        // no wait for readiness: used for Consoles that are not reconciled
        KubeResourceManager.get().createResourceWithoutWait(ConsoleInstanceSetup.getDefaultConsoleInstance(
                namespace, name, tcc.kafkaName(), tcc.kafkaUserName()).build());
    }

    /**
     * A Console that references the Kafka cluster in the test namespace through the plain
     * listener, which needs no credentials.
     */
    private void createConsoleUsingPlainListener(String namespace, String name) {
        var builder = ConsoleInstanceSetup.getDefaultConsoleInstance(namespace, name, tcc.kafkaName(), null)
                .editSpec()
                    .withKafkaClusters(new KafkaClusterBuilder()
                            .withId(tcc.kafkaName())
                            .withName(tcc.kafkaName())
                            .withListener(Constants.PLAIN_LISTENER_NAME)
                            .withNamespace(tcc.namespace())
                            .build())
                .endSpec();

        ConsoleInstanceSetup.setupIfNeeded(builder.build());
    }

    private List<EnvVar> replaceWatchNamespaces(List<EnvVar> env, String... namespaces) {
        var newEnv = new ArrayList<>(env);
        newEnv.removeIf(e -> e.getName().equals(InstallConfig.WATCH_NAMESPACES_ENV));
        newEnv.add(new EnvVar(InstallConfig.WATCH_NAMESPACES_ENV, String.join(",", namespaces), null));
        return newEnv;
    }

    protected Console getConsole(String namespace, String name) {
        return ResourceUtils.getKubeResource(Console.class, namespace, name);
    }

    private Set<String> recordedBindingNames(String namespace, String consoleName) {
        var serviceAccounts = Set.of(consoleName + "-console-serviceaccount", consoleName + "-prometheus-serviceaccount");

        return WatchedNamespacesUtils.clusterRoleBindingsWithSubjectNamespace(namespace).stream()
                .filter(crb -> crb.getSubjects().stream()
                        .anyMatch(s -> serviceAccounts.contains(s.getName())))
                .map(crb -> crb.getMetadata().getName())
                .collect(Collectors.toSet());
    }

    private void assertConditionNamesBindings(String namespace, String consoleName, Set<String> bindingNames) {
        var ready = WatchedNamespacesUtils.getReadyCondition(namespace, consoleName);

        assertEquals("False", ready.getStatus());
        assertEquals(WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED, ready.getReason());
        assertTrue(ready.getMessage().contains("ClusterRoleBindings"),
                () -> "Expected the message to name the remaining ClusterRoleBindings: " + ready.getMessage());

        for (var bindingName : bindingNames) {
            assertTrue(ready.getMessage().contains(bindingName),
                    () -> "Expected the message to name '" + bindingName + "': " + ready.getMessage());
        }
    }

    private void awaitConsoleReady(String namespace, String name) {
        Wait.until("Console '%s/%s' is ready".formatted(namespace, name), 1000, 300000, () -> {
            var ready = WatchedNamespacesUtils.getReadyCondition(namespace, name);
            return ready != null && "True".equals(ready.getStatus());
        });
    }

    private void awaitConsoleReconciled(String namespace, String name) {
        Wait.until("Console '%s/%s' is reconciled again".formatted(namespace, name), 1000, 120000, () -> {
            var ready = WatchedNamespacesUtils.getReadyCondition(namespace, name);
            return ready != null && !WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED.equals(ready.getReason());
        });
    }

    private void awaitConsoleNotWatched(String namespace, String name) {
        long timeout = InstallConfig.AUDIT_INITIAL_DELAY_MS + InstallConfig.LEASE_DURATION_MS + 60000;
        Wait.until("Console '%s/%s' is reported as not watched".formatted(namespace, name), 1000, timeout, () -> {
            var ready = WatchedNamespacesUtils.getReadyCondition(namespace, name);
            return ready != null
                    && "False".equals(ready.getStatus())
                    && WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED.equals(ready.getReason());
        });
    }

    private void assertConsoleNeverNotWatched(String namespace, String name, long durationMs) {
        long deadline = System.currentTimeMillis() + durationMs;

        while (System.currentTimeMillis() < deadline) {
            var ready = WatchedNamespacesUtils.getReadyCondition(namespace, name);
            assertNotNull(ready, () -> "Console '%s/%s' lost its Ready condition".formatted(namespace, name));
            assertNotEquals(WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED,
                    ready.getReason(),
                    () -> "Console '%s/%s' was reported as not watched: %s".formatted(namespace, name, ready.getMessage()));
            Utils.sleepWait(2000);
        }
    }

    private void assertResourceVersionStable(String namespace, String name, long durationMs) {
        var resourceVersion = getConsole(namespace, name).getMetadata().getResourceVersion();
        long deadline = System.currentTimeMillis() + durationMs;

        while (System.currentTimeMillis() < deadline) {
            Utils.sleepWait(5000);
            assertEquals(resourceVersion, getConsole(namespace, name).getMetadata().getResourceVersion(),
                    "The Console status changed between audit runs");
        }
    }

    private long countReadyConditions(String namespace, String name) {
        var console = getConsole(namespace, name);
        return console.getStatus().getConditions().stream()
                .filter(c -> "Ready".equals(c.getType()))
                .count();
    }

    private void deleteConsole(String namespace, String name) {
        LOGGER.info("Deleting Console '{}/{}' without waiting for cleanup", namespace, name);
        ResourceUtils.getKubeResourceClient(Console.class)
                .inNamespace(namespace)
                .withName(name)
                .delete();
    }

    private ClusterRoleBinding getClusterRoleBinding(String name) {
        return ResourceUtils.getKubeResource(ClusterRoleBinding.class, name);
    }

    private ClusterRole getClusterRole(String name) {
        return ResourceUtils.getKubeResource(ClusterRole.class, name);
    }

    private boolean isDeploymentReady(String namespace, String deploymentName) {
        var deployment = ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.apps.Deployment.class, namespace, deploymentName);

        if (deployment == null || deployment.getStatus() == null || deployment.getStatus().getConditions() == null) {
            return false;
        }

        return deployment.getStatus().getConditions().stream()
                .anyMatch(c -> "Available".equals(c.getType()) && "True".equals(c.getStatus()));
    }

    @BeforeAll
    void testClassSetup() {
        tcc = getTestCaseConfig();
        keptNamespace = tcc.namespace() + "-kept";
        goneNamespace = tcc.namespace() + "-gone";

        NamespaceUtils.prepareNamespace(tcc.namespace());
        NamespaceUtils.prepareNamespace(keptNamespace);
        NamespaceUtils.prepareNamespace(goneNamespace);
        KafkaSetup.setupDefaultKafkaIfNeeded(tcc.namespace(), tcc.kafkaName());

        KafkaTopicUtils.setupTopicsIfNeededAndReturn(tcc.namespace(), tcc.kafkaName(), Constants.REPLICATED_TOPICS_PREFIX, REPLICATED_TOPICS_COUNT, 1, 1, 1);
    }

    /**
     * Deletes the Consoles while the operator still runs, so that it removes their finalizers.
     * The resource manager deletes the upgraded operator before the Consoles, after which
     * every Console with a finalizer waits out the deletion timeout. Finalizers still present
     * after the wait are removed by hand.
     */
    @AfterEach
    void testCaseTeardown() {
        var namespaces = List.of(tcc.namespace(), keptNamespace, goneNamespace);
        var client = ResourceUtils.getKubeResourceClient(Console.class);

        if (ResourceUtils.getKubeResource(io.fabric8.kubernetes.api.model.apiextensions.v1.CustomResourceDefinition.class,
                HasMetadata.getFullResourceName(Console.class)) == null) {
            // the operator was never installed, so there are no Consoles
            return;
        }

        namespaces.forEach(ns -> client.inNamespace(ns).delete());

        long deadline = System.currentTimeMillis() + InstallConfig.AUDIT_INITIAL_DELAY_MS + InstallConfig.LEASE_DURATION_MS
                + 2 * AUDIT_INTERVAL_MS + 30_000;
        while (System.currentTimeMillis() < deadline
                && namespaces.stream().anyMatch(ns -> !client.inNamespace(ns).list().getItems().isEmpty())) {
            Utils.sleepWait(2000);
        }

        namespaces.forEach(WatchedNamespacesUtils::removeConsoleInstancesFinalizersWithoutWait);
    }

    @AfterAll
    void testClassTeardown() {
        tcc.playwright().close();
    }
}

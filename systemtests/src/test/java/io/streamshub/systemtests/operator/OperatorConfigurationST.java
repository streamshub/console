package io.streamshub.systemtests.operator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.systemtests.AbstractST;
import io.streamshub.systemtests.TestCaseConfig;
import io.streamshub.systemtests.constants.Constants;
import io.streamshub.systemtests.constants.TestTags;
import io.streamshub.systemtests.locators.ConsoleLocators;
import io.streamshub.systemtests.locators.KafkaDashboardPageSelectors;
import io.streamshub.systemtests.logs.LogWrapper;
import io.streamshub.systemtests.setup.console.ConsoleInstanceSetup;
import io.streamshub.systemtests.setup.console.InstallConfig;
import io.streamshub.systemtests.setup.strimzi.KafkaSetup;
import io.streamshub.systemtests.utils.playwright.PwPageUrls;
import io.streamshub.systemtests.utils.playwright.PwUtils;
import io.streamshub.systemtests.utils.resourceutils.NamespaceUtils;
import io.streamshub.systemtests.utils.Utils;
import io.streamshub.systemtests.utils.resourceutils.ResourceUtils;
import io.streamshub.systemtests.utils.resourceutils.WatchedNamespacesUtils;
import io.streamshub.systemtests.utils.resourceutils.console.ConsoleUtils;

import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.skodjob.kubetest4j.resources.KubeResourceManager;
import io.skodjob.kubetest4j.wait.Wait;

import static io.streamshub.systemtests.utils.Utils.getTestCaseConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag(TestTags.REGRESSION)
class OperatorConfigurationST extends AbstractST {

    private static final Logger LOGGER = LogWrapper.getLogger(OperatorConfigurationST.class);
    private static final String DENIED_ACTION_ENV = "env:CONSOLE_SERVICE_ACCOUNT_ACCESS_REVIEW_DENIED_ACTION:";
    private static final String NO_DEFAULT_CONSOLE_TAG = "no-default-console";
    private static final String UNSET_ENV_TAG = "unset-env:";
    private static final String PER_CONTROLLER_NAMESPACES_ENV = "QUARKUS_OPERATOR_SDK_CONTROLLERS_CONSOLERECONCILER_NAMESPACES";

    protected TestCaseConfig tcc;
    private Console console;
    private Set<String> appliedEnvNames = Set.of();

    // Actions for SAR denial: IGNORE, PRESERVE, REMOVE

    @Test
    @Tag(DENIED_ACTION_ENV + "IGNORE")
    void testIgnoreKafkaUserAccessDenied() {
        PwUtils.navigate(tcc, PwPageUrls.getConsoleUrl(tcc));
        assertKafkaListContains(tcc.kafkaName());

        ConsoleInstanceSetup.removeKafkaUserRBAC(console, true);
        var actualConsole = ResourceUtils.getKubeResourceClient(Console.class)
                .inNamespace(console.getMetadata().getNamespace())
                .withName(console.getMetadata().getName())
                .get();
        assertEquals("True", actualConsole.getStatus().getCondition("Ready").getStatus());

        ConsoleLocators.of(tcc.page()).globalDataRefresh().click();
        assertKafkaListContains(tcc.kafkaName());
    }

    @Test
    @Tag(DENIED_ACTION_ENV + "PRESERVE")
    void testPreserveKafkaUserAccessDenied() {
        PwUtils.navigate(tcc, PwPageUrls.getConsoleUrl(tcc));
        assertKafkaListContains(tcc.kafkaName());

        ConsoleInstanceSetup.removeKafkaUserRBAC(console, false);
        Wait.until("Console has SecurityError", 1000, 10000, () -> {
            var actualConsole = ResourceUtils.getKubeResourceClient(Console.class)
                    .inNamespace(console.getMetadata().getNamespace())
                    .withName(console.getMetadata().getName())
                    .get();
            return "True".equals(actualConsole.getStatus().getCondition("SecurityError").getStatus());
        });

        ConsoleLocators.of(tcc.page()).globalDataRefresh().click();
        assertKafkaListContains(tcc.kafkaName());
    }

    @Test
    @Tag(DENIED_ACTION_ENV + "REMOVE")
    void testRemoveKafkaUserAccessDenied() {
        PwUtils.navigate(tcc, PwPageUrls.getConsoleUrl(tcc));
        assertKafkaListContains(tcc.kafkaName());

        ConsoleInstanceSetup.removeKafkaUserRBAC(console, true);
        Wait.until("Console has SecurityWarning", 1000, 10000, () -> {
            var actualConsole = ResourceUtils.getKubeResourceClient(Console.class)
                    .inNamespace(console.getMetadata().getNamespace())
                    .withName(console.getMetadata().getName())
                    .get();
            if ("True".equals(actualConsole.getStatus().getCondition("SecurityWarning").getStatus())) {
                return "True".equals(actualConsole.getStatus().getCondition("Ready").getStatus());
            }
            return false;
        });

        ConsoleLocators.of(tcc.page()).globalDataRefresh().click();
        assertKafkaListContains("No data available");
    }

    @Test
    @Tag("env:" + InstallConfig.WATCH_NAMESPACES_ENV + ":" + Constants.CO_NAMESPACE)
    @Tag("env:" + InstallConfig.AUDIT_INTERVAL_ENV + ":10s")
    @Tag(NO_DEFAULT_CONSOLE_TAG)
    void testConsoleOutsideWatchedNamespacesIsNotReconciled() {
        assertConsoleOutsideWatchedNamespacesIsNotReconciled();
    }

    /**
     * The setting that ships: without CONSOLE_WATCH_NAMESPACES the operator watches only its
     * own namespace.
     */
    @Test
    @Tag(UNSET_ENV_TAG + InstallConfig.WATCH_NAMESPACES_ENV)
    @Tag("env:" + InstallConfig.AUDIT_INTERVAL_ENV + ":10s")
    @Tag(NO_DEFAULT_CONSOLE_TAG)
    void testDefaultWatchesOnlyTheOperatorNamespace() {
        var operatorEnv = KubeResourceManager.get().kubeClient().getClient().apps().deployments()
                .inNamespace(Constants.CO_NAMESPACE)
                .withName(consoleOperatorSetup.getDeploymentName())
                .get()
                .getSpec().getTemplate().getSpec().getContainers().get(0).getEnv();
        assertTrue(operatorEnv.stream().noneMatch(e -> InstallConfig.WATCH_NAMESPACES_ENV.equals(e.getName())),
                () -> "Expected the operator to run without " + InstallConfig.WATCH_NAMESPACES_ENV + ": " + operatorEnv);

        assertConsoleOutsideWatchedNamespacesIsNotReconciled();
    }

    private void assertConsoleOutsideWatchedNamespacesIsNotReconciled() {
        var consoleName = tcc.consoleInstanceName();
        // no wait for readiness: the Console is never reconciled
        KubeResourceManager.get().createResourceWithoutWait(ConsoleInstanceSetup.getDefaultConsoleInstance(
                tcc.namespace(), consoleName, tcc.kafkaName(), tcc.kafkaUserName()).build());

        long timeout = InstallConfig.AUDIT_INITIAL_DELAY_MS + InstallConfig.LEASE_DURATION_MS + 30000;
        Wait.until("Console is reported as not watched", 1000, timeout, () -> {
            var ready = WatchedNamespacesUtils.getReadyCondition(tcc.namespace(), consoleName);
            return ready != null
                    && "False".equals(ready.getStatus())
                    && WatchedNamespacesUtils.NAMESPACE_NOT_WATCHED.equals(ready.getReason())
                    && ready.getMessage() != null
                    && ready.getMessage().contains("No resources were created for it.");
        });

        // no operator-managed ClusterRoleBindings point at the test namespace
        assertTrue(WatchedNamespacesUtils.clusterRoleBindingsWithSubjectNamespace(tcc.namespace()).isEmpty());

        // and no Console deployment was created
        assertTrue(ResourceUtils.listKubeResourcesByPrefix(Deployment.class, tcc.namespace(),
                ConsoleUtils.getConsoleDeploymentName(consoleName)).isEmpty());

        var operatorLog = WatchedNamespacesUtils.getOperatorPodLog(Constants.CO_NAMESPACE,
                consoleOperatorSetup.getDeploymentName());
        assertTrue(operatorLog.contains("watching namespaces [" + Constants.CO_NAMESPACE + "]"),
                () -> "Operator log does not report the watched namespaces: " + operatorLog);
    }

    @Test
    @Tag("env:" + InstallConfig.WATCH_NAMESPACES_ENV + ":" + Constants.CO_NAMESPACE)
    @Tag(NO_DEFAULT_CONSOLE_TAG)
    void testPerControllerNamespacesTakePrecedence() {
        var consoleName = tcc.consoleInstanceName();

        // the per-controller setting is not a compile-time constant, so set it directly
        consoleOperatorSetup.editEnv(env -> {
            var newEnv = new ArrayList<>(env);
            newEnv.removeIf(e -> e.getName().equals(PER_CONTROLLER_NAMESPACES_ENV));
            newEnv.add(new EnvVar(PER_CONTROLLER_NAMESPACES_ENV, tcc.namespace(), null));
            return newEnv;
        });
        appliedEnvNames = new HashSet<>(appliedEnvNames);
        appliedEnvNames.add(PER_CONTROLLER_NAMESPACES_ENV);

        ConsoleInstanceSetup.setupIfNeeded(ConsoleInstanceSetup.getDefaultConsoleInstance(
                tcc.namespace(), consoleName, tcc.kafkaName(), tcc.kafkaUserName()).build());

        // the per-controller list wins, so the Console in tcc.namespace() reconciles
        Wait.until("Console is reconciled by the per-controller setting", 1000, 30000, () -> {
            var ready = WatchedNamespacesUtils.getReadyCondition(tcc.namespace(), consoleName);
            return ready != null && "True".equals(ready.getStatus());
        });

        var operatorLog = WatchedNamespacesUtils.getOperatorPodLog(Constants.CO_NAMESPACE,
                consoleOperatorSetup.getDeploymentName());
        assertTrue(operatorLog.contains("watching namespaces [" + tcc.namespace() + "]"),
                () -> "Operator log does not report the per-controller namespaces: " + operatorLog);
    }

    void assertKafkaListContains(String value) {
        PwUtils.waitForLocatorCount(tcc, 1, KafkaDashboardPageSelectors.KDPS_KAFKA_CLUSTER_LIST_ITEMS, false);
        PwUtils.waitForContainsText(tcc, KafkaDashboardPageSelectors.KDPS_KAFKA_CLUSTER_LIST_ITEMS, value, false);
    }

    @BeforeAll
    void testClassSetup() {
        tcc = getTestCaseConfig();
        NamespaceUtils.prepareNamespace(tcc.namespace());
        KafkaSetup.setupDefaultKafkaIfNeeded(tcc.namespace(), tcc.kafkaName());
    }

    @BeforeEach
    void testCaseSetup(TestInfo testInfo) {
        var setEnvs = testInfo.getTags()
                .stream()
                .filter(tag -> tag.startsWith("env:"))
                .map(tag -> tag.substring("env:".length()).split(":"))
                .collect(Collectors.toMap(e -> e[0], e -> e[1]));
        var unsetEnvs = testInfo.getTags()
                .stream()
                .filter(tag -> tag.startsWith(UNSET_ENV_TAG))
                .map(tag -> tag.substring(UNSET_ENV_TAG.length()))
                .collect(Collectors.toSet());
        var tags = testInfo.getTags();

        // editEnv will wait until the operator deployment is ready with the variable changes
        LOGGER.info("Setting envs on Console operator: {}, removing: {}", setEnvs, unsetEnvs);
        consoleOperatorSetup.editEnv(env -> {
            var newEnv = new ArrayList<>(env);
            // env vars applied or removed by a previous test are reset first
            newEnv.removeIf(e -> appliedEnvNames.contains(e.getName())
                    || setEnvs.containsKey(e.getName())
                    || unsetEnvs.contains(e.getName()));
            setEnvs.forEach((k, v) -> newEnv.add(new EnvVar(k, v, null)));

            // restore the all-namespaces default after a previous test replaced or removed it
            if (!setEnvs.containsKey(InstallConfig.WATCH_NAMESPACES_ENV)
                    && !unsetEnvs.contains(InstallConfig.WATCH_NAMESPACES_ENV)
                    && appliedEnvNames.contains(InstallConfig.WATCH_NAMESPACES_ENV)) {
                newEnv.add(new EnvVar(InstallConfig.WATCH_NAMESPACES_ENV, InstallConfig.ALL_NAMESPACES, null));
            }

            return newEnv;
        });
        appliedEnvNames = new HashSet<>(setEnvs.keySet());
        appliedEnvNames.addAll(unsetEnvs);

        if (!tags.contains(NO_DEFAULT_CONSOLE_TAG)) {
            this.console = ConsoleInstanceSetup.getDefaultConsoleInstance(
                    tcc.namespace(),
                    tcc.consoleInstanceName(),
                    tcc.kafkaName(),
                    tcc.kafkaUserName()).build();

            ConsoleInstanceSetup.setupIfNeeded(console);
        }
    }

    /**
     * Deletes the Consoles while the operator runs, so that it removes the ClusterRoleBindings
     * created for them before their finalizer. Removing the finalizer first would leave those
     * bindings behind for the next test. A Console outside the watched namespaces keeps its
     * finalizer until the next audit run, so finalizers left after the wait are removed by hand.
     */
    @AfterEach
    void testCaseTeardown() {
        var consoles = ResourceUtils.getKubeResourceClient(Console.class).inNamespace(tcc.namespace());
        consoles.delete();

        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline && !consoles.list().getItems().isEmpty()) {
            Utils.sleepWait(2000);
        }

        WatchedNamespacesUtils.removeConsoleInstancesFinalizersWithoutWait(tcc.namespace());
    }

    @AfterAll
    void testClassTeardown() {
        tcc.playwright().close();
    }
}

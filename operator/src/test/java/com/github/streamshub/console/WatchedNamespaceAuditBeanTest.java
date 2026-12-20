package com.github.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.fabric8.kubernetes.api.model.DefaultKubernetesResourceList;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.StatusBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingListBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBuilder;
import io.fabric8.kubernetes.api.model.rbac.PolicyRuleBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBinding;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingList;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingListBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.AnyNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NamespaceableResource;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.kubernetes.client.dsl.base.PatchContext;
import io.fabric8.kubernetes.client.dsl.base.PatchType;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.RegisteredController;
import io.javaoperatorsdk.operator.api.config.ConfigurationService;
import io.javaoperatorsdk.operator.api.config.LeaderElectionConfiguration;
import io.javaoperatorsdk.operator.api.config.informer.InformerConfiguration;
import io.quarkus.runtime.StartupEvent;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.ConsoleBuilder;
import com.github.streamshub.console.dependents.ConsoleResource;

class WatchedNamespaceAuditBeanTest {

    private static final String WATCHED_NS = "watched";
    private static final String UNWATCHED_NS = "other";
    private static final String FINALIZER = "consoles.console.streamshub.github.com/finalizer";
    private static final String OTHER_FINALIZER = "example.com/keep-me";

    Logger logger;
    Operator operator;
    ConfigurationService configurationService;
    LeaderConfigurationFactory leaderConfiguration;
    KubernetesClient client;

    WatchedNamespaceAudit audit;

    Console consoleA;
    Console consoleB;

    AnyNamespaceOperation<Console, KubernetesResourceList<Console>, Resource<Console>> consoleQuery;
    NamespaceableResource<Console> consoleResourceA;
    InformerConfiguration<Console> informerConfig;
    NonNamespaceOperation<ClusterRoleBinding, ?, Resource<ClusterRoleBinding>> crbOp;
    NonNamespaceOperation<ClusterRole, ?, Resource<ClusterRole>> clusterRoleOp;
    MixedOperation<Console, ?, Resource<Console>> consoleOp;
    AnyNamespaceOperation<RoleBinding, RoleBindingList, Resource<RoleBinding>> roleBindingsQuery;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setup() {
        logger = mock(Logger.class);
        client = mock(KubernetesClient.class, RETURNS_DEEP_STUBS);
        operator = mock(Operator.class);
        configurationService = mock(ConfigurationService.class);
        leaderConfiguration = mock(LeaderConfigurationFactory.class);
        when(operator.getConfigurationService()).thenReturn(configurationService);
        // leader election off unless a test turns it on
        when(configurationService.getLeaderElectionConfiguration()).thenReturn(Optional.empty());

        consoleA = console("console-a");
        consoleB = console("console-b");

        var controller = mock(RegisteredController.class, RETURNS_DEEP_STUBS);
        var configuration = controller.getConfiguration();
        informerConfig = mock(InformerConfiguration.class);

        doReturn(informerConfig).when(configuration).getInformerConfig();
        doReturn(false).when(informerConfig).watchAllNamespaces();
        when(configuration.getName()).thenReturn("consolereconciler");
        when(configuration.getEffectiveNamespaces()).thenReturn(Set.of(WATCHED_NS));
        when(configuration.getFinalizerName()).thenReturn(FINALIZER);
        when(operator.getRegisteredControllers()).thenReturn(Set.of(controller));

        crbOp = mock(NonNamespaceOperation.class, RETURNS_DEEP_STUBS);
        clusterRoleOp = mock(NonNamespaceOperation.class, RETURNS_DEEP_STUBS);
        var rbac = client.rbac();
        doReturn(crbOp).when(rbac).clusterRoleBindings();
        doReturn(clusterRoleOp).when(rbac).clusterRoles();
        doReturn(crbOp).when(crbOp).withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER);
        doReturn(new ClusterRoleBindingListBuilder().build()).when(crbOp).list();
        var roleBindingsOp = mock(MixedOperation.class);
        roleBindingsQuery = mock(AnyNamespaceOperation.class);
        doReturn(roleBindingsOp).when(rbac).roleBindings();
        doReturn(roleBindingsQuery).when(roleBindingsOp).inAnyNamespace();
        doReturn(new RoleBindingListBuilder().build()).when(roleBindingsQuery).list();
        // roles not stubbed by a test are not found
        doReturn(mock(Resource.class)).when(clusterRoleOp).withName(anyString());

        consoleOp = mock(MixedOperation.class, RETURNS_DEEP_STUBS);
        consoleQuery = mock(AnyNamespaceOperation.class, RETURNS_DEEP_STUBS);
        doReturn(consoleOp).when(client).resources(Console.class);
        doReturn(consoleQuery).when(consoleOp).inAnyNamespace();
        doReturn(consoleQuery).when(consoleQuery).withLabelSelector("team=a");
        doReturn(consoleListOf(consoleA)).when(consoleQuery).list();

        consoleResourceA = mock(NamespaceableResource.class, RETURNS_DEEP_STUBS);
        doReturn(consoleResourceA).when(client).resource(consoleA);
        doAnswer(inv -> ((UnaryOperator<Console>) inv.getArgument(0)).apply(consoleA))
                .when(consoleResourceA).editStatus(any());

        audit = new WatchedNamespaceAudit();
        audit.interval = Duration.ofSeconds(1);
        audit.logger = logger;
        audit.operator = operator;
        audit.client = client;
        audit.leaderConfiguration = leaderConfiguration;
    }

    private void leaderElection(boolean leader) {
        when(configurationService.getLeaderElectionConfiguration())
                .thenReturn(Optional.of(new LeaderElectionConfiguration("lease")));
        when(leaderConfiguration.isLeader()).thenReturn(leader);
    }

    private void selector(String selector) {
        doReturn(selector).when(informerConfig).getLabelSelector();
    }

    private static Console console(String name) {
        return new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withNamespace(UNWATCHED_NS)
                        .withName(name)
                        .build())
                .build();
    }

    private static KubernetesResourceList<Console> consoleListOf(Console... consoles) {
        var list = new DefaultKubernetesResourceList<Console>();
        list.setItems(List.of(consoles));
        return list;
    }

    @Test
    void nonLeaderDoesNotAudit() {
        leaderElection(false);
        clearInvocations(client);

        audit.runSafely();

        verifyNoInteractions(client);
        verify(logger, never()).warnf(contains("outside the watched namespaces"), any(), any(), any(), any());
    }

    @Test
    void leaderAudits() {
        leaderElection(true);

        audit.runSafely();

        verify(consoleResourceA).editStatus(any());
    }

    @Test
    void auditsWhenLeaderElectionIsDisabled() {
        audit.runSafely();

        verify(consoleResourceA).editStatus(any());
        verifyNoInteractions(leaderConfiguration);
    }

    @Test
    void runSafelySwallowsAndLogs() {
        when(client.rbac()).thenThrow(new KubernetesClientException("mock forbidden",
                403, new StatusBuilder().withCode(403).build()));

        audit.runSafely();

        verify(logger).errorf(any(Throwable.class), contains("could NOT run"), any(Duration.class));
    }

    @Test
    void oneStatusFailureDoesNotStopOthers() {
        var consoleResourceB = mock(NamespaceableResource.class, RETURNS_DEEP_STUBS);
        doReturn(consoleResourceB).when(client).resource(consoleB);
        doThrow(new KubernetesClientException("mock forbidden",
                403, new StatusBuilder().withCode(403).build())).when(consoleResourceA).editStatus(any());
        doAnswer(inv -> ((UnaryOperator<Console>) inv.getArgument(0)).apply(consoleB))
                .when(consoleResourceB).editStatus(any());
        doReturn(consoleListOf(consoleA, consoleB)).when(consoleQuery).list();

        audit.runSafely();

        verify(consoleResourceA).editStatus(any());
        verify(consoleResourceB).editStatus(any());
        verify(logger).warnf(any(Throwable.class), contains("Unable to update the status"), any(String.class));
    }

    @Test
    void secondRunWithNoChangesLogsNothingAndWritesNothing() {
        audit.runSafely();
        clearInvocations(logger);

        audit.runSafely();

        verifyNoInteractions(logger);
        // only the first run wrote the status; the second run found nothing to change
        verify(consoleResourceA, times(1)).editStatus(any());
    }

    @Test
    void deletedConsoleLoggedOnceAtInfo() {
        audit.runSafely();

        doReturn(consoleListOf()).when(consoleQuery).list();

        audit.runSafely();
        verify(logger, times(1)).infof(contains("was deleted"), any(String.class));

        clearInvocations(logger);
        audit.runSafely();
        verifyNoInteractions(logger);
    }

    @Test
    void startupLogsWatchedNamespaces() {
        audit.logWatchedNamespaces(new StartupEvent());

        verify(logger).infof(WatchedNamespaceAudit.AUDIT_LOG_LINE, "consolereconciler", Set.of(WATCHED_NS));
    }

    @Test
    void startupWarnsWhenWatchingAllNamespaces() {
        doReturn(true).when(informerConfig).watchAllNamespaces();

        audit.logWatchedNamespaces(new StartupEvent());

        verify(logger).warnf(contains("CONSOLE_WATCH_NAMESPACES"), any(String.class));
    }

    @Test
    void auditDoesNotLogWatchedNamespaces() {
        audit.runSafely();

        verify(logger, never()).infof(eq(WatchedNamespaceAudit.AUDIT_LOG_LINE), any(), any());
    }

    @Test
    void allNamespacesListsNothingAndLogsNothing() {
        doReturn(true).when(informerConfig).watchAllNamespaces();
        clearInvocations(client);

        audit.runSafely();

        verifyNoInteractions(logger);
        verify(client, never()).resources(Console.class);
    }

    @Test
    void selectorIsPassedToConsoleList() {
        selector("team=a");
        audit.runSafely();

        verify(consoleQuery).withLabelSelector("team=a");
    }

    @Test
    void blankSelectorIsNotPassedToConsoleList() {
        clearInvocations(consoleQuery);

        selector("");
        audit.runSafely();

        verify(consoleQuery, never()).withLabelSelector(anyString());
    }

    @Test
    void consoleLeavingTheSelectorIsLoggedAtWarn() {
        selector("team=a");
        audit.runSafely();

        // gone from the selector-filtered list, but still present
        doReturn(consoleListOf()).when(consoleQuery).list();
        var getResource = mock(Resource.class);
        var namespaced = mock(NonNamespaceOperation.class);
        doReturn(namespaced).when(consoleOp).inNamespace(UNWATCHED_NS);
        doReturn(getResource).when(namespaced).withName("console-a");
        doReturn(consoleA).when(getResource).get();

        audit.runSafely();

        verify(logger).warnf(contains("no longer matches console.selector"), any(String.class));
        verify(logger, never()).infof(contains("was deleted"), any(String.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void differentControllerSelectorsStopTheAudit() {
        selector("team=a");
        var other = mock(RegisteredController.class, RETURNS_DEEP_STUBS);
        var otherInformer = mock(InformerConfiguration.class);
        var otherConfiguration = other.getConfiguration();
        doReturn(otherInformer).when(otherConfiguration).getInformerConfig();
        doReturn("team=b").when(otherInformer).getLabelSelector();
        var controllers = new LinkedHashSet<>(operator.getRegisteredControllers());
        controllers.add(other);
        when(operator.getRegisteredControllers()).thenReturn(controllers);

        audit.runSafely();

        verify(logger).errorf(any(Throwable.class), contains("could NOT run"), any(Duration.class));
        verify(consoleResourceA, never()).editStatus(any());
    }

    @Test
    void setBasedSelectorIsPassedUnchanged() {
        doReturn(consoleQuery).when(consoleQuery).withLabelSelector("team in (a,b)");
        selector("team in (a,b)");

        audit.runSafely();

        verify(consoleQuery).withLabelSelector("team in (a,b)");
    }

    @Test
    void deletedConsoleIsCleanedUp() {
        var deleted = deletedConsole(FINALIZER, OTHER_FINALIZER);
        var binding = labelledBinding("b-console", "other-console-a-console-clusterrole",
                "console-a-console-serviceaccount");
        var monitoring = labelledBinding("b-monitoring", "cluster-monitoring-view",
                "console-a-console-serviceaccount");
        stubBindings(binding, monitoring);
        doReturn(consoleListOf(deleted)).when(consoleQuery).list();

        var ourRole = role("other-console-a-console-clusterrole", true);
        var builtInRole = role("cluster-monitoring-view", false);
        var bindingResource = resourceFor(binding);
        var monitoringResource = resourceFor(monitoring);
        var ourRoleResource = resourceFor(ourRole);
        var builtInRoleResource = resourceFor(builtInRole);
        var deletedResource = resourceFor(deleted);

        audit.runSafely();

        verify(bindingResource).delete();
        verify(monitoringResource).delete();
        verify(ourRoleResource).delete();
        verify(builtInRoleResource, never()).delete();
        verify(deletedResource, never()).editStatus(any());
        verify(deletedResource).patch(argThat((PatchContext p) -> p.getPatchType() == PatchType.JSON),
                eq("[{\"op\":\"test\",\"path\":\"/metadata/finalizers/0\",\"value\":\"" + FINALIZER + "\"},"
                        + "{\"op\":\"remove\",\"path\":\"/metadata/finalizers/0\"}]"));
    }

    @Test
    void failedDeleteKeepsTheFinalizer() {
        var deleted = deletedConsole(FINALIZER);
        var binding = labelledBinding("b-console", "role-1", "console-a-console-serviceaccount");
        stubBindings(binding);
        doReturn(consoleListOf(deleted)).when(consoleQuery).list();
        var bindingResource = resourceFor(binding);
        var deletedResource = resourceFor(deleted);
        doThrow(new KubernetesClientException("mock forbidden", 403, new StatusBuilder().withCode(403).build()))
                .when(bindingResource).delete();

        audit.runSafely();

        verify(deletedResource, never()).patch(any(PatchContext.class), anyString());
        verify(logger).warnf(contains("Not all resources"), any(String.class), any(Duration.class));
    }

    @Test
    void failedFinalizerPatchIsRetried() {
        var deleted = deletedConsole(FINALIZER);
        stubBindings(labelledBinding("b-console", "role-1", "console-a-console-serviceaccount"));
        doReturn(consoleListOf(deleted)).when(consoleQuery).list();
        var deletedResource = resourceFor(deleted);
        // a failed JSON patch test, when the finalizer list changed since it was listed
        doThrow(new KubernetesClientException("mock test failed", 422, new StatusBuilder().withCode(422).build()))
                .doReturn(deleted)
                .when(deletedResource).patch(any(PatchContext.class), anyString());

        audit.runSafely();
        audit.runSafely();

        verify(deletedResource, times(2)).patch(any(PatchContext.class), anyString());
        verify(logger).warnf(any(Throwable.class), contains("Unable to remove the finalizer"), any(String.class),
                any(Duration.class));
    }

    @Test
    void deletedConsoleWithoutOurFinalizerIsLeftAlone() {
        var deleted = deletedConsole(OTHER_FINALIZER);
        var binding = labelledBinding("b-console", "role-1", "console-a-console-serviceaccount");
        stubBindings(binding);
        doReturn(consoleListOf(deleted)).when(consoleQuery).list();
        var bindingResource = resourceFor(binding);
        var deletedResource = resourceFor(deleted);

        audit.runSafely();

        verify(bindingResource, never()).delete();
        verify(deletedResource, never()).patch(any(PatchContext.class), anyString());
    }

    @Test
    void roleStillBoundByRoleBindingIsKept() {
        var deleted = deletedConsole(FINALIZER);
        var binding = labelledBinding("b-console", "other-console-a-console-clusterrole",
                "console-a-console-serviceaccount");
        stubBindings(binding);
        doReturn(consoleListOf(deleted)).when(consoleQuery).list();
        doReturn(new RoleBindingListBuilder()
                .addToItems(new RoleBindingBuilder()
                        .withNewMetadata().withNamespace("elsewhere").withName("by-hand").endMetadata()
                        .withNewRoleRef("rbac.authorization.k8s.io", "ClusterRole", "other-console-a-console-clusterrole")
                        .build())
                .build())
            .when(roleBindingsQuery).list();

        var ourRole = role("other-console-a-console-clusterrole", true);
        var ourRoleResource = resourceFor(ourRole);
        var deletedResource = resourceFor(deleted);
        resourceFor(binding);

        audit.runSafely();

        verify(ourRoleResource, never()).delete();
        verify(deletedResource).patch(any(PatchContext.class), anyString());
    }

    @Test
    void unwatchedPrometheusRoleIsRestrictedToCurrentRules() {
        var role = prometheusRole("other-console-a-prometheus-clusterrole", true, "nodes/proxy");
        stubBindings(labelledBinding("b-prometheus", name(role), "console-a-prometheus-serviceaccount"));
        var byName = roleByName(role);

        audit.runSafely();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<UnaryOperator<ClusterRole>> edit = ArgumentCaptor.forClass(UnaryOperator.class);
        verify(byName).edit(edit.capture());
        assertEquals(WatchedNamespaceAudit.PROMETHEUS_RULES, edit.getValue().apply(role).getRules());
        assertEquals(name(role), edit.getValue().apply(role).getMetadata().getName());
    }

    @Test
    void bindingWithNullSubjectsDoesNotStopTheAudit() {
        var nullSubjects = labelledBinding("b-null", "role-1", "unused");
        nullSubjects.setSubjects(null);
        var role = prometheusRole("other-console-a-prometheus-clusterrole", true, "nodes/proxy");
        stubBindings(nullSubjects,
                labelledBinding("b-prometheus", name(role), "console-a-prometheus-serviceaccount"));
        var byName = roleByName(role);

        audit.runSafely();

        verify(logger, never()).errorf(any(Throwable.class), contains("could NOT run"), any(Duration.class));
        verify(byName).edit(any(UnaryOperator.class));
        verify(consoleResourceA).editStatus(any());
    }

    @Test
    void currentOrUnlabelledPrometheusRoleIsNotChanged() {
        var current = new ClusterRoleBuilder(prometheusRole("current-role", true))
                .withRules(WatchedNamespaceAudit.PROMETHEUS_RULES)
                .build();
        var unlabelled = prometheusRole("unlabelled-role", false, "nodes/proxy");
        stubBindings(
                labelledBinding("b-current", name(current), "console-a-prometheus-serviceaccount"),
                labelledBinding("b-unlabelled", name(unlabelled), "console-b-prometheus-serviceaccount"));
        var currentByName = roleByName(current);
        var unlabelledByName = roleByName(unlabelled);

        audit.runSafely();

        verify(currentByName, never()).edit(any(UnaryOperator.class));
        verify(unlabelledByName, never()).edit(any(UnaryOperator.class));
    }

    @Test
    void orphanedPrometheusRoleIsNotChangedWhenSelectorSet() {
        // with a selector set, a binding without an audited Console may belong to another instance
        selector("team=a");
        doReturn(consoleListOf()).when(consoleQuery).list();
        var role = prometheusRole("orphan-role", true, "nodes/proxy");
        stubBindings(labelledBinding("b-orphan", name(role), "gone-prometheus-serviceaccount"));
        var byName = roleByName(role);

        audit.runSafely();

        verify(byName, never()).edit(any(UnaryOperator.class));
    }

    @Test
    void failedPrometheusRoleUpdateDoesNotStopTheAudit() {
        var role = prometheusRole("other-console-a-prometheus-clusterrole", true, "nodes/proxy");
        stubBindings(labelledBinding("b-prometheus", name(role), "console-a-prometheus-serviceaccount"));
        var byName = roleByName(role);
        doThrow(new KubernetesClientException("mock forbidden", 403, new StatusBuilder().withCode(403).build()))
                .when(byName).edit(any(UnaryOperator.class));

        audit.runSafely();

        verify(logger).warnf(any(Throwable.class), contains("Unable to update the rules"), any(String.class),
                any(Duration.class));
        verify(consoleResourceA).editStatus(any());
    }

    private static String name(HasMetadata resource) {
        return resource.getMetadata().getName();
    }

    private static ClusterRole prometheusRole(String name, boolean createdByOperator, String... extraResources) {
        var resources = new ArrayList<>(List.of("nodes", "nodes/metrics", "pods"));
        resources.addAll(List.of(extraResources));

        return new ClusterRoleBuilder(role(name, createdByOperator))
                .withRules(new PolicyRuleBuilder()
                        .withApiGroups("")
                        .withResources(resources)
                        .withVerbs("get", "list", "watch")
                        .build())
                .build();
    }

    @SuppressWarnings("unchecked")
    private Resource<ClusterRole> roleByName(ClusterRole role) {
        var byName = (Resource<ClusterRole>) mock(Resource.class);
        doReturn(byName).when(clusterRoleOp).withName(role.getMetadata().getName());
        doReturn(role).when(byName).get();
        return byName;
    }

    private static Console deletedConsole(String... finalizers) {
        return new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withNamespace(UNWATCHED_NS)
                        .withName("console-a")
                        .withResourceVersion("7")
                        .withDeletionTimestamp("2026-12-18T00:00:00Z")
                        .withFinalizers(finalizers)
                        .build())
                .build();
    }

    private static ClusterRoleBinding labelledBinding(String name, String role, String serviceAccount) {
        return new ClusterRoleBindingBuilder()
                .withNewMetadata()
                    .withName(name)
                    .withLabels(ConsoleResource.MANAGEMENT_LABEL)
                .endMetadata()
                .withNewRoleRef("rbac.authorization.k8s.io", "ClusterRole", role)
                .addNewSubject()
                    .withKind("ServiceAccount")
                    .withNamespace(UNWATCHED_NS)
                    .withName(serviceAccount)
                .endSubject()
                .build();
    }

    private static ClusterRole role(String name, boolean createdByOperator) {
        var builder = new ClusterRoleBuilder().withNewMetadata().withName(name).endMetadata();

        if (createdByOperator) {
            builder.editMetadata().withLabels(ConsoleResource.MANAGEMENT_LABEL).endMetadata();
        }

        return builder.build();
    }

    private void stubBindings(ClusterRoleBinding... bindings) {
        doReturn(new ClusterRoleBindingListBuilder().withItems(bindings).build()).when(crbOp).list();
    }

    @SuppressWarnings("unchecked")
    private <T extends HasMetadata> NamespaceableResource<T> resourceFor(T resource) {
        var namespaceable = (NamespaceableResource<T>) mock(NamespaceableResource.class);
        doReturn(namespaceable).when(client).resource(resource);

        if (resource instanceof ClusterRole role) {
            var byName = mock(Resource.class);
            doReturn(byName).when(clusterRoleOp).withName(role.getMetadata().getName());
            doReturn(role).when(byName).get();
        }

        return namespaceable;
    }
}

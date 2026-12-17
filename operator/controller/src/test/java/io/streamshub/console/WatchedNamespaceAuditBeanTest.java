package io.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.DefaultKubernetesResourceList;
import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.StatusBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingListBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.AnyNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NamespaceableResource;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.javaoperatorsdk.operator.Operator;
import io.javaoperatorsdk.operator.RegisteredController;
import io.javaoperatorsdk.operator.api.config.informer.InformerConfiguration;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.ConsoleBuilder;
import io.streamshub.console.dependents.ConsoleResource;

class WatchedNamespaceAuditBeanTest {

    private static final String WATCHED_NS = "watched";
    private static final String UNWATCHED_NS = "other";

    Logger logger;
    Operator operator;
    KubernetesClient client;

    WatchedNamespaceAudit audit;

    Console consoleA;
    Console consoleB;

    AnyNamespaceOperation<Console, KubernetesResourceList<Console>, Resource<Console>> consoleQuery;
    NamespaceableResource<Console> consoleResourceA;
    InformerConfiguration<Console> informerConfig;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setup() {
        logger = mock(Logger.class);
        client = mock(KubernetesClient.class, RETURNS_DEEP_STUBS);
        operator = mock(Operator.class);

        consoleA = console("console-a");
        consoleB = console("console-b");

        var controller = mock(RegisteredController.class, RETURNS_DEEP_STUBS);
        var configuration = controller.getConfiguration();
        informerConfig = mock(InformerConfiguration.class);

        doReturn(informerConfig).when(configuration).getInformerConfig();
        doReturn(false).when(informerConfig).watchAllNamespaces();
        when(configuration.getName()).thenReturn("consolereconciler");
        when(configuration.getEffectiveNamespaces()).thenReturn(Set.of(WATCHED_NS));
        when(operator.getRegisteredControllers()).thenReturn(Set.of(controller));

        var crbOp = mock(NonNamespaceOperation.class, RETURNS_DEEP_STUBS);
        var rbac = client.rbac();
        doReturn(crbOp).when(rbac).clusterRoleBindings();
        doReturn(crbOp).when(crbOp).withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER);
        doReturn(new ClusterRoleBindingListBuilder().build()).when(crbOp).list();

        var mixedOp = mock(MixedOperation.class, RETURNS_DEEP_STUBS);
        consoleQuery = mock(AnyNamespaceOperation.class, RETURNS_DEEP_STUBS);
        doReturn(mixedOp).when(client).resources(Console.class);
        doReturn(consoleQuery).when(mixedOp).inAnyNamespace();
        doReturn(consoleQuery).when(consoleQuery).withLabelSelector("team=a");
        doReturn(consoleListOf(consoleA)).when(consoleQuery).list();

        consoleResourceA = mock(NamespaceableResource.class, RETURNS_DEEP_STUBS);
        doReturn(consoleResourceA).when(client).resource(consoleA);
        doAnswer(inv -> ((UnaryOperator<Console>) inv.getArgument(0)).apply(consoleA))
                .when(consoleResourceA).editStatus(any());

        audit = new WatchedNamespaceAudit();
        audit.interval = Duration.ofSeconds(1);
        audit.selector = Optional.empty();
        audit.logger = logger;
        audit.operator = operator;
        audit.client = client;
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
    void runSafelySwallowsAndLogs() {
        when(client.rbac()).thenThrow(new KubernetesClientException("mock forbidden",
                403, new StatusBuilder().withCode(403).build()));

        audit.runSafely();

        assertFalse(audit.firstRun);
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
    void resolvedFindingLoggedOnceAtInfo() {
        audit.runSafely();

        doReturn(consoleListOf()).when(consoleQuery).list();

        audit.runSafely();
        verify(logger, times(1)).infof(contains("no longer outside the watched namespaces"), any(String.class));

        clearInvocations(logger);
        audit.runSafely();
        verifyNoInteractions(logger);
    }

    @Test
    void allNamespacesWarnsOnceAndListsNothing() {
        doReturn(true).when(informerConfig).watchAllNamespaces();
        clearInvocations(client);

        audit.runSafely();
        audit.runSafely();

        verify(logger, times(1)).warnf(contains("CONSOLE_WATCH_NAMESPACES"), any(String.class));
        verify(client, never()).resources(Console.class);
    }

    @Test
    void selectorIsPassedToConsoleList() {
        audit.selector = Optional.of("team=a");
        audit.runSafely();

        verify(consoleQuery).withLabelSelector("team=a");
    }

    @Test
    void blankSelectorIsNotPassedToConsoleList() {
        clearInvocations(consoleQuery);

        audit.selector = Optional.of("");
        audit.runSafely();

        verify(consoleQuery, never()).withLabelSelector(anyString());
    }
}

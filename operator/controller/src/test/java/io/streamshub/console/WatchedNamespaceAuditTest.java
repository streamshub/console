package io.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleRefBuilder;
import io.fabric8.kubernetes.api.model.rbac.Subject;
import io.fabric8.kubernetes.api.model.rbac.SubjectBuilder;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.ConsoleBuilder;
import io.streamshub.console.api.v1alpha1.status.Condition;
import io.streamshub.console.api.v1alpha1.status.ConditionBuilder;
import io.streamshub.console.api.v1alpha1.status.ConsoleStatusBuilder;

class WatchedNamespaceAuditTest {

    private static final String REMEDY = "Add the namespace to CONSOLE_WATCH_NAMESPACES to manage it again. "
            + "To remove it, delete the Console, then temporarily add the namespace so the operator can clean up.";

    private static Console console(String namespace, String name) {
        return new ConsoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withNamespace(namespace)
                        .withName(name)
                        .build())
                .build();
    }

    private static ClusterRoleBinding binding(String name, Subject... subjects) {
        return new ClusterRoleBindingBuilder()
                .withMetadata(new ObjectMetaBuilder().withName(name).build())
                .withRoleRef(new RoleRefBuilder()
                        .withApiGroup("rbac.authorization.k8s.io")
                        .withKind("ClusterRole")
                        .withName(name + "-role")
                        .build())
                .withSubjects(List.of(subjects))
                .build();
    }

    private static Subject serviceAccount(String namespace, String name) {
        return new SubjectBuilder()
                .withKind("ServiceAccount")
                .withApiGroup("")
                .withNamespace(namespace)
                .withName(name)
                .build();
    }

    private static Subject group(String name) {
        return new SubjectBuilder()
                .withKind("Group")
                .withApiGroup("rbac.authorization.k8s.io")
                .withName(name)
                .build();
    }

    @Test
    void unwatchedBindingMatchesOnSubjectNotName() {
        // The name suggests the binding belongs to a Console in "a-b", but the
        // subject namespace "a" is what decides, and it is not watched
        var binding = binding("a-b-c1-console-clusterrolebinding",
                serviceAccount("a", "c1-console-serviceaccount"));

        assertEquals(List.of(binding),
                WatchedNamespaceAudit.unwatchedBindings(List.of(binding), Set.of("a-b")));
        assertTrue(WatchedNamespaceAudit.unwatchedBindings(List.of(binding), Set.of("a", "a-b")).isEmpty());
    }

    @Test
    void nonServiceAccountSubjectsIgnored() {
        var groupBinding = binding("group-binding", group("admins"));
        var saBinding = binding("sa-binding", serviceAccount("unwatched", "c1-console-serviceaccount"));

        var result = WatchedNamespaceAudit.unwatchedBindings(List.of(groupBinding, saBinding), Set.of("watched"));

        assertEquals(List.of(saBinding), result);
    }

    @Test
    void bindingsForUsesExactServiceAccountNames() {
        var console = console("x", "a");
        var matching = binding("x-a-console-clusterrolebinding",
                serviceAccount("x", "a-console-serviceaccount"));
        var otherConsole = binding("x-a-b-console-clusterrolebinding",
                serviceAccount("x", "a-b-console-serviceaccount"));
        var prometheus = binding("x-a-prometheus-clusterrolebinding",
                serviceAccount("x", "a-prometheus-serviceaccount"));
        var otherNamespace = binding("x-a-console-clusterrolebinding",
                serviceAccount("y", "a-console-serviceaccount"));

        var result = WatchedNamespaceAudit.bindingsFor(console,
                List.of(matching, otherConsole, prometheus, otherNamespace));

        assertEquals(Set.of(matching, prometheus), Set.copyOf(result));
    }

    @Test
    void bindingsToReportHidesOrphansWhenSelectorSet() {
        var orphan = binding("y-c1-console-clusterrolebinding",
                serviceAccount("y", "c1-console-serviceaccount"));
        var attributed = binding("x-a-console-clusterrolebinding",
                serviceAccount("x", "a-console-serviceaccount"));
        var audited = List.of(console("x", "a"));

        assertEquals(List.of(orphan, attributed),
                WatchedNamespaceAudit.bindingsToReport(List.of(orphan, attributed), audited, false));
        assertEquals(List.of(attributed),
                WatchedNamespaceAudit.bindingsToReport(List.of(orphan, attributed), audited, true));
    }

    @Test
    void messageWithoutBindings() {
        var console = console("tenant-a", "c1");

        assertEquals("Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY,
                WatchedNamespaceAudit.message(console, List.of()));
    }

    @Test
    void messageNamesBindingsSorted() {
        var console = console("tenant-a", "c1");
        var prometheus = binding("tenant-a-c1-prometheus-clusterrolebinding",
                serviceAccount("tenant-a", "c1-prometheus-serviceaccount"));
        var consoleBinding = binding("tenant-a-c1-console-clusterrolebinding",
                serviceAccount("tenant-a", "c1-console-serviceaccount"));

        assertEquals("Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. Resources previously created for it remain, including ClusterRoleBindings "
                + "tenant-a-c1-console-clusterrolebinding, tenant-a-c1-prometheus-clusterrolebinding. "
                + REMEDY,
                WatchedNamespaceAudit.message(console, List.of(prometheus, consoleBinding)));
    }

    @Test
    void needsUpdateFalseWhenIdentical() {
        var message = "Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY;
        var status = new ConsoleStatusBuilder()
                .withConditions(new ConditionBuilder()
                        .withType(Condition.Types.READY)
                        .withStatus("False")
                        .withReason(Condition.Reasons.NAMESPACE_NOT_WATCHED)
                        .withMessage(message)
                        .withLastTransitionTime("2026-12-17T00:00:00Z")
                        .build())
                .build();

        assertFalse(WatchedNamespaceAudit.needsUpdate(status, message));
        // needsUpdate must not mutate the status it inspects
        assertEquals(1, status.getConditions().size());
    }

    @Test
    void needsUpdateTrueWhenStatusNull() {
        assertTrue(WatchedNamespaceAudit.needsUpdate(null, "any message"));
    }

    @Test
    void applyNotWatchedOnConsoleWithoutStatus() {
        var consoleA = console("tenant-a", "c1");
        String message = "Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY;

        WatchedNamespaceAudit.applyNotWatched(consoleA, message);

        var status = consoleA.getStatus();
        assertEquals(1, status.getConditions().size());
        var ready = status.getCondition(Condition.Types.READY);
        assertEquals("False", ready.getStatus());
        assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
        assertEquals(message, ready.getMessage());
        assertTrue(ready.isActive());
    }

    @Test
    void applyNotWatchedKeepsTransitionTimeOnMessageChange() {
        var consoleA = console("tenant-a", "c1");
        consoleA.setStatus(new ConsoleStatusBuilder()
                .withConditions(new ConditionBuilder()
                        .withType(Condition.Types.READY)
                        .withStatus("False")
                        .withReason(Condition.Reasons.NAMESPACE_NOT_WATCHED)
                        .withMessage("old message")
                        .withLastTransitionTime("2026-12-17T00:00:00Z")
                        .build())
                .build());
        String newMessage = "Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY;

        WatchedNamespaceAudit.applyNotWatched(consoleA, newMessage);

        var status = consoleA.getStatus();
        assertEquals(1, status.getConditions().size());
        var ready = status.getCondition(Condition.Types.READY);
        assertEquals("False", ready.getStatus());
        assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
        assertEquals(newMessage, ready.getMessage());
        assertEquals("2026-12-17T00:00:00Z", ready.getLastTransitionTime());
    }

    @Test
    void applyNotWatchedReplacesReadyTrue() {
        var consoleA = console("tenant-a", "c1");
        consoleA.setStatus(new ConsoleStatusBuilder()
                .withConditions(new ConditionBuilder()
                        .withType(Condition.Types.READY)
                        .withStatus("True")
                        .withReason(null)
                        .withMessage("All resources ready")
                        .withLastTransitionTime("2026-12-01T00:00:00Z")
                        .build())
                .build());
        String message = "Namespace tenant-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY;

        WatchedNamespaceAudit.applyNotWatched(consoleA, message);

        var status = consoleA.getStatus();
        assertEquals(1, status.getConditions().size());
        var ready = status.getCondition(Condition.Types.READY);
        assertEquals("False", ready.getStatus());
        assertEquals(Condition.Reasons.NAMESPACE_NOT_WATCHED, ready.getReason());
        assertEquals(message, ready.getMessage());
        assertTrue(ready.isActive());
        assertFalse("2026-12-01T00:00:00Z".equals(ready.getLastTransitionTime()));
    }

    @Test
    void diffFindingsFirstRunReportsEverything() {
        var diff = WatchedNamespaceAudit.diffFindings(Set.of(), Set.of("a", "b"));

        assertEquals(Set.of("a", "b"), diff.added());
        assertTrue(diff.resolved().isEmpty());
    }

    @Test
    void diffFindingsUnchangedReportsNothing() {
        var diff = WatchedNamespaceAudit.diffFindings(Set.of("a", "b"), Set.of("a", "b"));

        assertTrue(diff.added().isEmpty());
        assertTrue(diff.resolved().isEmpty());
    }

    @Test
    void diffFindingsReportsAddedAndResolved() {
        var diff = WatchedNamespaceAudit.diffFindings(Set.of("a", "b"), Set.of("b", "c"));

        assertEquals(Set.of("c"), diff.added());
        assertEquals(Set.of("a"), diff.resolved());
    }
}

package com.github.streamshub.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBuilder;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleRefBuilder;
import io.fabric8.kubernetes.api.model.rbac.Subject;
import io.fabric8.kubernetes.api.model.rbac.SubjectBuilder;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.ConsoleBuilder;
import com.github.streamshub.console.api.v1alpha1.status.Condition;
import com.github.streamshub.console.api.v1alpha1.status.ConditionBuilder;
import com.github.streamshub.console.api.v1alpha1.status.ConsoleStatusBuilder;
import com.github.streamshub.console.dependents.ConsoleResource;

class WatchedNamespaceAuditTest {

    private static final String REMEDY = "Add the namespace to CONSOLE_WATCH_NAMESPACES to manage it again. "
            + "To remove it, delete the Console and the operator removes the resources created for it.";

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
        var console = console("team-a", "c1");

        assertEquals("Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. No resources were created for it. " + REMEDY,
                WatchedNamespaceAudit.message(console, List.of()));
    }

    @Test
    void messageNamesBindingsSorted() {
        var console = console("team-a", "c1");
        var prometheus = binding("team-a-c1-prometheus-clusterrolebinding",
                serviceAccount("team-a", "c1-prometheus-serviceaccount"));
        var consoleBinding = binding("team-a-c1-console-clusterrolebinding",
                serviceAccount("team-a", "c1-console-serviceaccount"));

        assertEquals("Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
                + "reconciled. Resources previously created for it remain, including ClusterRoleBindings "
                + "team-a-c1-console-clusterrolebinding, team-a-c1-prometheus-clusterrolebinding. "
                + REMEDY,
                WatchedNamespaceAudit.message(console, List.of(prometheus, consoleBinding)));
    }

    @Test
    void needsUpdateFalseWhenIdentical() {
        var message = "Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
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
        var consoleA = console("team-a", "c1");
        String message = "Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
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
        var consoleA = console("team-a", "c1");
        consoleA.setStatus(new ConsoleStatusBuilder()
                .withConditions(new ConditionBuilder()
                        .withType(Condition.Types.READY)
                        .withStatus("False")
                        .withReason(Condition.Reasons.NAMESPACE_NOT_WATCHED)
                        .withMessage("old message")
                        .withLastTransitionTime("2026-12-17T00:00:00Z")
                        .build())
                .build());
        String newMessage = "Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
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
        var consoleA = console("team-a", "c1");
        consoleA.setStatus(new ConsoleStatusBuilder()
                .withConditions(new ConditionBuilder()
                        .withType(Condition.Types.READY)
                        .withStatus("True")
                        .withReason(null)
                        .withMessage("All resources ready")
                        .withLastTransitionTime("2026-12-01T00:00:00Z")
                        .build())
                .build());
        String message = "Namespace team-a is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer "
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

    private static ClusterRoleBinding labelled(ClusterRoleBinding binding) {
        binding.getMetadata().setLabels(ConsoleResource.MANAGEMENT_LABEL);
        return binding;
    }

    private static ClusterRoleBinding labelled(String name, String role, Subject... subjects) {
        var binding = labelled(binding(name, subjects));
        binding.getRoleRef().setName(role);
        return binding;
    }

    @Test
    void deletableBindingsMatchOnSubjectsNotNames() {
        // "team/a-c1" and "team-a/c1" produce the same binding names. Only the subject
        // decides which Console a binding belongs to.
        var ofTeam = labelled(binding("team-a-c1-console-clusterrolebinding",
                serviceAccount("team", "a-c1-console-serviceaccount")));
        var ofTeamA = labelled(binding("team-a-c1-console-clusterrolebinding-other",
                serviceAccount("team-a", "c1-console-serviceaccount")));
        var all = List.of(ofTeam, ofTeamA);

        assertEquals(List.of(ofTeamA), WatchedNamespaceAudit.deletableBindings(console("team-a", "c1"), all));
        assertEquals(List.of(ofTeam), WatchedNamespaceAudit.deletableBindings(console("team", "a-c1"), all));
    }

    @Test
    void deletableBindingsIncludeBothServiceAccounts() {
        var consoleBinding = labelled(binding("b1", serviceAccount("team", "c1-console-serviceaccount")));
        var prometheusBinding = labelled(binding("b2", serviceAccount("team", "c1-prometheus-serviceaccount")));

        assertEquals(List.of(consoleBinding, prometheusBinding), WatchedNamespaceAudit.deletableBindings(
                console("team", "c1"), List.of(consoleBinding, prometheusBinding)));
    }

    @Test
    void deletableBindingsSkipMixedSubjects() {
        // an admin added a subject by hand: deleting the binding would revoke their grant too
        var mixed = labelled(binding("b1",
                serviceAccount("team", "c1-console-serviceaccount"),
                serviceAccount("monitoring", "scraper")));
        var withGroup = labelled(binding("b2",
                serviceAccount("team", "c1-console-serviceaccount"),
                group("team-admins")));

        assertTrue(WatchedNamespaceAudit.deletableBindings(console("team", "c1"), List.of(mixed, withGroup))
                .isEmpty());
    }

    @Test
    void deletableBindingsRequireTheOperatorLabel() {
        var unlabelled = binding("b1", serviceAccount("team", "c1-console-serviceaccount"));

        assertTrue(WatchedNamespaceAudit.deletableBindings(console("team", "c1"), List.of(unlabelled)).isEmpty());
    }

    @Test
    void deletableBindingsSkipBindingsWithoutSubjects() {
        var empty = labelled(binding("b1"));
        var nullSubjects = labelled(binding("b2"));
        nullSubjects.setSubjects(null);

        assertTrue(WatchedNamespaceAudit.deletableBindings(console("team", "c1"), List.of(empty, nullSubjects))
                .isEmpty());
    }

    @Test
    void candidateRolesSkipRolesStillReferenced() {
        var b1 = labelled("b1", "role-1", serviceAccount("team", "c1-console-serviceaccount"));
        var b2 = labelled("b2", "role-2", serviceAccount("team", "c1-prometheus-serviceaccount"));
        var other = binding("other", serviceAccount("elsewhere", "someone"));
        other.getRoleRef().setName("role-2");

        assertEquals(Set.of("role-1"),
                WatchedNamespaceAudit.candidateRoles(List.of(b1, b2), List.of(b1, b2, other), List.of()));
    }

    @Test
    void candidateRolesIncludeRolesOnlyTheDeletedBindingsUse() {
        var b1 = labelled("b1", "role-1", serviceAccount("team", "c1-console-serviceaccount"));
        var monitoring = labelled("b2", "cluster-monitoring-view",
                serviceAccount("team", "c1-console-serviceaccount"));

        // cluster-monitoring-view is a candidate here; createdByOperator keeps it
        assertEquals(Set.of("role-1", "cluster-monitoring-view"),
                WatchedNamespaceAudit.candidateRoles(List.of(b1, monitoring), List.of(b1, monitoring), List.of()));
    }

    @Test
    void candidateRolesSkipRolesReferencedByRoleBindings() {
        var b1 = labelled("b1", "role-1", serviceAccount("team", "c1-console-serviceaccount"));
        var b2 = labelled("b2", "role-2", serviceAccount("team", "c1-prometheus-serviceaccount"));
        var roleBinding = new RoleBindingBuilder()
                .withMetadata(new ObjectMetaBuilder().withNamespace("elsewhere").withName("rb").build())
                .withNewRoleRef("rbac.authorization.k8s.io", "ClusterRole", "role-2")
                .build();
        var namespacedRole = new RoleBindingBuilder()
                .withMetadata(new ObjectMetaBuilder().withNamespace("elsewhere").withName("rb-role").build())
                .withNewRoleRef("rbac.authorization.k8s.io", "Role", "role-1")
                .build();

        // a RoleBinding to a namespaced Role of the same name does not keep the ClusterRole
        assertEquals(Set.of("role-1"), WatchedNamespaceAudit.candidateRoles(List.of(b1, b2), List.of(b1, b2),
                List.of(roleBinding, namespacedRole)));
    }

    @Test
    void prometheusRolesOnlyForPrometheusServiceAccounts() {
        var prometheus = labelled("b1", "role-p", serviceAccount("team", "c1-prometheus-serviceaccount"));
        var console = labelled("b2", "role-c", serviceAccount("team", "c1-prometheus-console-serviceaccount"));
        var group = labelled("b3", "role-g", group("c1-prometheus-serviceaccount"));

        assertEquals(Set.of("role-p"), WatchedNamespaceAudit.prometheusRoles(List.of(prometheus, console, group)));
    }

    @Test
    void prometheusRulesMatchTheTemplate() {
        // the embedded Prometheus instance needs node and pod reads only
        var rules = WatchedNamespaceAudit.PROMETHEUS_RULES;

        assertEquals(1, rules.size());
        assertEquals(List.of("nodes", "nodes/metrics", "pods"), rules.get(0).getResources());
        assertEquals(List.of("get", "list", "watch"), rules.get(0).getVerbs());
    }

    @Test
    void createdByOperatorOnlyForLabelledRoles() {
        var builtIn = new ClusterRoleBuilder()
                .withMetadata(new ObjectMetaBuilder().withName("cluster-monitoring-view").build())
                .build();
        var ours = new ClusterRoleBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withName("team-c1-console-clusterrole")
                        .withLabels(ConsoleResource.MANAGEMENT_LABEL)
                        .build())
                .build();

        assertFalse(WatchedNamespaceAudit.createdByOperator(builtIn));
        assertTrue(WatchedNamespaceAudit.createdByOperator(ours));
    }

    @Test
    void finalizerRemovalPatchTestsAndRemovesOnlyOurFinalizer() {
        assertEquals("[{\"op\":\"test\",\"path\":\"/metadata/finalizers/1\",\"value\":\"ours/f\"},"
                + "{\"op\":\"remove\",\"path\":\"/metadata/finalizers/1\"}]",
                WatchedNamespaceAudit.finalizerRemovalPatch(List.of("other/f", "ours/f"), Set.of("ours/f")));
    }

    @Test
    void finalizerRemovalPatchRemovesFromTheEnd() {
        var patch = WatchedNamespaceAudit.finalizerRemovalPatch(List.of("ours/a", "other/f", "ours/b"),
                Set.of("ours/a", "ours/b"));

        assertEquals("[{\"op\":\"test\",\"path\":\"/metadata/finalizers/2\",\"value\":\"ours/b\"},"
                + "{\"op\":\"remove\",\"path\":\"/metadata/finalizers/2\"},"
                + "{\"op\":\"test\",\"path\":\"/metadata/finalizers/0\",\"value\":\"ours/a\"},"
                + "{\"op\":\"remove\",\"path\":\"/metadata/finalizers/0\"}]", patch);
    }
}

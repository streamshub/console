package io.streamshub.console;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.streamshub.console.api.v1alpha1.Console;
import io.streamshub.console.api.v1alpha1.status.Condition;
import io.streamshub.console.api.v1alpha1.status.ConsoleStatus;
import io.streamshub.console.dependents.ConsoleServiceAccount;
import io.streamshub.console.dependents.PrometheusServiceAccount;

/**
 * Reports {@link Console} resources and {@link ClusterRoleBinding} resources that belong to
 * namespaces outside the namespaces watched by the operator's controllers.
 */
class WatchedNamespaceAudit {

    /**
     * Bindings with any ServiceAccount subject in a namespace no controller watches.
     * Matched on the subject, never on the binding name, which is ambiguous.
     */
    static List<ClusterRoleBinding> unwatchedBindings(List<ClusterRoleBinding> all, Set<String> watched) {
        return all.stream()
                .filter(crb -> crb.getSubjects().stream()
                        .anyMatch(s -> "ServiceAccount".equals(s.getKind())
                                && s.getNamespace() != null
                                && !watched.contains(s.getNamespace())))
                .toList();
    }

    /**
     * Bindings whose subject is one of this Console's ServiceAccounts (exact names).
     */
    static List<ClusterRoleBinding> bindingsFor(Console console, List<ClusterRoleBinding> bindings) {
        var namespace = console.getMetadata().getNamespace();
        var serviceAccounts = Set.of(
                console.getMetadata().getName() + "-" + ConsoleServiceAccount.NAME,
                console.getMetadata().getName() + "-" + PrometheusServiceAccount.NAME);

        return bindings.stream()
                .filter(crb -> crb.getSubjects().stream()
                        .anyMatch(s -> namespace.equals(s.getNamespace())
                                && serviceAccounts.contains(s.getName())))
                .toList();
    }

    /**
     * Bindings to report: all of {@code unwatched} when no selector is set. With a selector
     * set, only bindings attributed to a Console this instance audits, because orphaned
     * bindings may belong to another operator instance.
     */
    static List<ClusterRoleBinding> bindingsToReport(List<ClusterRoleBinding> unwatched,
            List<Console> auditedConsoles, boolean selectorSet) {
        if (!selectorSet) {
            return unwatched;
        }

        return unwatched.stream()
                .filter(crb -> auditedConsoles.stream()
                        .anyMatch(console -> !bindingsFor(console, List.of(crb)).isEmpty()))
                .toList();
    }

    /**
     * Message written to the Console's Ready condition. State and remedy only.
     */
    static String message(Console console, List<ClusterRoleBinding> bindings) {
        var prefix = "Namespace %s is not in CONSOLE_WATCH_NAMESPACES, so this Console is no longer reconciled. "
                .formatted(console.getMetadata().getNamespace());
        var remedy = "Add the namespace to CONSOLE_WATCH_NAMESPACES to manage it again. To remove it, delete "
                + "the Console, then temporarily add the namespace so the operator can clean up.";

        if (bindings.isEmpty()) {
            return prefix + "No resources were created for it. " + remedy;
        }

        // sorted for a stable order, so the message does not flip between runs
        var names = bindings.stream()
                .map(crb -> crb.getMetadata().getName())
                .sorted()
                .collect(Collectors.joining(", "));

        return prefix + "Resources previously created for it remain, including ClusterRoleBindings "
                + names + ". " + remedy;
    }

    /**
     * Write only when status, reason or message differ, to avoid churn on every run.
     */
    static boolean needsUpdate(ConsoleStatus status, String message) {
        if (status == null || !status.hasCondition(Condition.Types.READY)) {
            return true;
        }

        var ready = status.getCondition(Condition.Types.READY);

        return !("False".equals(ready.getStatus())
                && Condition.Reasons.NAMESPACE_NOT_WATCHED.equals(ready.getReason())
                && message.equals(ready.getMessage()));
    }

    /**
     * Sets the Ready condition to False with reason NamespaceNotWatched. Updates the existing
     * condition in place, keeping lastTransitionTime unless the status actually changes,
     * the same way ConsoleReconciler.determineConditions does.
     */
    static void applyNotWatched(Console console, String message) {
        var ready = console.getOrCreateStatus().getCondition(Condition.Types.READY);

        if (!"False".equals(ready.getStatus())) {
            ready.setStatus("False");
            ready.setLastTransitionTime(Instant.now().toString());
        }

        ready.setReason(Condition.Reasons.NAMESPACE_NOT_WATCHED);
        ready.setMessage(message);
        ready.setActive(true);
    }

    record FindingsDiff(Set<String> added, Set<String> resolved) {
    }

    /**
     * Findings added since the last run and findings no longer present, so later runs
     * only log changes. Finding keys are "ClusterRoleBinding <name>" and
     * "Console <namespace>/<name>".
     */
    static FindingsDiff diffFindings(Set<String> reported, Set<String> current) {
        var added = current.stream()
                .filter(Predicate.not(reported::contains))
                .collect(Collectors.toSet());
        var resolved = reported.stream()
                .filter(Predicate.not(current::contains))
                .collect(Collectors.toSet());

        return new FindingsDiff(added, resolved);
    }
}

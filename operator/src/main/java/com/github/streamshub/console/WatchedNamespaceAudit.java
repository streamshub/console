package com.github.streamshub.console;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBuilder;
import io.fabric8.kubernetes.api.model.rbac.PolicyRule;
import io.fabric8.kubernetes.api.model.rbac.RoleBinding;
import io.fabric8.kubernetes.api.model.rbac.RoleRef;
import io.fabric8.kubernetes.api.model.rbac.Subject;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.base.PatchContext;
import io.fabric8.kubernetes.client.dsl.base.PatchType;
import io.fabric8.kubernetes.client.utils.KubernetesSerialization;
import io.javaoperatorsdk.operator.Operator;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import com.github.streamshub.console.api.v1alpha1.Console;
import com.github.streamshub.console.api.v1alpha1.status.Condition;
import com.github.streamshub.console.api.v1alpha1.status.ConsoleStatus;
import com.github.streamshub.console.dependents.ConsoleResource;
import com.github.streamshub.console.dependents.ConsoleServiceAccount;
import com.github.streamshub.console.dependents.PrometheusClusterRole;
import com.github.streamshub.console.dependents.PrometheusServiceAccount;

/**
 * Reports {@link Console} resources and {@link ClusterRoleBinding} resources that belong to
 * namespaces outside the namespaces watched by the operator's controllers.
 *
 * <p>The watched namespaces come from each controller's effective configuration, not from
 * re-reading {@code CONSOLE_WATCH_NAMESPACES}, so any controller-level override is reflected
 * in what this audit reports.</p>
 *
 * <p>When such a Console is deleted, the audit finishes its cleanup: it removes the
 * ClusterRoleBindings and ClusterRoles created for it and then the operator's finalizer.
 * The ClusterRoles of embedded Prometheus instances outside the watched namespaces are kept
 * at the rules the operator currently grants. These writes only ever act on Consoles matching
 * the controller's label selector ({@code console.selector}), so other operator instances'
 * Consoles are left alone when every instance sets one.</p>
 */
@ApplicationScoped
public class WatchedNamespaceAudit {

    static final String AUDIT_LOG_LINE = "Controller %s watching namespaces %s";
    private static final String CONSOLE_KEY = "Console ";
    private static final String BINDING_KEY = "ClusterRoleBinding ";

    /**
     * Rules the operator currently grants to the embedded Prometheus instance.
     */
    static final List<PolicyRule> PROMETHEUS_RULES = loadPrometheusRules();

    @ConfigProperty(name = "console.audit.interval", defaultValue = "10m")
    Duration interval;

    @Inject
    Logger logger;

    @Inject
    Operator operator;

    @Inject
    KubernetesClient client;

    @Inject
    LeaderConfigurationFactory leaderConfiguration;

    private Set<String> reported = Set.of();

    /**
     * Logs the namespaces each controller watches when the pod starts, rather than on the
     * first audit run, which is delayed.
     */
    void logWatchedNamespaces(@Observes StartupEvent event) {
        for (var controller : operator.getRegisteredControllers()) {
            var config = controller.getConfiguration();

            if (config.getInformerConfig().watchAllNamespaces()) {
                logger.warnf("Controller %s watches all namespaces. Consoles in every namespace will be "
                        + "reconciled, including the cluster-scoped RBAC created for them. Use "
                        + "CONSOLE_WATCH_NAMESPACES to restrict this.", config.getName());
            } else {
                logger.infof(AUDIT_LOG_LINE, config.getName(), config.getEffectiveNamespaces());
            }
        }
    }

    /**
     * Failures are logged here, with what they mean, rather than by the scheduler.
     *
     * <p>The first run is delayed because OLM briefly runs a pod without the env from the
     * Subscription before replacing it. That pod watches only the default namespaces, so
     * auditing straight away would report Consoles in the configured namespaces as not
     * watched.</p>
     *
     * <p>Only the leader audits, so the audit acts from the same configuration as the pod that
     * reconciles. Otherwise, while an old and a new pod overlap, one pod's audit and the other's
     * reconciler would keep overwriting each other's Ready condition.</p>
     */
    @Scheduled(identity = "console-watched-namespace-audit", every = "${console.audit.interval:10m}",
            delayed = "${console.audit.initial-delay:1m}", concurrentExecution = ConcurrentExecution.SKIP)
    void runSafely() {
        if (!isLeaderOrLeaderElectionDisabled()) {
            logger.debug("Watched namespace audit skipped: this pod is not the leader");
            return;
        }

        try {
            audit();
        } catch (Throwable t) {
            logger.errorf(t, "Watched namespace audit could NOT run: ClusterRoleBindings and Consoles outside "
                    + "the watched namespaces were not checked. It will be retried in %s.", interval);
        }
    }

    boolean isLeaderOrLeaderElectionDisabled() {
        return operator.getConfigurationService().getLeaderElectionConfiguration().isEmpty()
                || leaderConfiguration.isLeader();
    }

    void audit() {
        var watched = new HashSet<String>();
        var finalizers = new HashSet<String>();
        // the label selectors the controllers actually use, so the audit and the controllers agree
        var selectors = new HashSet<String>();

        for (var controller : operator.getRegisteredControllers()) {
            var config = controller.getConfiguration();

            Optional.ofNullable(config.getInformerConfig().getLabelSelector())
                    .filter(s -> !s.isBlank())
                    .ifPresent(selectors::add);

            if (config.getInformerConfig().watchAllNamespaces()) {
                return;
            }

            watched.addAll(config.getEffectiveNamespaces());
            finalizers.add(config.getFinalizerName());
        }

        if (selectors.size() > 1) {
            throw new IllegalStateException("Controllers use different label selectors " + selectors
                    + ", so the Consoles to audit are ambiguous");
        }

        var activeSelector = selectors.stream().findFirst();

        var labelledBindings = client.rbac().clusterRoleBindings()
                .withLabel(ConsoleResource.MANAGED_BY_LABEL, ConsoleResource.MANAGER)
                .list()
                .getItems();
        var bindings = unwatchedBindings(labelledBindings, watched);

        var consoleQuery = client.resources(Console.class).inAnyNamespace();
        var consoles = activeSelector.map(consoleQuery::withLabelSelector).orElse(consoleQuery)
                .list()
                .getItems()
                .stream()
                .filter(console -> !watched.contains(console.getMetadata().getNamespace()))
                .toList();

        var bindingsToReport = bindingsToReport(bindings, consoles, activeSelector.isPresent());

        restrictPrometheusRoles(bindingsToReport);

        var current = new HashSet<String>();
        bindingsToReport.forEach(crb -> current.add(BINDING_KEY + crb.getMetadata().getName()));
        consoles.forEach(console -> current.add(CONSOLE_KEY
                + console.getMetadata().getNamespace() + "/" + console.getMetadata().getName()));

        var diff = diffFindings(reported, current);

        bindingsToReport.stream()
                .filter(crb -> diff.added().contains(BINDING_KEY + crb.getMetadata().getName()))
                .forEach(this::logUnwatchedBinding);

        for (var console : consoles) {
            var key = CONSOLE_KEY + console.getMetadata().getNamespace() + "/" + console.getMetadata().getName();
            var consoleBindings = bindingsFor(console, bindings);
            var message = message(console, consoleBindings);

            if (diff.added().contains(key)) {
                logger.warnf("Console %s/%s is outside the watched namespaces %s. %s",
                        console.getMetadata().getNamespace(), console.getMetadata().getName(), watched, message);
            }

            if (console.getMetadata().getDeletionTimestamp() != null) {
                // Deleted: finish the cleanup the reconciler would have done. No status write.
                removeDeletedConsole(console, key, labelledBindings, finalizers);
                continue;
            }

            try {
                if (needsUpdate(console.getStatus(), message)) {
                    client.resource(console).editStatus(c -> {
                        applyNotWatched(c, message);
                        return c;
                    });
                }
            } catch (RuntimeException e) {
                // One failure must not stop the audit for the other Consoles
                logger.warnf(e, "Unable to update the status of %s", key);
            }
        }

        logResolved(diff.resolved(), activeSelector.isPresent());

        reported = current;
    }

    /**
     * Explains why findings disappeared. The watched namespaces are fixed for the life of
     * the pod, so a finding can only go away because the object was deleted or changed, or
     * because a Console stopped matching {@code console.selector}.
     */
    private void logResolved(Set<String> resolved, boolean selectorSet) {
        for (var key : resolved.stream().sorted().toList()) {
            if (key.startsWith(CONSOLE_KEY)) {
                var namespacedName = key.substring(CONSOLE_KEY.length());
                var separator = namespacedName.indexOf('/');
                var stillExists = selectorSet && client.resources(Console.class)
                        .inNamespace(namespacedName.substring(0, separator))
                        .withName(namespacedName.substring(separator + 1))
                        .get() != null;

                if (stillExists) {
                    logger.warnf("Console %s no longer matches console.selector, so this operator no longer "
                            + "audits it. Resources previously created for it remain.", namespacedName);
                } else {
                    logger.infof("Console %s was deleted", namespacedName);
                }
            } else {
                var name = key.substring(BINDING_KEY.length());

                if (client.rbac().clusterRoleBindings().withName(name).get() == null) {
                    logger.infof("ClusterRoleBinding %s was deleted", name);
                } else if (selectorSet) {
                    logger.warnf("ClusterRoleBinding %s still exists but no longer belongs to a Console this "
                            + "operator audits. Its Console no longer matches console.selector, or was removed "
                            + "without cleaning up.", name);
                } else {
                    logger.infof("ClusterRoleBinding %s changed and no longer grants access to a namespace "
                            + "outside the watched namespaces", name);
                }
            }
        }
    }

    /**
     * Finishes the cleanup for a Console deleted in a namespace no controller watches. The
     * reconciler never sees it, so without this the delete would hang on the finalizer and
     * the cluster-scoped resources created for it (which have no owner references) would
     * remain. Only deletes, and only resources attributed to this Console by their subjects.
     * The finalizer is removed only when every delete succeeded; otherwise the next run
     * retries. Namespaced resources are garbage collected through their owner references.
     */
    private void removeDeletedConsole(Console console, String key, List<ClusterRoleBinding> labelledBindings,
            Set<String> finalizers) {
        var current = Optional.ofNullable(console.getMetadata().getFinalizers()).orElseGet(List::of);

        if (current.stream().noneMatch(finalizers::contains)) {
            // not ours to finish; it is removed without the operator
            return;
        }

        var deletable = deletableBindings(console, labelledBindings);

        bindingsFor(console, labelledBindings).stream()
                .filter(Predicate.not(deletable::contains))
                .forEach(crb -> logger.warnf("ClusterRoleBinding %s refers to %s but also to other subjects, so it "
                        + "was not removed. It keeps granting role %s to the ServiceAccount names it lists, "
                        + "including ServiceAccounts created later with the same names. Remove it or edit its "
                        + "subjects by hand.",
                        crb.getMetadata().getName(), key, crb.getRoleRef().getName()));

        boolean complete = true;

        for (var crb : deletable) {
            complete &= delete(crb, key);
        }

        var candidateRoles = deletable.isEmpty()
                ? Set.<String>of()
                : candidateRoles(deletable,
                        client.rbac().clusterRoleBindings().list().getItems(),
                        client.rbac().roleBindings().inAnyNamespace().list().getItems());

        for (var roleName : candidateRoles) {
            var role = client.rbac().clusterRoles().withName(roleName).get();

            if (role != null && createdByOperator(role)) {
                complete &= delete(role, key);
            }
        }

        if (!complete) {
            logger.warnf("Not all resources created for %s could be removed. Retrying in %s.", key, interval);
            return;
        }

        // Only the finalizer list is changed. An update of the whole object would also write back
        // the spec as the client model serializes it, which can differ from what is stored.
        try {
            client.resource(console).patch(PatchContext.of(PatchType.JSON), finalizerRemovalPatch(current, finalizers));
            logger.infof("Removed the finalizer from %s, which was deleted outside the watched namespaces",
                    key.substring(CONSOLE_KEY.length()));
        } catch (RuntimeException e) {
            logger.warnf(e, "Unable to remove the finalizer from %s. Retrying in %s.", key, interval);
        }
    }

    /**
     * A JSON patch removing the given finalizers from the list. Each removal is preceded by a
     * test of the value at that index, so the patch fails, and is retried on the next run, when
     * the list changed since it was read. Indexes are removed from the end so that earlier
     * ones stay valid. Only the operator's own finalizer names, which are qualified names,
     * appear in the patch.
     */
    static String finalizerRemovalPatch(List<String> current, Set<String> remove) {
        List<String> ops = new ArrayList<>();

        for (int i = current.size() - 1; i >= 0; i--) {
            var finalizer = current.get(i);

            if (remove.contains(finalizer)) {
                ops.add("{\"op\":\"test\",\"path\":\"/metadata/finalizers/%d\",\"value\":\"%s\"}".formatted(i, finalizer));
                ops.add("{\"op\":\"remove\",\"path\":\"/metadata/finalizers/%d\"}".formatted(i));
            }
        }

        return ops.stream().collect(Collectors.joining(",", "[", "]"));
    }

    private boolean delete(HasMetadata resource, String consoleKey) {
        try {
            client.resource(resource).delete();
            logger.infof("Deleted %s %s, created for %s, which was deleted outside the watched namespaces",
                    resource.getKind(), resource.getMetadata().getName(), consoleKey);
            return true;
        } catch (KubernetesClientException e) {
            if (e.getCode() == 404) {
                return true;
            }
            logger.warnf(e, "Unable to delete %s %s, created for %s", resource.getKind(),
                    resource.getMetadata().getName(), consoleKey);
            return false;
        }
    }

    private void logUnwatchedBinding(ClusterRoleBinding crb) {
        logger.warnf("ClusterRoleBinding %s (role %s, subjects %s) belongs to a namespace outside the watched "
                + "namespaces and is no longer managed by the operator.",
                crb.getMetadata().getName(),
                crb.getRoleRef().getName(),
                subjects(crb).stream()
                        .map(s -> s.getKind() + " " + s.getNamespace() + "/" + s.getName())
                        .toList());
    }

    /**
     * Bindings with any ServiceAccount subject in a namespace no controller watches.
     * Matched on the subject, never on the binding name, which is ambiguous.
     */
    static List<ClusterRoleBinding> unwatchedBindings(List<ClusterRoleBinding> all, Set<String> watched) {
        return all.stream()
                .filter(crb -> subjects(crb).stream()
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
        var serviceAccounts = serviceAccountNames(console);

        return bindings.stream()
                .filter(crb -> subjects(crb).stream()
                        .anyMatch(s -> namespace.equals(s.getNamespace())
                                && serviceAccounts.contains(s.getName())))
                .toList();
    }

    /**
     * The binding's subjects, or none when the field is null.
     */
    private static List<Subject> subjects(ClusterRoleBinding crb) {
        return Optional.ofNullable(crb.getSubjects()).orElseGet(List::of);
    }

    private static Set<String> serviceAccountNames(Console console) {
        return Set.of(
                console.getMetadata().getName() + "-" + ConsoleServiceAccount.NAME,
                console.getMetadata().getName() + "-" + PrometheusServiceAccount.NAME);
    }

    /**
     * Bindings that may be deleted for a deleted Console: created by the operator (managed-by
     * label), with at least one subject, and every subject one of this Console's
     * ServiceAccounts in its namespace. Matched on subjects only, never on the binding name,
     * which is ambiguous across hyphens. A binding with any other subject is left alone, in
     * case an admin added that subject by hand.
     */
    static List<ClusterRoleBinding> deletableBindings(Console console, List<ClusterRoleBinding> bindings) {
        var namespace = console.getMetadata().getNamespace();
        var serviceAccounts = serviceAccountNames(console);

        return bindings.stream()
                .filter(WatchedNamespaceAudit::createdByOperator)
                .filter(crb -> !subjects(crb).isEmpty())
                .filter(crb -> subjects(crb).stream()
                        .allMatch(s -> "ServiceAccount".equals(s.getKind())
                                && namespace.equals(s.getNamespace())
                                && serviceAccounts.contains(s.getName())))
                .toList();
    }

    /**
     * ClusterRoles referenced by the deleted bindings that no other ClusterRoleBinding in
     * {@code allBindings}, and no RoleBinding in {@code roleBindings}, still references.
     * Callers must still check that a candidate was created by the operator, which keeps
     * built-in roles such as cluster-monitoring-view.
     */
    static Set<String> candidateRoles(List<ClusterRoleBinding> deleted, List<ClusterRoleBinding> allBindings,
            List<RoleBinding> roleBindings) {
        var deletedNames = deleted.stream().map(crb -> crb.getMetadata().getName()).collect(Collectors.toSet());
        var stillReferenced = Stream.concat(
                allBindings.stream()
                        .filter(crb -> !deletedNames.contains(crb.getMetadata().getName()))
                        .map(ClusterRoleBinding::getRoleRef),
                roleBindings.stream().map(RoleBinding::getRoleRef))
                .filter(ref -> "ClusterRole".equals(ref.getKind()))
                .map(RoleRef::getName)
                .collect(Collectors.toSet());

        return deleted.stream()
                .filter(crb -> "ClusterRole".equals(crb.getRoleRef().getKind()))
                .map(crb -> crb.getRoleRef().getName())
                .filter(Predicate.not(stillReferenced::contains))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Keeps the ClusterRoles of the embedded Prometheus instances that belong to the given
     * bindings at the rules the operator currently grants. The reconciler does this for
     * Consoles it watches; without it, a Console outside the watched namespaces would keep
     * the rules of the operator version that last reconciled it. Only roles the operator
     * created are changed, and only their rules. A failure is logged and retried on the next run.
     */
    private void restrictPrometheusRoles(List<ClusterRoleBinding> bindings) {
        for (var roleName : prometheusRoles(bindings)) {
            try {
                var resource = client.rbac().clusterRoles().withName(roleName);
                var role = resource.get();

                if (role != null && createdByOperator(role) && !PROMETHEUS_RULES.equals(role.getRules())) {
                    resource.edit(r -> new ClusterRoleBuilder(r).withRules(PROMETHEUS_RULES).build());
                    logger.infof("Updated the rules of ClusterRole %s to those the operator currently grants "
                            + "to the embedded Prometheus instance", roleName);
                }
            } catch (RuntimeException e) {
                logger.warnf(e, "Unable to update the rules of ClusterRole %s. Retrying in %s.", roleName, interval);
            }
        }
    }

    /**
     * ClusterRoles bound to an embedded Prometheus ServiceAccount by the given bindings.
     */
    static Set<String> prometheusRoles(List<ClusterRoleBinding> bindings) {
        var suffix = "-" + PrometheusServiceAccount.NAME;

        return bindings.stream()
                .filter(crb -> "ClusterRole".equals(crb.getRoleRef().getKind()))
                .filter(crb -> subjects(crb).stream()
                        .anyMatch(s -> "ServiceAccount".equals(s.getKind())
                                && s.getName() != null
                                && s.getName().endsWith(suffix)))
                .map(crb -> crb.getRoleRef().getName())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<PolicyRule> loadPrometheusRules() {
        try (InputStream template = PrometheusClusterRole.class.getResourceAsStream(PrometheusClusterRole.TEMPLATE)) {
            ClusterRole role = new KubernetesSerialization().unmarshal(template, ClusterRole.class);
            return List.copyOf(role.getRules());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean createdByOperator(HasMetadata resource) {
        var labels = resource.getMetadata().getLabels();
        return labels != null && ConsoleResource.MANAGER.equals(labels.get(ConsoleResource.MANAGED_BY_LABEL));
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
                + "the Console and the operator removes the resources created for it.";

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

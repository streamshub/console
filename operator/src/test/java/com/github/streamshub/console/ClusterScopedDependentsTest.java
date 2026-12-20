package com.github.streamshub.console;

import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.ClusterRoleBinding;
import io.javaoperatorsdk.operator.api.reconciler.Workflow;
import io.javaoperatorsdk.operator.api.reconciler.dependent.Dependent;
import io.javaoperatorsdk.operator.processing.dependent.kubernetes.KubernetesDependentResource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link WatchedNamespaceAudit} removes the cluster-scoped resources of Consoles deleted
 * outside the watched namespaces; namespaced ones are garbage collected through their
 * owner references. A new cluster-scoped dependent must be handled there too.
 */
class ClusterScopedDependentsTest {

    @Test
    void clusterScopedDependentsAreHandledByTheAudit() {
        var dependents = ConsoleReconciler.class.getAnnotation(Workflow.class).dependents();

        Set<Class<?>> clusterScoped = Arrays.stream(dependents)
                .map(Dependent::type)
                .filter(KubernetesDependentResource.class::isAssignableFrom)
                .map(ClusterScopedDependentsTest::resourceType)
                .filter(type -> !Namespaced.class.isAssignableFrom(type))
                .collect(Collectors.toSet());

        assertEquals(Set.of(ClusterRole.class, ClusterRoleBinding.class), clusterScoped);
    }

    /**
     * The resource type argument of the nearest generic superclass, e.g. {@code ClusterRole}
     * for {@code KubernetesDependentResource<ClusterRole, Console>}.
     */
    private static Class<?> resourceType(Class<?> dependentType) {
        for (Class<?> c = dependentType; c != null; c = c.getSuperclass()) {
            if (c.getGenericSuperclass() instanceof ParameterizedType p
                    && p.getActualTypeArguments()[0] instanceof Class<?> type) {
                return type;
            }
        }
        throw new IllegalArgumentException("No resource type for " + dependentType);
    }
}

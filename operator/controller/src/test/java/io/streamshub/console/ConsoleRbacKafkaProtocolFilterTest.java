package io.streamshub.console;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.KubernetesResource;
import io.fabric8.kubernetes.api.model.rbac.ClusterRole;
import io.fabric8.kubernetes.api.model.rbac.PolicyRule;
import io.fabric8.kubernetes.client.utils.KubernetesSerialization;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks every ClusterRole that grants the console server access to
 * {@code kafkaprotocolfilters}: exactly one rule grants it, and that rule grants
 * only {@code get}. The filters API reads filters one at a time when they are
 * viewed; {@code list} and {@code watch} are deliberately not granted, because
 * filter configuration can hold sensitive values and is not cached.
 */
class ConsoleRbacKafkaProtocolFilterTest {

    static final String FILTER_RESOURCE = "kafkaprotocolfilters";

    @Test
    void consoleServerRolesGrantGetOnlyOnKafkaProtocolFilters() throws Exception {
        assertGetOnlyRole(loadRole(getClass().getResourceAsStream(
                "/io/streamshub/console/dependents/console.clusterrole.yaml")));

        assertGetOnlyRole(findRole(Path.of("src/main/kubernetes/kubernetes.yml"),
                "streamshub-consolereconciler-additional-cluster-role"));

        assertGetOnlyRole(loadRole(Files.newInputStream(
                Path.of("../../install/operatorless/020-ClusterRole-console-server.yaml"))));
    }

    private ClusterRole loadRole(InputStream stream) {
        Object unmarshalled = new KubernetesSerialization().unmarshal(stream);
        return (ClusterRole) unmarshalled;
    }

    private ClusterRole findRole(Path file, String name) throws Exception {
        List<KubernetesResource> documents = loadDocuments(file);

        return documents.stream()
                .filter(ClusterRole.class::isInstance)
                .map(ClusterRole.class::cast)
                .filter(role -> name.equals(role.getMetadata().getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("ClusterRole " + name + " not found in " + file));
    }

    private List<KubernetesResource> loadDocuments(Path file) throws Exception {
        try (InputStream stream = Files.newInputStream(file)) {
            Object unmarshalled = new KubernetesSerialization().unmarshal(stream);

            if (unmarshalled instanceof List<?> documents) {
                return documents.stream()
                        .filter(Objects::nonNull)
                        .map(KubernetesResource.class::cast)
                        .toList();
            }

            if (unmarshalled instanceof HasMetadata document) {
                return List.of(document);
            }
        }

        throw new AssertionError("Unexpected document structure in " + file);
    }

    private void assertGetOnlyRole(ClusterRole role) {
        List<PolicyRule> filterRules = role.getRules().stream()
                .filter(rule -> rule.getResources() != null
                        && rule.getResources().contains(FILTER_RESOURCE))
                .toList();

        assertEquals(1, filterRules.size(), () -> "Expected exactly one rule granting " + FILTER_RESOURCE
                + " in " + role.getMetadata().getName());

        PolicyRule rule = filterRules.get(0);
        assertThat(rule.getApiGroups(), contains("kroxylicious.io"));
        assertThat(rule.getResources(), contains(FILTER_RESOURCE));
        assertThat(rule.getVerbs(), contains("get"));
    }
}

package io.streamshub.console.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import io.streamshub.console.config.security.GlobalSecurityConfig;
import io.streamshub.console.config.security.KafkaSecurityConfig;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.config.security.ResourceTypes.ValidResourceTypes;

import io.sundr.builder.annotations.Buildable;
import io.xlate.validation.constraints.Expression;

@Expression(
    message = "Kafka cluster references an unknown metrics source",
    value = """
        metricsSources = self.metricsSources.stream()
            .map(metrics -> metrics.getName())
            .toList();
        self.kafka.clusters.stream()
            .map(cluster -> cluster.getMetricsSource())
            .filter(source -> source != null)
            .allMatch(source -> metricsSources.contains(source))
        """)
@Expression(
    message = "Kafka cluster references an unknown schema registry",
    value = """
        registryNames = self.schemaRegistries.stream()
            .map(registry -> registry.getName())
            .toList();
        self.kafka.clusters.stream()
            .map(cluster -> cluster.getSchemaRegistry())
            .filter(registry -> registry != null)
            .allMatch(registry -> registryNames.contains(registry))
        """)
@JsonInclude(Include.NON_NULL)
@Buildable(editableEnabled = false)
public class ConsoleConfig {

    OptionsConfig options = new OptionsConfig();

    KubernetesConfig kubernetes = new KubernetesConfig();

    @Valid
    AutodiscoveryConfig autodiscovery = new AutodiscoveryConfig();

    @Valid
    TlsConfig tls;

    @Valid
    @ValidResourceTypes(type = ResourceTypes.Global.class)
    GlobalSecurityConfig security = new GlobalSecurityConfig();

    List<@Valid PrometheusConfig> metricsSources = new ArrayList<>();

    List<@Valid SchemaRegistryConfig> schemaRegistries = new ArrayList<>();

    @Valid
    KafkaConfig kafka = new KafkaConfig();

    List<@Valid KafkaConnectConfig> kafkaConnectClusters = new ArrayList<>();

    @JsonIgnore
    @AssertTrue(message = "Metrics source names must be unique")
    public boolean hasUniqueMetricsSourceNames() {
        return Named.uniqueNames(metricsSources);
    }

    @JsonIgnore
    @AssertTrue(message = "Schema registry names must be unique")
    public boolean hasUniqueRegistryNames() {
        return Named.uniqueNames(schemaRegistries);
    }

    @JsonIgnore
    @AssertTrue(message = "Kafka Connect name, namespace, and mirrorMaker combinations must be unique")
    public boolean hasUniqueKafkaConnectClusters() {
        return Optional.ofNullable(kafkaConnectClusters)
                .map(clusters -> clusters.stream()
                        .map(kc -> List.of(kc.clusterKey(), kc.isMirrorMaker()))
                        .distinct()
                        .count() == clusters.size())
                .orElse(true);
    }

    /**
     * Specifying security subjects local to a Kafka cluster is not allowed when global OIDC
     * security is enabled.
     */
    @JsonIgnore
    @AssertTrue(message = "Security subjects must not be specified for Kafka clusters when OIDC security is used")
    public boolean isWithoutOidcOrKafkaClusterSubjectsEmpty() {
        if (security.getOidc() == null) {
            return true;
        }

        return kafka.getClusters().stream().allMatch(k -> k.getSecurity().getSubjects().isEmpty());
    }

    // testing
    @JsonIgnore
    public void clearSecurity() {
        security = new GlobalSecurityConfig();
        kafka.getClusters().forEach(k -> k.setSecurity(new KafkaSecurityConfig()));
    }

    public OptionsConfig getOptions() {
        return options;
    }

    public void setOptions(OptionsConfig options) {
        this.options = options;
    }

    public KubernetesConfig getKubernetes() {
        return kubernetes;
    }

    public void setKubernetes(KubernetesConfig kubernetes) {
        this.kubernetes = kubernetes;
    }

    public AutodiscoveryConfig getAutodiscovery() {
        return autodiscovery;
    }

    public void setAutodiscovery(AutodiscoveryConfig autodiscovery) {
        this.autodiscovery = autodiscovery;
    }

    public TlsConfig getTls() {
        return tls;
    }

    public void setTls(TlsConfig tls) {
        this.tls = tls;
    }

    public GlobalSecurityConfig getSecurity() {
        return security;
    }

    public void setSecurity(GlobalSecurityConfig security) {
        this.security = security;
    }

    public List<PrometheusConfig> getMetricsSources() {
        return metricsSources;
    }

    public void setMetricsSources(List<PrometheusConfig> metricsSources) {
        this.metricsSources = metricsSources;
    }

    public List<SchemaRegistryConfig> getSchemaRegistries() {
        return schemaRegistries;
    }

    public void setSchemaRegistries(List<SchemaRegistryConfig> schemaRegistries) {
        this.schemaRegistries = schemaRegistries;
    }

    public KafkaConfig getKafka() {
        return kafka;
    }

    public void setKafka(KafkaConfig kafka) {
        this.kafka = kafka;
    }

    public List<KafkaConnectConfig> getKafkaConnectClusters() {
        return kafkaConnectClusters;
    }

    @JsonIgnore
    public Optional<KafkaConnectConfig> getKafkaConnectCluster(String clusterKey) {
        return getKafkaConnectClusters().stream()
                .filter(c -> c.clusterKey().equals(clusterKey))
                .findFirst();
    }

    public void setKafkaConnectClusters(List<KafkaConnectConfig> kafkaConnectClusters) {
        this.kafkaConnectClusters = kafkaConnectClusters;
    }
}

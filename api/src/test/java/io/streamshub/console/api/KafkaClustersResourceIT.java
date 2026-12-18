package io.streamshub.console.api;

import java.net.URI;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.enterprise.inject.literal.NamedLiteral;
import jakarta.enterprise.util.TypeLiteral;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.config.SslConfigs;
import org.apache.kafka.common.security.oauthbearer.OAuthBearerLoginModule;
import org.apache.kafka.common.security.scram.ScramLoginModule;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.aggregator.AggregateWith;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import io.streamshub.console.api.model.KafkaCluster;
import io.streamshub.console.api.model.ListFetchParams;
import io.streamshub.console.api.security.IdentitySupport;
import io.streamshub.console.api.service.KafkaClusterService;
import io.streamshub.console.api.support.ErrorCategory;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.config.security.Decision;
import io.streamshub.console.config.security.GlobalSecurityConfigBuilder;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.kafka.systemtest.TestPlainProfile;
import io.streamshub.console.test.LogCapture;
import io.streamshub.console.test.OidcClientsSpy;
import io.streamshub.console.test.TestHelper;
import io.streamshub.console.test.VarargsAggregator;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.quarkus.test.InjectMock;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.mutiny.Uni;
import io.strimzi.api.ResourceAnnotations;
import io.strimzi.api.kafka.model.kafka.Kafka;
import io.strimzi.api.kafka.model.kafka.KafkaBuilder;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthenticationCustomBuilder;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerAuthenticationScramSha512Builder;
import io.strimzi.kafka.oauth.client.JaasClientOauthLoginCallbackHandler;

import static io.streamshub.console.test.TestHelper.authenticate;
import static io.streamshub.console.test.TestHelper.mockAdminClient;
import static io.streamshub.console.test.TestHelper.whenRequesting;
import static java.util.Objects.isNull;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@QuarkusTest
@TestHTTPEndpoint(KafkaClustersResource.class)
@TestProfile(TestPlainProfile.class)
class KafkaClustersResourceIT {

    /**
     * List of Kafka clusters that are always created. test-kafkaY is configured in {@link TestPlainProfile}
     * but has no associated Strimzi Kafka CR.
     */
    static final List<String> STATIC_KAFKAS = List.of("test-kafka1", "test-kafka2", "test-kafkaY");

    static LogCapture auditLogCapture = LogCapture.with(logRecord -> logRecord
            .getLoggerName()
            .equals(IdentitySupport.AUDIT_LOG_NAME),
            Level.INFO);

    @Inject
    Config config;

    @Inject
    KubernetesClient client;

    @Inject
    Holder<SharedIndexInformer<Kafka>> kafkaInformer;

    @Inject
    Map<String, KafkaContext> configuredContexts;

    @Inject
    KafkaClusterService kafkaClusterService;

    @Inject
    ConsoleConfig consoleConfig;

    @InjectMock
    OidcClientsSpy oidcClients;

    TestHelper utils;

    String clusterId1;
    String clusterId2;
    URI bootstrapServers;
    URI randomBootstrapServers;

    @BeforeAll
    static void initialize() {
        auditLogCapture.register();
    }

    @AfterAll
    static void cleanup() {
        auditLogCapture.deregister();
    }

    @BeforeEach
    void setup() {
        bootstrapServers = URI.create(config.getValue(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, String.class));
        randomBootstrapServers = URI.create(consoleConfig.getKafka()
                .getCluster("default/test-kafka2")
                .map(k -> k.getProperties().get("bootstrap.servers"))
                .orElseThrow());

        utils = new TestHelper(bootstrapServers, config);
        utils.resetSecurity(consoleConfig, false);

        client.resources(Kafka.class).inAnyNamespace().delete();
        auditLogCapture.records().clear();

        utils.apply(client, new KafkaBuilder(utils.buildKafkaResource("test-kafka1", utils.getClusterId(), bootstrapServers,
                        new KafkaListenerAuthenticationCustomBuilder()
                        .withSasl()
                        .addToListenerConfig("sasl.enabled.mechanisms", "SCRAM-SHA-512")
                        .build()))
            .editOrNewStatus()
                .addNewCondition()
                    .withType("Ready")
                    .withStatus("True")
                .endCondition()
                .addNewKafkaNodePool()
                    .withName("my-node-pool")
                .endKafkaNodePool()
            .endStatus()
            .build());

        // Second cluster is offline/non-existent
        utils.apply(client, new KafkaBuilder(utils.buildKafkaResource("test-kafka2", UUID.randomUUID().toString(), randomBootstrapServers))
            .editOrNewStatus()
                .addNewCondition()
                    .withType("NotReady")
                    .withStatus("True")
                .endCondition()
            .endStatus()
            .build());

        // Wait for the context map to be populated with all Kafka configurations
        await().atMost(10, TimeUnit.SECONDS).until(() -> configuredContexts.size() == STATIC_KAFKAS.size());

        clusterId1 = consoleConfig.getKafka().getCluster("default/test-kafka1").get().getId();
        clusterId2 = consoleConfig.getKafka().getCluster("default/test-kafka2").get().getId();
        kafkaClusterService.setListUnconfigured(false);
    }

    @Test
    void testListClusters() {
        String k1Bootstrap = bootstrapServers.getHost() + ":" + bootstrapServers.getPort();
        String k2Bootstrap = randomBootstrapServers.getHost() + ":" + randomBootstrapServers.getPort();

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status,nodePools,listeners").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(STATIC_KAFKAS.size()))
            .body("data.id", containsInAnyOrder(clusterId1, clusterId2, "test-kafkaY"))
            .body("data.attributes.name", containsInAnyOrder("test-kafka1", "test-kafka2", "test-kafkaY"))
            .body("data.find { it.attributes.name == 'test-kafka1'}.attributes.status", is("Ready"))
            .body("data.find { it.attributes.name == 'test-kafka1'}.attributes.nodePools", contains("my-node-pool"))
            .body("data.find { it.attributes.name == 'test-kafka1'}.attributes.listeners", hasItem(allOf(
                    hasEntry("bootstrapServers", k1Bootstrap),
                    hasEntry("authType", "custom"))))
            .body("data.find { it.attributes.name == 'test-kafka1' }.meta.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.find { it.attributes.name == 'test-kafka2'}.attributes.status", is("NotReady"))
            .body("data.find { it.attributes.name == 'test-kafka2'}.attributes.listeners", hasItem(allOf(
                    hasEntry(equalTo("bootstrapServers"), equalTo(k2Bootstrap)),
                    hasEntry(equalTo("authType"), nullValue(String.class)))))
            .body("data.find { it.attributes.name == 'test-kafkaY'}.attributes.status", is(nullValue()))
            .body("data.find { it.attributes.name == 'test-kafkaY'}.attributes.listeners", is(nullValue()));
    }

    @Test
    void testListClustersIncludesKindAndClusterTypeAttributes() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.find { it.attributes.name == 'test-kafka1' }.attributes.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.find { it.attributes.name == 'test-kafka1' }.attributes.clusterType", is("kafka"))
            .body("data.find { it.attributes.name == 'test-kafka1' }.meta.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.find { it.attributes.name == 'test-kafkaY' }.attributes", not(hasKey("kind")))
            .body("data.find { it.attributes.name == 'test-kafkaY' }.attributes.clusterType", is("kafka"))
            .body("data.find { it.attributes.name == 'test-kafkaY' }.meta", not(hasKey("kind")));
    }

    @Test
    void testListClustersWithKindAndClusterTypeFieldsSelected() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "clusterType").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.clusterType", everyItem(is("kafka")))
            .body("data.attributes", everyItem(not(hasKey("kind"))))
            .body("data.attributes", everyItem(not(hasKey("name"))));

        whenRequesting(req -> req.queryParam("fields[kafkas]", "kind").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.find { it.id == '" + clusterId1 + "' }.attributes.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.attributes", everyItem(not(hasKey("clusterType"))));
    }

    @Test
    void testDescribeClusterIncludesKindAndClusterTypeAttributes() {
        whenRequesting(req -> req.get("{clusterId}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.attributes.clusterType", is("kafka"))
            .body("data.meta.kind", is("kafkas.kafka.strimzi.io"));
    }

    @Test
    void testListClustersSortedByClusterType() {
        whenRequesting(req -> req
                .queryParam("sort", "clusterType,name")
                .queryParam("fields[kafkas]", "name,clusterType")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains("test-kafka1", "test-kafka2", "test-kafkaY"));

        whenRequesting(req -> req
                .queryParam("sort", "-clusterType,-name")
                .queryParam("fields[kafkas]", "name,clusterType")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains("test-kafkaY", "test-kafka2", "test-kafka1"));
    }

    @Test
    void testListClustersPagedWhenSortedByClusterType() {
        String firstPage = whenRequesting(req -> req
                .queryParam("sort", "clusterType,name")
                .queryParam("page[size]", 1)
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains("test-kafka1"))
            .extract()
            .path("data[0].meta.page.cursor");

        whenRequesting(req -> req
                .queryParam("sort", "clusterType,name")
                .queryParam("page[size]", 1)
                .queryParam("page[after]", firstPage)
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains("test-kafka2"));
    }

    @Test
    void testListClustersSortByKindIsIgnored() {
        List<String> defaultOrder = whenRequesting(req -> req
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .extract()
            .path("data.id");

        // `kind` is not sortable, results remain in the default (ID) order
        whenRequesting(req -> req
                .queryParam("sort", "-kind")
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.id", contains(defaultOrder.toArray()));
    }

    @Test
    void testListClustersWithClusterTypeInFilter() {
        whenRequesting(req ->
            req.queryParam("filter[clusterType]", "in,kafka,virtual")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", containsInAnyOrder("test-kafka1", "test-kafka2", "test-kafkaY"));
    }

    @Test
    void testListClustersWithNameFilter() {
        whenRequesting(req ->
            req.queryParam("filter[name]", "test-kafka1")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data.attributes.name", contains("test-kafka1"));
    }

    @Test
    void testListClustersWithNamespaceFilter() {
        whenRequesting(req ->
            req.queryParam("filter[namespace]", "eq,default")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            // test-kafkaY has no namespace configured -> null namespace -> not matched
            .body("data.size()", equalTo(2))
            .body("data.attributes.name", containsInAnyOrder("test-kafka1", "test-kafka2"))
            .body("data.attributes.name", not(hasItem("test-kafkaY")));
    }

    @Test
    void testListClustersWithNamespaceFilterLike() {
        whenRequesting(req ->
            req.queryParam("filter[namespace]", "like,def*")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            // glob patterns never match a null namespace
            .body("data.size()", equalTo(2))
            .body("data.attributes.name", containsInAnyOrder("test-kafka1", "test-kafka2"));
    }

    @Test
    void testListClustersWithNamespaceFilterNoMatch() {
        whenRequesting(req ->
            req.queryParam("filter[namespace]", "eq,nonexistent")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(0));
    }

    @Test
    void testListClustersWithKafkaClusterTypeFilter() {
        whenRequesting(req ->
            req.queryParam("filter[clusterType]", "kafka")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(STATIC_KAFKAS.size()))
            .body("data.attributes.name", containsInAnyOrder("test-kafka1", "test-kafka2", "test-kafkaY"));
    }

    @Test
    void testListClustersWithVirtualClusterTypeFilter() {
        whenRequesting(req ->
            req.queryParam("filter[clusterType]", "virtual")
               .queryParam("fields[kafkas]", "name")
               .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(0));
    }

    @Test
    void testListClustersWithInvalidClusterTypeFilterOperator() {
        whenRequesting(req ->
            req.queryParam("filter[clusterType]", "like,virtual")
               .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.title", contains("Invalid query parameter"))
            .body("errors.source.parameter", contains("filter[clusterType]"));
    }

    @Test
    void testListClustersWithInvalidNamespaceFilterOperator() {
        whenRequesting(req ->
            req.queryParam("filter[namespace]", "gte,default")
               .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.source.parameter", contains("filter[namespace]"));
    }

    @ParameterizedTest
    @CsvSource({
        "'test-kafka1',                   test-kafka1",
        "'test-kafka1,test-kafkaY',       test-kafka1, test-kafkaY",
        "'/(?:.*\\/)?test-kafka[1Y]/',    test-kafka1, test-kafkaY",
        "'/(?:.*\\/)?test-kafka(?:1|Y)/', test-kafka1, test-kafkaY",
        "'/(?:.*\\/)?test-kafkaZ/'",      // matches none, nothing visible
        "'/ '",                           // matches none, nothing visible
        "' /'",                           // matches none, nothing visible
        "'test-kafkaZ'",                  // matches none, nothing visible
        "'*',                             test-kafka1, test-kafka2, test-kafkaY",
    })
    void testListClustersWithAnonymousLimited(String resourceNames, @AggregateWith(VarargsAggregator.class) String... visibleClusters) {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("unauthenticated")
                    .addNewRule()
                        .withResources("kafkas")
                        .withPrivileges(Privilege.LIST)
                        .withResourceNames(resourceNames.split(","))
                    .endRule()
                .endRole()
                .addNewSubject()
                    // ANONYMOUS is a special subject name for unauthenticated requests
                    .withInclude("ANONYMOUS")
                    .withRoleNames("unauthenticated")
                .endSubject()
            .build());

        whenRequesting(req -> req.param("fields[" + KafkaCluster.API_TYPE + "]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(visibleClusters.length))
            .body("data.attributes.name", containsInAnyOrder(visibleClusters))
            .body("data.meta.privileges", everyItem(is(List.of(Privilege.LIST.name()))));
    }

    @Test
    void testListClustersWithInformerError() {
        SharedIndexInformer<Kafka> informer = Mockito.mock();

        var informerType = new TypeLiteral<Holder<SharedIndexInformer<Kafka>>>() {
            private static final long serialVersionUID = 1L;
        };

        // Force an unhandled exception
        Mockito.when(informer.getStore()).thenThrow(new RuntimeException("EXPECTED TEST EXCEPTION") {
            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Throwable fillInStackTrace() {
                return this;
            }
        });

        QuarkusMock.installMockForType(Holder.of(informer), informerType, NamedLiteral.of("KafkaInformer"));

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.INTERNAL_SERVER_ERROR.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("500"))
            .body("errors.code", contains("5001"));
    }

    @ParameterizedTest
    @CsvSource({
        "'name' , 'test-kafka1,test-kafka2,test-kafkaY'",
        "'-name', 'test-kafkaY,test-kafka2,test-kafka1'"
    })
    void testListClustersSortedByName(String sortParam, String expectedNameList) {
        whenRequesting(req -> req.queryParam("sort", sortParam).get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", is(STATIC_KAFKAS.size()))
            .body("data.attributes.name", contains(expectedNameList.split(",")));
    }

    @Test
    void testListClustersContainsPageMetaData() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("meta.page.total", is(STATIC_KAFKAS.size()))
            .body("data.size()", is(STATIC_KAFKAS.size()))
            .body("data.meta.page", everyItem(hasKey(equalTo("cursor"))));
    }

    @Test
    void testListClustersWithRangePaginationTruncated() {
        kafkaClusterService.setListUnconfigured(true);
        mockAdminClient();

        List<String> allKafkaNames = Stream.concat(STATIC_KAFKAS.stream(),
                IntStream.range(3, 10)
                    .mapToObj(i -> "test-kafka" + i)
                    .map(name -> utils.buildKafkaResource(name, randomBootstrapServers))
                    .map(kafka -> utils.apply(client, kafka))
                    .map(kafka -> kafka.getMetadata().getName()))
            .toList();

        // Wait for the informer cache to be populated with all Kafka CRs (subtract 1 to account for kafkaY w/o CR)
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> Objects.equals(kafkaInformer.get().getStore().list().size(), allKafkaNames.size() - 1));

        var fullResponse = whenRequesting(req -> req.queryParam("sort", "name").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("meta.page.total", is(allKafkaNames.size()))
            .body("data.size()", is(allKafkaNames.size()))
            .body("data.meta.page", everyItem(hasKey(equalTo("cursor"))))
            .extract()
            .asInputStream();

        JsonObject responseJson;

        try (var reader = Json.createReader(fullResponse)) {
            responseJson = reader.readObject();
        }

        // Select the sub-list of Kafka clusters between first and last records
        String pageAfter = ((JsonString) responseJson.getValue("/data/0/meta/page/cursor")).getString();
        String pageBefore = ((JsonString) responseJson.getValue("/data/8/meta/page/cursor")).getString();

        whenRequesting(req -> req
                .queryParam("sort", "name")
                .queryParam("page[size]", 6)
                .queryParam("page[after]", pageAfter)
                .queryParam("page[before]", pageBefore)
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("meta.page.total", is(allKafkaNames.size())) // total is the count for the full/unpaged result set
            // requested range has 7 recs, but truncated to 6 to satisfy page[size]
            .body("meta.page.rangeTruncated", is(true))
            .body("data.size()", is(6))
            .body("data.meta.page", everyItem(hasKey(equalTo("cursor"))));
    }

    @ParameterizedTest
    @CsvSource({
        "1, 8,   , 6", // skip first two and last one (6 remain)
        "1,  , 10, 8", // skip first two (8 remain)
        " , 8,   , 8", // skip last one (8 remain)
        " , 8,  5, 5", // skip last one (8 remain), limit to 5 on page
    })
    void testListClustersWithPaginationCursors(Integer afterIndex, Integer beforeIndex, Integer pageSize, int expectedResultCount) {
        kafkaClusterService.setListUnconfigured(true);
        mockAdminClient();

        List<String> allKafkaNames = Stream.concat(STATIC_KAFKAS.stream(),
                IntStream.range(3, 10)
                    .mapToObj(i -> "test-kafka" + i)
                    .map(name -> utils.buildKafkaResource(name, randomBootstrapServers))
                    .map(kafka -> utils.apply(client, kafka))
                    .map(kafka -> kafka.getMetadata().getName()))
                .sorted()
                .toList();

        // Wait for the informer cache to be populated with all Kafka CRs (subtract 1 to account for kafkaY w/o CR)
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> Objects.equals(kafkaInformer.get().getStore().list().size(), allKafkaNames.size() - 1));

        var fullResponse = whenRequesting(req -> req.queryParam("sort", "name").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("meta.page.total", is(allKafkaNames.size()))
            .body("data.size()", is(allKafkaNames.size()))
            .body("data.meta.page", everyItem(hasKey(equalTo("cursor"))))
            .extract()
            .asInputStream();

        JsonObject responseJson;

        try (var reader = Json.createReader(fullResponse)) {
            responseJson = reader.readObject();
        }

        Map<String, Object> parametersMap = new HashMap<>();
        parametersMap.put("sort", "name");
        if (pageSize != null) {
            parametersMap.put("page[size]", pageSize);
        }

        utils.getCursor(responseJson, afterIndex)
            .ifPresent(cursor -> parametersMap.put("page[after]", cursor));
        utils.getCursor(responseJson, beforeIndex)
            .ifPresent(cursor -> parametersMap.put("page[before]", cursor));

        var rangeResponse = whenRequesting(req -> req
                .queryParams(parametersMap)
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("meta.page.total", is(allKafkaNames.size())) // total is the count for the full/unpaged result set
            .body("data.size()", is(expectedResultCount))
            .body("data.meta.page", everyItem(hasKey(equalTo("cursor"))))
            .extract()
            .asInputStream();

        JsonObject rangeResponseJson;

        try (var reader = Json.createReader(rangeResponse)) {
            rangeResponseJson = reader.readObject();
        }

        /*
         * The page size is dynamic depending on whether it is (1) provided
         * by the client or (2) is a range request
         */
        int expectedPageSize = Optional.ofNullable(pageSize)
                .orElseGet(() -> isNull(afterIndex) || isNull(beforeIndex)
                        ? ListFetchParams.PAGE_SIZE_DEFAULT
                        : ListFetchParams.PAGE_SIZE_MAX);
        int toIndex = Optional.ofNullable(beforeIndex).orElse(allKafkaNames.size());
        int fromIndex = Optional.ofNullable(afterIndex).map(a -> a + 1)
                .orElseGet(() -> Math.max(toIndex - expectedPageSize, 0));

        List<String> expectedNames = allKafkaNames.subList(fromIndex, toIndex);

        for (int i = 0; i < expectedResultCount; i++) {
            assertEquals(expectedNames.get(i),
                    ((JsonString) rangeResponseJson.getValue("/data/%d/attributes/name".formatted(i))).getString());
        }
    }

    @Test
    void testListClustersWithUndecodablePageCursor() {
        whenRequesting(req -> req
                .param("page[after]", "This-is-not-base64!")
                .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.source.parameter", contains("page[after]"));
    }

    @Test
    void testListClustersWithUnparseablePageCursor() {
        whenRequesting(req -> req
                .param("page[after]", Base64.getEncoder().encodeToString("{ Not-valid-JSON ]".getBytes()))
                .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.source.parameter", contains("page[after]"));
    }

    @Test
    void testListClustersWithIncorrectlyFormattedPageCursor() {
        whenRequesting(req -> req
                // the "id" is expected as a string, not number
                .param("page[after]", Base64.getEncoder().encodeToString("{ \"id\": 123 }".getBytes()))
                .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.source.parameter", contains("page[after]"));
    }

    @Test
    void testListClustersWithPageSizeTooLarge() {
        whenRequesting(req -> req
                .param("page[size]", ListFetchParams.PAGE_SIZE_MAX + 1)
                .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4002"))
            .body("errors.meta.page.maxSize", contains(ListFetchParams.PAGE_SIZE_MAX))
            .body("errors.links.type", contains(ErrorCategory.MaxPageSizeExceededError.TYPE_LINK))
            .body("errors.source.parameter", contains("page[size]"));
    }

    @Test
    void testListClustersWithQuotedAndNullableSortFields() {
        whenRequesting(req -> req
                .param("sort", "-someObject.\"dot.separated.key\",name")
                .param("page[before]", Base64.getEncoder()
                        .encodeToString(Json.createObjectBuilder()
                                .add("id", new UUID(0, 0).toString())
                                .add("attributes", Json.createObjectBuilder()
                                        .add("name", "test-kafka2")
                                        .add("someObject", Json.createObjectBuilder()
                                                .add("dot.separated.key", 1)))
                                .build()
                                .toString()
                                .getBytes()))
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", is(1))
            .body("data.attributes.name[0]", is("test-kafka1"));
    }

    @Test
    void testListClustersWithUnexpectedPageCursorData() {
        whenRequesting(req -> req
                .param("page[after]", Base64.getEncoder()
                        .encodeToString(Json.createObjectBuilder()
                                .add("id", "123")
                                .add("attributes", Json.createObjectBuilder()
                                        .add("unexpectedArray", Json.createArrayBuilder()
                                                .add("1st")
                                                .add("2nd")
                                                .add("3rd")))
                                .build()
                                .toString()
                                .getBytes()))
                .get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("400"))
            .body("errors.code", contains("4001"))
            .body("errors.source.parameter", contains("page[after]"));
    }

    @ParameterizedTest
    @CsvSource({
        "test-kafka1",
        "default/test-kafka1"
    })
    void testListClustersWithAuditLogging(String resourceName) {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewAudit()
                    .withDecision(Decision.ALL)
                    .withResources(ResourceTypes.Global.KAFKAS.value())
                    .withResourceNames(resourceName)
                    .withPrivileges(Privilege.LIST)
                .endAudit()
                .build());

        whenRequesting(req -> req
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(STATIC_KAFKAS.size()));

        var auditLogs = auditLogCapture.records();
        final String auditTmpl = "ANONYMOUS allowed console:kafkas:[%s]:[%s]";

        assertThat(auditLogs, not(hasItem(hasProperty("message", containsString("denied")))));
        assertThat(auditLogs, hasItem(both(hasProperty("message", containsString(auditTmpl.formatted("", Privilege.LIST))))
                .and(hasProperty("level", equalTo(Level.INFO)))));

        assertThat(auditLogs, hasItem(both(hasProperty("message", containsString(auditTmpl.formatted("default/test-kafka1", Privilege.LIST))))
                .and(hasProperty("level", equalTo(Level.INFO)))));
        assertThat(auditLogs, not(hasItem(hasProperty("message", containsString(auditTmpl.formatted("test-kafka2", Privilege.LIST))))));
        assertThat(auditLogs, not(hasItem(hasProperty("message", containsString(auditTmpl.formatted("test-kafkaY", Privilege.LIST))))));
    }

    @Test
    void testDescribeClusterWithCustomAuthType() {
        mockAdminClient();

        whenRequesting(req -> req
                .auth()
                    .oauth2("fake-access-token")
                .get("{clusterId}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.id", equalTo(clusterId1))
            .body("data.attributes.name", equalTo("test-kafka1"))
            .body("data.attributes.listeners", hasItem(allOf(
                    hasEntry("bootstrapServers", bootstrapServers.getHost() + ":" + bootstrapServers.getPort()),
                    hasEntry("authType", "custom"))));
    }

    @Test
    void testDescribeClusterWithCertificates() {
        String clusterId = UUID.randomUUID().toString();

        /*
         * Create a Kafka CR that proxies to kafka1.
         * test-kafka3 is predefined in KafkaUnsecuredResourceManager
         */
        Kafka kafka = new KafkaBuilder(utils.buildKafkaResource("test-kafka3", clusterId, bootstrapServers))
                .editSpec()
                    .editKafka()
                        .editMatchingListener(l -> "listener0".equals(l.getName()))
                            .withTls(true)
                        .endListener()
                    .endKafka()
                .endSpec()
                .editStatus()
                    .editMatchingListener(l -> "listener0".equals(l.getName()))
                        .addToCertificates("""
                                -----BEGIN CERTIFICATE-----
                                FAKE/CERTIFICATE
                                -----END CERTIFICATE-----
                                """)
                    .endListener()
                .endStatus()
                .build();

        Map<String, Object> clientConfig = mockAdminClient();

        utils.apply(client, kafka);

        // Wait for the added cluster to be configured in the context map
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> configuredContexts.values()
                    .stream()
                    .map(KafkaContext::clusterConfig)
                    .map(KafkaClusterConfig::clusterKey)
                    .anyMatch(Cache.metaNamespaceKeyFunc(kafka)::equals));

        whenRequesting(req -> req.get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", equalTo("test-kafka3"));
            // Ignoring response data since they are from test-kafka-1

        assertEquals("SSL", clientConfig.get(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
        assertEquals("PEM", clientConfig.get(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG));
        assertThat((String) clientConfig.get(SslConfigs.SSL_TRUSTSTORE_CERTIFICATES_CONFIG), containsString("FAKE/CERTIFICATE"));
    }

    @Test
    void testDescribeClusterWithTLSMissingCertificates() {
        String clusterId = UUID.randomUUID().toString();

        /*
         * Create a Kafka CR without certificates
         * test-kafka3 is predefined in KafkaUnsecuredResourceManager
         */
        Kafka kafka = new KafkaBuilder(utils.buildKafkaResource("test-kafka3", clusterId, bootstrapServers))
                .editSpec()
                    .editKafka()
                        .editMatchingListener(l -> "listener0".equals(l.getName()))
                            .withTls(true)
                        .endListener()
                    .endKafka()
                .endSpec()
                .build();

        Map<String, Object> clientConfig = mockAdminClient();

        utils.apply(client, kafka);

        // Wait for the added cluster to be configured in the context map
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> configuredContexts.values()
                    .stream()
                    .map(KafkaContext::clusterConfig)
                    .map(KafkaClusterConfig::clusterKey)
                    .anyMatch(Cache.metaNamespaceKeyFunc(kafka)::equals));

        whenRequesting(req -> req.get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", equalTo("test-kafka3"));
            // Ignoring response data since they are from test-kafka-1

        assertEquals("SSL", clientConfig.get(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
        assertThat(clientConfig, not(hasKey(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG)));
        assertThat(clientConfig, not(hasKey(SslConfigs.SSL_TRUSTSTORE_CERTIFICATES_CONFIG)));
    }

    @Test
    void testDescribeClusterWithCustomNonOAuth() {
        String clusterId = UUID.randomUUID().toString();

        // Create a Kafka CR with generic custom authentication that proxies to kafka1
        utils.apply(client, utils.buildKafkaResource("test-kafka-" + clusterId, clusterId, bootstrapServers,
                new KafkaListenerAuthenticationCustomBuilder().build()));

        whenRequesting(req -> req.get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("404"))
            .body("errors.code", contains("4041"));
    }

    @Test
    void testDescribeClusterWithKafkaUnavailable() {
        whenRequesting(req -> req.get("{clusterId}", clusterId2))
            .assertThat()
            .statusCode(is(Status.GATEWAY_TIMEOUT.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("504"))
            .body("errors.code", contains("5041"));
    }

    @Test
    void testDescribeClusterWithNoSuchCluster() {
        whenRequesting(req -> req.get("{clusterId}", UUID.randomUUID().toString()))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()))
            .body("errors.size()", is(1))
            .body("errors.status", contains("404"))
            .body("errors.code", contains("4041"));
    }

    @ParameterizedTest
    @CsvSource({
        "true, SASL_SSL",
        "false, SASL_PLAINTEXT"
    })
    void testDescribeClusterWithCustomOAuthTokenUrl(boolean tls, String expectedProtocol) {
        String clusterId = UUID.randomUUID().toString();

        /*
         * Create a Kafka CR that proxies to kafka1.
         * test-kafka3 is predefined in KafkaUnsecuredResourceManager
         */
        Kafka kafka = new KafkaBuilder(utils.buildKafkaResource("test-kafka3", clusterId, bootstrapServers,
                    new KafkaListenerAuthenticationCustomBuilder()
                        .addToListenerConfig("sasl.enabled.mechanisms", "OAUTHBEARER")
                        .addToListenerConfig("oauthbearer.sasl.jaas.config", """
                                org.apache.kafka.common.security.oauthbearer.OAuthBearerLoginModule \
                                required \
                                unsecuredLoginStringClaim_sub="thePrincipalName" \
                                oauth.token.endpoint.uri="https://example.com/token" \
                                oauth.valid.issuer.uri="http://valid-issuer" \
                                oauth.jwks.endpoint.uri="http://jwks" \
                                oauth.jwks.expiry.seconds="500" \
                                oauth.jwks.refresh.seconds="400" \
                                oauth.username.claim="preferred_username" \
                                oauth.enable.metrics="true" \
                                oauth.ssl.truststore.location="/mnt/oauth-certs/tls.crt" \
                                oauth.ssl.truststore.type="PEM";
                                """)
                    .build()))
                .editSpec()
                    .editKafka()
                    .editMatchingListener(l -> "listener0".equals(l.getName()))
                        .withTls(tls)
                    .endListener()
                .endKafka()
                .endSpec()
                .build();

        testDescribeClusterWithOAuthTokenUrl(clusterId, kafka, expectedProtocol);
    }

    private void testDescribeClusterWithOAuthTokenUrl(String clusterId, Kafka kafka, String expectedProtocol) {
        Map<String, Object> clientConfig = mockAdminClient();

        utils.apply(client, kafka);

        // Wait for the added cluster to be configured in the context map
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> configuredContexts.values()
                    .stream()
                    .map(KafkaContext::clusterConfig)
                    .map(KafkaClusterConfig::clusterKey)
                    .anyMatch(Cache.metaNamespaceKeyFunc(kafka)::equals));

        when(oidcClients.newClient(any())).thenAnswer(a1 -> {
            OidcClient mockClient = mock(OidcClient.class);

            when(mockClient.getTokens(anyMap())).thenAnswer(a2 -> {
                return Uni.createFrom().item(new Tokens("my-access-token", null, null, null, null, null, null));
            });

            return Uni.createFrom().item(mockClient);
        });

        var cookies = authenticate("{clusterId}/session", clusterId, "my-client-id", "my-client-secret");

        whenRequesting(req -> req
                .cookies(cookies)
                .get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", is("test-kafka3"))
            .body("data.meta.authentication.method", is("oauth"))
            .body("data.meta.authentication.tokenUrl", is("https://example.com/token"));

        assertEquals(expectedProtocol, clientConfig.get(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
        assertEquals("OAUTHBEARER", clientConfig.get(SaslConfigs.SASL_MECHANISM));
        assertEquals(JaasClientOauthLoginCallbackHandler.class.getName(),
                clientConfig.get(SaslConfigs.SASL_LOGIN_CALLBACK_HANDLER_CLASS));
        String saslJaasConfig = String.valueOf(clientConfig.get(SaslConfigs.SASL_JAAS_CONFIG));
        assertThat(saslJaasConfig, containsString(OAuthBearerLoginModule.class.getName()));
        assertThat(saslJaasConfig, containsString("oauth.access.token=\"my-access-token\""));
    }

    @ParameterizedTest
    @CsvSource({
        "true, SASL_SSL",
        "false, SASL_PLAINTEXT"
    })
    void testDescribeClusterWithScram(boolean tls, String expectedProtocol) {
        String clusterId = UUID.randomUUID().toString();

        /*
         * Create a Kafka CR with SCRAM-SHA that proxies to kafka1
         * test-kafka3 is predefined in KafkaUnsecuredResourceManager
         */
        Kafka kafka = new KafkaBuilder(utils.buildKafkaResource("test-kafka3", clusterId, bootstrapServers,
                    new KafkaListenerAuthenticationScramSha512Builder().build()))
                .editSpec()
                    .editKafka()
                    .editMatchingListener(l -> "listener0".equals(l.getName()))
                        .withTls(tls)
                    .endListener()
                .endKafka()
                .endSpec()
                .build();

        Map<String, Object> clientConfig = mockAdminClient();

        utils.apply(client, kafka);

        // Wait for the added cluster to be configured in the context map
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> configuredContexts.values()
                    .stream()
                    .map(KafkaContext::clusterConfig)
                    .map(KafkaClusterConfig::clusterKey)
                    .anyMatch(Cache.metaNamespaceKeyFunc(kafka)::equals));

        var cookies = authenticate("{clusterId}/session", clusterId, "my-user", "my-password");

        whenRequesting(req -> req
                .cookies(cookies)
                .get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", is("test-kafka3"))
            .body("data.meta.authentication.method", is("basic"));

        assertEquals(expectedProtocol, clientConfig.get(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
        assertEquals("SCRAM-SHA-512", clientConfig.get(SaslConfigs.SASL_MECHANISM));
        String saslJaasConfig = String.valueOf(clientConfig.get(SaslConfigs.SASL_JAAS_CONFIG));
        assertThat(saslJaasConfig, containsString(ScramLoginModule.class.getName()));
        assertThat(saslJaasConfig, containsString("username=\"my-user\""));
        assertThat(saslJaasConfig, containsString("password=\"my-password\""));
    }

    @Test
    /*
     * Tests with metrics enabled are in KafkaClustersResourceMetricsIT
     */
    void testDescribeClusterWithMetricsNotEnabled() {
        whenRequesting(req -> req
                .param("fields[" + KafkaCluster.API_TYPE + "]", "name,metrics")
                .get("{clusterId}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", equalTo("test-kafka1"))
            .body("data.attributes", hasEntry(is("metrics"), nullValue()));
    }

    @ParameterizedTest
    @CsvSource({
        "true",
        "false"
    })
    void testPatchClusterReconciliationPaused(Boolean paused) {
        whenRequesting(req -> req.get("{clusterId}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", is("test-kafka1"))
            .body("data.meta", not(hasKey("reconciliationPaused")));

        whenRequesting(req -> req
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON)
                .body(Json.createObjectBuilder()
                        .add("data", Json.createObjectBuilder()
                                .add("id", clusterId1)
                                .add("type", io.streamshub.console.api.model.KafkaCluster.API_TYPE)
                                .add("meta", Json.createObjectBuilder()
                                        .add("reconciliationPaused", paused))
                                .add("attributes", Json.createObjectBuilder()))
                        .build()
                        .toString())
                .patch("{clusterId1}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.meta.reconciliationPaused", is(paused))
            .body("data.attributes.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.attributes.clusterType", is("kafka"));

        Kafka kafkaCR = client.resources(Kafka.class)
            .inNamespace("default")
            .withName("test-kafka1")
            .get();

        assertEquals(paused.toString(), kafkaCR.getMetadata().getAnnotations().get(ResourceAnnotations.ANNO_STRIMZI_IO_PAUSE_RECONCILIATION));
        // Test custom annotation was untouched
        assertEquals("value-1", kafkaCR.getMetadata().getAnnotations().get("x-custom-annotation"));

        whenRequesting(req -> req
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON)
                .body(Json.createObjectBuilder()
                        .add("data", Json.createObjectBuilder()
                                .add("id", clusterId1)
                                .add("type", io.streamshub.console.api.model.KafkaCluster.API_TYPE)
                                .add("meta", Json.createObjectBuilder()) // reconciliationPaused is omitted
                                .add("attributes", Json.createObjectBuilder()))
                        .build()
                        .toString())
                .patch("{clusterId1}", clusterId1))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.meta", not(hasKey("reconciliationPaused")));

        kafkaCR = client.resources(Kafka.class)
                .inNamespace("default")
                .withName("test-kafka1")
                .get();

        assertNull(kafkaCR.getMetadata().getAnnotations().get(ResourceAnnotations.ANNO_STRIMZI_IO_PAUSE_RECONCILIATION));
        // Test custom annotation was untouched
        assertEquals("value-1", kafkaCR.getMetadata().getAnnotations().get("x-custom-annotation"));
    }

    @ParameterizedTest
    @CsvSource({
        "true ,      , 3.6.0, 3.6.0",  // status is null due to paused reconciliation, fallback to spec
        "false, 3.5.0, 3.6.0, 3.5.0" // status is present, use it
    })
    void testKafkaVersionWhenReconciliationPaused(
            boolean paused,
            String statusKafkaVersion,
            String specKafkaVersion,
            String expectedVersion) {
        String clusterId = UUID.randomUUID().toString();

        /*
         * Create a Kafka CR that proxies to kafka1.
         * test-kafka3 is predefined in KafkaUnsecuredResourceManager
         */
        Kafka kafka = new KafkaBuilder(utils.buildKafkaResource("test-kafka3", clusterId, bootstrapServers))
                .editSpec()
                    .editKafka()
                        .withVersion(specKafkaVersion)
                    .endKafka()
                .endSpec()
                .editStatus()
                    .withKafkaVersion(statusKafkaVersion)
                .endStatus()
                .build();
        utils.apply(client, kafka);
        // Wait for the added cluster to be configured in the context map
        await().atMost(10, TimeUnit.SECONDS)
            .until(() -> configuredContexts.values()
                    .stream()
                    .map(KafkaContext::clusterConfig)
                    .map(KafkaClusterConfig::clusterKey)
                    .anyMatch(Cache.metaNamespaceKeyFunc(kafka)::equals));
        whenRequesting(req -> req
            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON)
            .body(Json.createObjectBuilder()
                    .add("data", Json.createObjectBuilder()
                             .add("id", clusterId)
                            .add("type", io.streamshub.console.api.model.KafkaCluster.API_TYPE)
                            .add("meta", Json.createObjectBuilder()
                                    .add("reconciliationPaused", paused))
                            .add("attributes", Json.createObjectBuilder()))
                    .build()
                    .toString())
            .patch("{clusterId1}", clusterId))
        .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.meta.reconciliationPaused", is(paused));
        whenRequesting(req -> req.get("{clusterId}", clusterId))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.kafkaVersion", is(expectedVersion));
    }
}

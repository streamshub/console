package io.streamshub.console.api.security;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.PathSegment;
import jakarta.ws.rs.core.UriInfo;

import org.apache.kafka.common.errors.UnknownTopicIdException;
import org.jboss.logging.Logger;

import io.streamshub.console.api.ClientFactory;
import io.streamshub.console.api.model.Group;
import io.streamshub.console.api.model.kafkaproxy.Proxy;
import io.streamshub.console.api.model.kafkaproxy.ProxyFilter;
import io.streamshub.console.api.service.TopicDescribeService;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.config.security.ResourceTypes;
import io.streamshub.console.config.security.ResourceTypes.Kafka;

import io.quarkus.security.identity.SecurityIdentity;

@Authorized
@Priority(1)
@Interceptor
@Dependent
public class AuthorizationInterceptor {

    @Inject
    Logger logger;

    @Inject
    Map<String, KafkaContext> contexts;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    UriInfo requestUri;

    @Inject
    TopicDescribeService topicDescribe;

    @AroundInvoke
    Object authorize(InvocationContext context) throws Exception {
        ResourcePrivilege authz = context.getMethod().getAnnotation(ResourcePrivilege.class);
        var requiredPermission = getRequiredPermission(authz);

        boolean allow = securityIdentity.checkPermission(requiredPermission)
                .subscribeAsCompletionStage()
                .join();

        if (!allow) {
            throw new ForbiddenException("Access denied");
        }

        return context.proceed();
    }

    /**
     * Pull the resource type and resource name from the request URI path to be used
     * to determine authorization. The path is transformed as follows.
     *
     * <p>
     * Given a resource path `/api/kafkas/xyz/topics/abc/records`:
     *
     * <ol>
     * <li>Skip the leading `/api` segment
     * <li>Append segments `kafkas/xyz/topics` to the resource type
     * <li>Use segment `abc` as the resource name
     * <li>Append segment `/records` to the resource type
     * </ol>
     *
     * <p>
     * For a principal to be authorized to access the resource, they must be a member
     * of a role with access to `kafkas` `xyz` (named or all `kafkas`), and further
     * with access to resource `topics/records` `abc` (named or all `topics/records`).
     *
     * @param resource target resource type builder
     * @param resourceNames collection to hold the resource name
     */
    private ConsolePermission getRequiredPermission(ResourcePrivilege authz) {
        var segments = requestUri.getPathSegments();
        var segmentCount = segments.size();

        // Path prefix `/api` is not in the segments due to configuration
        // quarkus.rest.path=/api.
        String rootResource = segments.get(0).getPath();

        String resource = rootResource;
        String resourceDisplay = null;
        AtomicReference<String> resourceName = new AtomicReference<>();
        String resourceNameDisplay = null;

        if (ResourceTypes.Global.KAFKAS.value().equals(rootResource)) {
            if (segmentCount > 1) {
                String kafkaId = segments.get(1).getPath();
                KafkaContext ctx = Optional.ofNullable(contexts.get(kafkaId))
                        .orElseThrow(() -> ClientFactory.NO_SUCH_KAFKA.apply(kafkaId));

                /*
                 * For URLs like `/api/kafkas/123`, the Kafka ID is the resource name
                 * and is configured at the top-level `security` key in the console's
                 * configuration. Otherwise, the Kafka ID is appended to the resource
                 * path and the configuration originates from the Kafka-level `security`
                 * key, scoped to the Kafka cluster under which it is specified.
                 */
                if (segmentCount > 2) {
                    StringBuilder resourceBuilder = new StringBuilder();
                    setKafkaResource(resourceBuilder, segments, resourceName);
                    String rawResource = resourceBuilder.toString();
                    resource = ctx.securityResourcePath(rawResource);
                    resourceDisplay = ctx.auditDisplayResourcePath(rawResource);
                } else {
                    resourceName.set(kafkaId);
                    resourceNameDisplay = ctx.clusterConfig().clusterKey();
                }
            }
        } else {
            if (segmentCount > 1) {
                String name = segments.get(1).getPath();

                if (ResourceTypes.Global.PROXIES.value().equals(rootResource)) {
                    name = Proxy.authzName(name);
                }

                resourceName.set(name);
            }
        }

        return new ConsolePermissionRequired(
                resource,
                resourceDisplay,
                resourceName.get(),
                resourceNameDisplay,
                authz.value()
        );
    }

    private void setKafkaResource(StringBuilder resource, List<PathSegment> segments, AtomicReference<String> resourceName) {
        var segmentCount = segments.size();
        UnaryOperator<String> converter = UnaryOperator.identity();

        /*
         * Only the segments up to the sub-resource type (e.g. `topics/records`) are part
         * of the resource type, any further segments (e.g. the partition and offset of a
         * single record) identify an instance within the sub-resource and are ignored.
         */
        for (int s = 2; s < segmentCount && s <= 4; s++) {
            String segment = segments.get(s).getPath();

            if (s == 3) {
                resourceName.set(converter.apply(segment));
            } else {
                if (s == 2) {
                    switch (ResourceTypes.forValue(segment, Kafka.class)) {
                        case FILTERS:
                            converter = ProxyFilter::nameFromId;
                            break;
                        case GROUPS:
                            converter = Group::decodeGroupId;
                            break;
                        case REBALANCES:
                            converter = this::rebalanceName;
                            break;
                        case TOPICS:
                            converter = this::topicName;
                            break;
                        default:
                            break;
                    }
                }
                if (!resource.isEmpty()) {
                    resource.append('/');
                }
                resource.append(segment);
            }
        }
    }

    /**
     * Attempt to cross-reference the topic ID to the topic name which is used to
     * configure topic-level authorization.
     */
    private String topicName(String topicId) {
        return topicDescribe.topicNameForId(topicId).toCompletableFuture().join()
            .orElseThrow(() -> new UnknownTopicIdException("No such topic: " + topicId));
    }

    /**
     * Extract the Kafka Rebalance name from the encoded rebalanceId.
     */
    private String rebalanceName(String rebalanceId) {
        String decodedId = new String(Base64.getUrlDecoder().decode(rebalanceId));
        String[] idElements = decodedId.split("/");

        if (idElements.length != 2) {
            throw new NotFoundException("No such rebalance: " + rebalanceId);
        }

        return idElements[1];
    }
}

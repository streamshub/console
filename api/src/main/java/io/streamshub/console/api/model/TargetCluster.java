package io.streamshub.console.api.model;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import io.streamshub.console.api.model.jsonapi.JsonApiError;

@Schema(description = "A Kafka cluster behind a virtual cluster: a Kroxylicious KafkaService that the VirtualKafkaCluster targets.")
public record TargetCluster(
        @Schema(description = "Namespace of the KafkaService.")
        String namespace,
        @Schema(description = "Name of the KafkaService.")
        String name,
        @Schema(implementation = Object.class, nullable = true, oneOf = { String.class, JsonApiError.class },
                description = """
                    The id of the console Kafka cluster behind the KafkaService (as used in /api/kafkas/{clusterId}), \
                    when there is one and the user may view it; null otherwise; an error when the console \
                    could not read the KafkaService.
                    """)
        Either<String, JsonApiError> clusterId) {

    public static JsonApiError error(String status, String title, String detail) {
        JsonApiError error = new JsonApiError(title, detail, null);
        error.setStatus(status);
        error.addMeta("type", "error");
        return error;
    }
}

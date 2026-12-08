package io.streamshub.console.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

@JsonInclude(value = Include.NON_NULL)
public record Condition(
        String status,
        String reason,
        String message,
        String type,
        String lastTransitionTime) {

    public Condition(io.strimzi.api.kafka.model.common.Condition condition) {
        this(condition.getStatus(),
            condition.getReason(),
            condition.getMessage(),
            condition.getType(),
            condition.getLastTransitionTime());
    }

    public Condition(io.kroxylicious.kubernetes.api.common.Condition condition) {
        this(condition.getStatus() == null ? null : condition.getStatus().getValue(),
            condition.getReason(),
            condition.getMessage(),
            condition.getType() == null ? null : condition.getType().getValue(),
            condition.getLastTransitionTime() == null ? null : condition.getLastTransitionTime().toString());
    }

}

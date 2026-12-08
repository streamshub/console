package io.streamshub.console.kafka.systemtest;

/**
 * Autodiscovery disabled (no {@code autodiscovery} block), used to prove the opt-in gate: a
 * KafkaProxy that exists in the cluster is not exposed through the API.
 */
public class AutodiscoveryDisabledProfile extends AutodiscoveryTestProfile {

    @Override
    protected String configResource() {
        return "/config-proxy-disabled.yaml";
    }
}

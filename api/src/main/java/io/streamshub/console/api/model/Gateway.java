package io.streamshub.console.api.model;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(description = "An address a virtual cluster is exposed on: a Kroxylicious ingress, as reported in the VirtualKafkaCluster's status.")
public record Gateway(
        @Schema(description = "The ingress name.")
        String name,
        @Schema(description = "The protocol clients use to connect.", enumeration = { "TCP", "TLS" })
        String protocol,
        @Schema(nullable = true, description = "The bootstrap address clients connect to; null while the proxy has not reported it.")
        String bootstrapServer) {

    public static Gateway fromIngress(io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.Ingresses ingress) {
        return new Gateway(ingress.getName(),
                ingress.getProtocol() == null ? null : ingress.getProtocol().getValue(),
                ingress.getBootstrapServer());
    }
}

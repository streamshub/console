package io.streamshub.console.api.v1alpha1.spec;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.streamshub.console.api.v1alpha1.spec.authentication.Authentication;

import io.fabric8.generator.annotation.Required;
import io.sundr.builder.annotations.Buildable;

@Buildable(editableEnabled = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SchemaRegistry {

    @Required
    @JsonPropertyDescription("""
            Name of the Apicurio Registry. The name may be referenced by Kafka clusters \
            configured in the console to indicate that a particular registry is to be \
            used for message deserialization when browsing topics within that cluster.
            """)
    private String name;

    @Required
    @JsonPropertyDescription("URL of the Apicurio Registry server API.")
    private String url;

    @JsonPropertyDescription("""
            Trust store configuration for when the schema registry uses \
            TLS certificates signed by an unknown CA.
            """)
    private TrustStore trustStore;

    @JsonPropertyDescription("""
            TLS protocols (e.g. `TLSv1.3`) enabled for connections to the schema \
            registry. When not set, the protocols from `spec.clientTls` are used.
            """)
    private List<String> protocols;

    @JsonPropertyDescription("""
            TLS named groups (key exchange schemes, e.g. `X25519MLKEM768`) enabled for \
            connections to the schema registry. When not set, the named groups from \
            `spec.clientTls` are used.
            """)
    private List<String> namedGroups;

    private Authentication authentication;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public TrustStore getTrustStore() {
        return trustStore;
    }

    public void setTrustStore(TrustStore trustStore) {
        this.trustStore = trustStore;
    }

    public List<String> getProtocols() {
        return protocols;
    }

    public void setProtocols(List<String> protocols) {
        this.protocols = protocols;
    }

    public List<String> getNamedGroups() {
        return namedGroups;
    }

    public void setNamedGroups(List<String> namedGroups) {
        this.namedGroups = namedGroups;
    }

    public Authentication getAuthentication() {
        return authentication;
    }

    public void setAuthentication(Authentication authentication) {
        this.authentication = authentication;
    }
}

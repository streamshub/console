package io.streamshub.console.api.v1alpha1.spec;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import io.sundr.builder.annotations.Buildable;

@Buildable(editableEnabled = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ClientTls {

    @JsonProperty("protocols")
    @JsonPropertyDescription("""
            TLS protocols (e.g. `TLSv1.3`) enabled for outbound connections made by the \
            Console that do not specify their own `protocols`.
            """)
    private List<String> protocols;

    @JsonProperty("namedGroups")
    @JsonPropertyDescription("""
            TLS named groups (key exchange schemes, e.g. `X25519MLKEM768`) enabled for \
            outbound connections made by the Console that do not specify their own \
            `namedGroups`. Use hybrid post-quantum groups, together with `protocols` \
            limited to `TLSv1.3`, to enforce post-quantum key exchange.
            """)
    private List<String> namedGroups;

    @JsonProperty("trustStore")
    @JsonPropertyDescription("""
            Trust store used to verify TLS connections for outbound connections made by \
            the Console that do not specify their own `trustStore`.
            """)
    private TrustStore trustStore;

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

    public TrustStore getTrustStore() {
        return trustStore;
    }

    public void setTrustStore(TrustStore trustStore) {
        this.trustStore = trustStore;
    }
}

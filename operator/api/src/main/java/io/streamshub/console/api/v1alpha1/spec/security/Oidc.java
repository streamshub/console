package io.streamshub.console.api.v1alpha1.spec.security;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.streamshub.console.api.v1alpha1.spec.TrustStore;
import io.streamshub.console.api.v1alpha1.spec.Value;

import io.fabric8.generator.annotation.Required;
import io.sundr.builder.annotations.Buildable;

@Buildable(editableEnabled = false)
public class Oidc {

    @Required
    private String authServerUrl;
    private String issuer;
    @Required
    private String clientId;
    private Value clientSecret;
    private String scopes;

    @JsonPropertyDescription("""
            Trust store configuration for when the OIDC provider uses \
            TLS certificates signed by an unknown CA.
            """)
    private TrustStore trustStore;

    @JsonPropertyDescription("""
            TLS protocols (e.g. `TLSv1.3`) enabled for connections to the OIDC \
            provider. When not set, the protocols from `spec.clientTls` are used.
            """)
    private List<String> protocols;

    @JsonPropertyDescription("""
            TLS named groups (key exchange schemes, e.g. `X25519MLKEM768`) enabled for \
            connections to the OIDC provider. When not set, the named groups from \
            `spec.clientTls` are used.
            """)
    private List<String> namedGroups;

    @JsonPropertyDescription("""
            Whether Proof Key for Code Exchange (PKCE) is required. PKCE \
            minimizes the risk of authorization code interception.

            See https://datatracker.ietf.org/doc/html/rfc7636 for more information.
            """)
    private Boolean pkceRequired;

    public String getAuthServerUrl() {
        return authServerUrl;
    }

    public void setAuthServerUrl(String authServerUrl) {
        this.authServerUrl = authServerUrl;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public Value getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(Value clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getScopes() {
        return scopes;
    }

    public void setScopes(String scopes) {
        this.scopes = scopes;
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

    public Boolean isPkceRequired() {
        return pkceRequired;
    }

    public void setPkceRequired(Boolean pkceRequired) {
        this.pkceRequired = pkceRequired;
    }
}

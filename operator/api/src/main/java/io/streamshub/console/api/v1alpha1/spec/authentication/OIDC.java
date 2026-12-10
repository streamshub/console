package io.streamshub.console.api.v1alpha1.spec.authentication;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.streamshub.console.api.v1alpha1.spec.TrustStore;
import io.streamshub.console.api.v1alpha1.spec.Value;

import io.fabric8.generator.annotation.Required;
import io.sundr.builder.annotations.Buildable;

@Buildable(editableEnabled = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OIDC {

    /**
     * Determines whether the client Id and secret are passed via HTTP Basic or as
     * POST form parameters.
     */
    public enum Method {
        BASIC, POST;

        @JsonCreator
        public static Method forValue(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }
    }

    public enum GrantType {
        CLIENT, PASSWORD;

        @JsonCreator
        public static GrantType forValue(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }
    }

    private String authServerUrl;
    private String tokenPath;
    @Required
    private String clientId;
    private Value clientSecret;
    private Method method;
    private List<String> scopes;
    private Boolean absoluteExpiresIn;
    private GrantType grantType;
    private Map<String, String> grantOptions;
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

    public String getAuthServerUrl() {
        return authServerUrl;
    }

    public void setAuthServerUrl(String authServerUrl) {
        this.authServerUrl = authServerUrl;
    }

    public String getTokenPath() {
        return tokenPath;
    }

    public void setTokenPath(String tokenPath) {
        this.tokenPath = tokenPath;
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

    public Method getMethod() {
        return method;
    }

    public void setMethod(Method method) {
        this.method = method;
    }

    public List<String> getScopes() {
        return scopes;
    }

    public void setScopes(List<String> scopes) {
        this.scopes = scopes;
    }

    public Boolean isAbsoluteExpiresIn() {
        return absoluteExpiresIn;
    }

    public void setAbsoluteExpiresIn(Boolean absoluteExpiresIn) {
        this.absoluteExpiresIn = absoluteExpiresIn;
    }

    public GrantType getGrantType() {
        return grantType;
    }

    public void setGrantType(GrantType grantType) {
        this.grantType = grantType;
    }

    public Map<String, String> getGrantOptions() {
        return grantOptions;
    }

    public void setGrantOptions(Map<String, String> grantOptions) {
        this.grantOptions = grantOptions;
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
}

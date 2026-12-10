package io.streamshub.console.config.security;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import io.streamshub.console.config.TrustStoreConfig;
import io.streamshub.console.config.Trustable;

import io.sundr.builder.annotations.Buildable;

@JsonInclude(Include.NON_NULL)
@Buildable(editableEnabled = false)
public class OidcConfig implements Trustable {

    public static final String NAME = "auth-server";

    private String tenantId = "streamshub-console";
    @NotBlank
    private String authServerUrl;
    private String issuer;
    @NotBlank
    private String clientId;
    private String clientSecret;
    private String scopes;
    @Valid
    private TrustStoreConfig trustStore;
    private List<@NotBlank String> protocols;
    private List<@NotBlank String> namedGroups;
    private Boolean pkceRequired;
    private String stateSecret;
    /**
     * Secret used to encrypt the user session cookie. When not set, Quarkus
     * generates a key that is not shared between replicas or restarts, causing
     * existing session cookies to become invalid.
     */
    private String sessionSecret;
    private Boolean forceRedirectHttpsScheme;
    /**
     * Whether the discovered OIDC endpoints used by the Console itself should be
     * overridden with the scheme, user info, host, and port of the
     * {@link #authServerUrl}. This is useful, for example, when the Console will
     * access the OIDC provider using a Kubernetes service while the end user will
     * access the provider using a public ingress/route domain.
     */
    private Boolean overrideDiscoveredEndpoints;

    @Override
    @JsonIgnore
    public String getName() {
        // OidcConfig is a special case Trustable - there will be at most
        // one instance, so we hard-code a name.
        return NAME;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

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

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getScopes() {
        return scopes;
    }

    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    public TrustStoreConfig getTrustStore() {
        return trustStore;
    }

    public void setTrustStore(TrustStoreConfig trustStore) {
        this.trustStore = trustStore;
    }

    @Override
    public List<String> getProtocols() {
        return protocols;
    }

    public void setProtocols(List<String> protocols) {
        this.protocols = protocols;
    }

    @Override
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

    public String getStateSecret() {
        return stateSecret;
    }

    public void setStateSecret(String stateSecret) {
        this.stateSecret = stateSecret;
    }

    public String getSessionSecret() {
        return sessionSecret;
    }

    public void setSessionSecret(String sessionSecret) {
        this.sessionSecret = sessionSecret;
    }

    public Boolean isForceRedirectHttpsScheme() {
        return forceRedirectHttpsScheme;
    }

    public void setForceRedirectHttpsScheme(Boolean forceRedirectHttpsScheme) {
        this.forceRedirectHttpsScheme = forceRedirectHttpsScheme;
    }

    public Boolean isOverrideDiscoveredEndpoints() {
        return overrideDiscoveredEndpoints;
    }

    public void setOverrideDiscoveredEndpoints(Boolean overrideDiscoveredEndpoints) {
        this.overrideDiscoveredEndpoints = overrideDiscoveredEndpoints;
    }
}

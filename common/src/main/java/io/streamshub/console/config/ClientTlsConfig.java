package io.streamshub.console.config;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.sundr.builder.annotations.Buildable;

/**
 * Default TLS settings applied to outbound client connections made by the
 * Console (Kafka Connect, metrics sources, schema registries, and OIDC
 * providers). Each field is used only when the individual connection does not
 * specify its own value.
 */
@Buildable(editableEnabled = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ClientTlsConfig {

    private List<@NotBlank String> protocols;

    private List<@NotBlank String> namedGroups;

    @Valid
    private TrustStoreConfig trustStore;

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

    public TrustStoreConfig getTrustStore() {
        return trustStore;
    }

    public void setTrustStore(TrustStoreConfig trustStore) {
        this.trustStore = trustStore;
    }
}

package io.streamshub.console.config;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import io.sundr.builder.annotations.Buildable;

@JsonInclude(Include.NON_NULL)
@Buildable(editableEnabled = false)
public class AutodiscoveryConfig {

    public static final String ALL_NAMESPACES = "*";

    static final String NAMESPACE_NAME_PATTERN = "\\*|[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?";
    static final String INVALID_NAMESPACE_MESSAGE =
            "Autodiscovery `namespaces` entries must be valid Kubernetes namespace names or `*`";

    private List<@NotBlank @Pattern(regexp = NAMESPACE_NAME_PATTERN, message = INVALID_NAMESPACE_MESSAGE) String> namespaces = new ArrayList<>();

    @JsonIgnore
    public boolean isEnabled() {
        return namespaces != null && !namespaces.isEmpty();
    }

    @JsonIgnore
    @AssertTrue(message = "Autodiscovery `namespaces` must specify either the `*` wildcard alone or a list of specific namespaces")
    public boolean isWildcardSoleEntryWhenPresent() {
        if (namespaces == null || namespaces.size() <= 1) {
            return true;
        }
        return namespaces.stream().noneMatch(ALL_NAMESPACES::equals);
    }

    @JsonIgnore
    @AssertTrue(message = "Autodiscovery `namespaces` entries must be unique")
    public boolean hasUniqueNamespaces() {
        if (namespaces == null) {
            return true;
        }
        return namespaces.stream().distinct().count() == namespaces.size();
    }

    public List<String> getNamespaces() {
        return namespaces;
    }

    public void setNamespaces(List<String> namespaces) {
        this.namespaces = namespaces;
    }
}

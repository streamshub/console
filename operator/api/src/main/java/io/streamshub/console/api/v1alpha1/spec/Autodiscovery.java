package io.streamshub.console.api.v1alpha1.spec;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import io.sundr.builder.annotations.Buildable;

@Buildable(editableEnabled = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Autodiscovery {

    @JsonPropertyDescription("""
            Namespaces to watch for Kubernetes custom resources in order to automatically
            discover and expose them via the console API. Kroxylicious `KafkaProxy` resources
            are currently the only supported kind. Specify `*` to watch all namespaces, or a
            list of specific namespace names. Absent or empty disables autodiscovery (opt-in).
            """)
    private List<String> namespaces = new ArrayList<>();

    public List<String> getNamespaces() {
        return namespaces;
    }

    public void setNamespaces(List<String> namespaces) {
        this.namespaces = namespaces;
    }
}

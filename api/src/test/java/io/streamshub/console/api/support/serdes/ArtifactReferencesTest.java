package io.streamshub.console.api.support.serdes;

import java.util.Base64;

import jakarta.ws.rs.NotFoundException;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.apicurio.registry.resolver.strategy.ArtifactReference;
import io.streamshub.console.support.InvalidResourceIdException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArtifactReferencesTest {

    ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void testToAndFromSchemaIdRoundtrip() {
        ArtifactReference reference = ArtifactReference.builder()
                .globalId(12345L)
                .contentId(67890L)
                .groupId("my-group")
                .artifactId("my-artifact")
                .version("1.0.0")
                .build();

        String schemaId = ArtifactReferences.toSchemaId(reference, objectMapper);
        assertNotNull(schemaId);

        ArtifactReference restored = ArtifactReferences.fromSchemaId(schemaId, objectMapper);
        assertEquals(12345L, restored.getGlobalId());
        assertEquals(67890L, restored.getContentId());
        assertEquals("my-group", restored.getGroupId());
        assertEquals("my-artifact", restored.getArtifactId());
        assertEquals("1.0.0", restored.getVersion());
    }

    @Test
    void testFromSchemaIdWithInvalidBase64() {
        assertThrows(InvalidResourceIdException.class,
                () -> ArtifactReferences.fromSchemaId("invalid-base64!!!", objectMapper));
        assertThrows(InvalidResourceIdException.class,
                () -> ArtifactReferences.fromSchemaId("a", objectMapper));
    }

    @Test
    void testFromSchemaIdWithInvalidJson() {
        // Valid Base64url, but payload is not a valid JSON object
        String invalidJson = Base64.getUrlEncoder().encodeToString("not-a-json-object".getBytes());
        assertThrows(NotFoundException.class,
                () -> ArtifactReferences.fromSchemaId(invalidJson, objectMapper));
    }
}

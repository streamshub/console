package io.streamshub.console.api.model.kafkaproxy;

import jakarta.ws.rs.NotFoundException;

import org.junit.jupiter.api.Test;

import io.streamshub.console.support.Identifiers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProxyAuthzNameTest {

    @Test
    void testAuthzNameFromNamespaceAndName() {
        assertEquals("prod/proxy-a", Proxy.authzName("prod", "proxy-a"));
    }

    @Test
    void testAuthzNameDecodesEncodedId() {
        String id = Identifiers.encode("", "prod", "proxy-a");

        assertEquals("prod/proxy-a", Proxy.authzName(id));
    }

    @Test
    void testAuthzNameRejectsIdWithOnePart() {
        String id = Identifiers.encode("", "prod");

        assertThrows(NotFoundException.class, () -> Proxy.authzName(id));
    }

    @Test
    void testAuthzNameRejectsIdWithThreeParts() {
        String id = Identifiers.encode("", "prod", "proxy-a", "extra");

        assertThrows(NotFoundException.class, () -> Proxy.authzName(id));
    }
}

package io.streamshub.console.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IdentifiersTest {

    @Test
    void testDecodeValidIdentifier() {
        String encoded = Identifiers.encode("my-resource");

        String[] decoded = Identifiers.decode(encoded);

        assertArrayEquals(new String[] {"my-resource"}, decoded);
    }

    @Test
    void testDecodeInvalidIdentifiers() {
        for (String value : new String[] {"a", "!!!", "%%%", ",", ""}) {
            assertThrows(InvalidResourceIdException.class, () -> Identifiers.decode(value),
                    "Expected invalid identifier to be rejected: " + value);
        }
    }
}

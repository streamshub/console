package io.streamshub.console.api.model.kafkaproxy;

import jakarta.ws.rs.NotFoundException;

import org.junit.jupiter.api.Test;

import io.streamshub.console.support.Identifiers;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyFilterTest {

    @Test
    void testIdRoundTrip() {
        String id = ProxyFilter.id("ns1", "acl-rules");

        assertArrayEquals(new String[]{"ns1", "acl-rules"}, ProxyFilter.decodeId(id));
        assertEquals("acl-rules", ProxyFilter.nameFromId(id));
    }

    @Test
    void testDecodeIdOfSinglePartIdThrowsNotFound() {
        assertThrows(NotFoundException.class, () -> ProxyFilter.decodeId(Identifiers.encode("x")));
    }

    @Test
    void testDecodeIdOfNonBase64ThrowsNotFound() {
        assertThrows(NotFoundException.class, () -> ProxyFilter.decodeId("%%%"));
    }

    @Test
    void testRestrictedEntry() {
        ProxyFilter filter = ProxyFilter.restricted(1);

        assertThat(filter.getId(), is("restricted-1"));
        assertThat(filter.name(), nullValue());
        assertThat(filter.filterType(), nullValue());
        assertThat(filter.manifest(), nullValue());
        assertTrue(filter.restricted());
    }
}

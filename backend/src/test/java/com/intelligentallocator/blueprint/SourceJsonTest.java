package com.intelligentallocator.blueprint;

import static org.junit.jupiter.api.Assertions.*;

import com.intelligentallocator.blueprint.Blueprint.Source;
import java.util.List;
import org.junit.jupiter.api.Test;

class SourceJsonTest {
    @Test
    void aRoundTripKeepsHttpsLinksAndNothingElse() {
        String json = "[{\"title\":\"ok\",\"url\":\"https://example.org/a\",\"why\":\"w\"},{\"title\":\"bad\",\"url\":\"javascript:alert(1)\",\"why\":\"w\"},{\"title\":\"plain\",\"url\":\"http://example.org\",\"why\":\"w\"},{\"title\":\"none\",\"why\":\"w\"}]";
        List<Source> read = SourceJson.read(json);
        assertEquals(1, read.size());
        assertEquals("https://example.org/a", read.get(0).url());
    }

    @Test
    void damagedOrEmptyValuesReadAsNoLinks() {
        assertTrue(SourceJson.read(null).isEmpty());
        assertTrue(SourceJson.read("").isEmpty());
        assertTrue(SourceJson.read("{not json").isEmpty());
        assertNull(SourceJson.write(List.of()));
    }
}

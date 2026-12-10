package tools.jackson.core.unittest.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.JsonParserDelegate;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [core#1869]: JsonParserDelegate must delegate releaseBuffered()
class JsonParserDelegate1869Test extends JacksonCoreTestBase
{
    private final JsonFactory JSON_F = newStreamFactory();

    private final static String DOC = "[1]  {\"a\":2}";
    private final static String TRAILING = "  {\"a\":2}";

    @Test
    void releaseBufferedBytes() throws Exception
    {
        try (JsonParser p = new JsonParserDelegate(_byteParser())) {
            _verifyBytes(p);
        }
    }

    @Test
    void releaseBufferedChars() throws Exception
    {
        try (JsonParser p = new JsonParserDelegate(_charParser())) {
            _verifyChars(p);
        }
    }

    @Test
    void releaseBufferedBytesFiltering() throws Exception
    {
        try (JsonParser p = new FilteringParserDelegate(_byteParser(), TokenFilter.INCLUDE_ALL,
                TokenFilter.Inclusion.INCLUDE_ALL_AND_PATH, false)) {
            _verifyBytes(p);
        }
    }

    @Test
    void releaseBufferedCharsFiltering() throws Exception
    {
        try (JsonParser p = new FilteringParserDelegate(_charParser(), TokenFilter.INCLUDE_ALL,
                TokenFilter.Inclusion.INCLUDE_ALL_AND_PATH, false)) {
            _verifyChars(p);
        }
    }

    private JsonParser _byteParser() {
        return JSON_F.createParser(ObjectReadContext.empty(),
                new ByteArrayInputStream(DOC.getBytes(StandardCharsets.UTF_8)));
    }

    private JsonParser _charParser() {
        return JSON_F.createParser(ObjectReadContext.empty(), new StringReader(DOC));
    }

    private void _readArray(JsonParser p) {
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
    }

    private void _verifyBytes(JsonParser p) {
        _readArray(p);
        // char-based release not possible for byte input
        assertEquals(-1, p.releaseBuffered(new StringWriter()));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertEquals(TRAILING.length(), p.releaseBuffered(bytes));
        assertEquals(TRAILING, bytes.toString(StandardCharsets.UTF_8));
    }

    private void _verifyChars(JsonParser p) {
        _readArray(p);
        // byte-based release not possible for char input
        assertEquals(-1, p.releaseBuffered(new ByteArrayOutputStream()));
        StringWriter sw = new StringWriter();
        assertEquals(TRAILING.length(), p.releaseBuffered(sw));
        assertEquals(TRAILING, sw.toString());
    }
}

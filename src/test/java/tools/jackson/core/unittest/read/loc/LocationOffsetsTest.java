package tools.jackson.core.unittest.read.loc;

import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocationOffsetsTest extends JacksonCoreTestBase
{
    private final static boolean[] BYTES_AND_CHARS = { true, false };

    // Trivially simple unit test for basics wrt offsets
    @Test
    void simpleInitialOffsets() throws Exception
    {
        for (boolean bytes : BYTES_AND_CHARS) {
            try (JsonParser p = _createParser(bytes, "{ }")) {
                _assertStartObject(bytes, p, 0L);
            }
        }
    }

    // for [core#111]
    @Test
    void offsetWithAndWithoutInputOffset() throws Exception
    {
        // 3 spaces before, 2 after, just for padding
        byte[] b = utf8Bytes("   { }  ");
        // and then peel them off
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), b, 3, b.length - 5)) {
            _assertStartObject(true, p, 0L);
        }
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), b)) {
            _assertStartObject(true, p, 3L);
        }
    }

    // for [core#533]
    @Test
    void utf8Bom() throws Exception
    {
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), _withUtf8Bom("", "{ }"))) {
            _assertStartObject(true, p, 3L);
        }
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), _withUtf8Bom("", "   { }"))) {
            _assertStartObject(true, p, 6L);
        }
        // and with input offset: offsets relative to it (but including BOM)
        byte[] b = _withUtf8Bom("xx", "   { }  ");
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), b, 2, b.length - 4)) {
            _assertStartObject(true, p, 6L);
        }
    }

    // for [core#229]
    @Test
    void offsetInArrays() throws Exception
    {
        for (boolean bytes : BYTES_AND_CHARS) {
            try (JsonParser p = _createParser(bytes, "  [10, 251,\n   3  ]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 2L, 1, 3);
                _assertLocation(bytes, p.currentLocation(), 3L, 1, 4);

                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 3L, 1, 4);
                assertEquals(10, p.getIntValue()); // just to ensure read proceeds to end
                // 2-digits so
                _assertLocation(bytes, p.currentLocation(), 5L, 1, 6);

                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 7L, 1, 8);
                assertEquals(251, p.getIntValue()); // just to ensure read proceeds to end
                _assertLocation(bytes, p.currentLocation(), 10L, 1, 11);

                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 15L, 2, 4);
                assertEquals(3, p.getIntValue());
                _assertLocation(bytes, p.currentLocation(), 16L, 2, 5);

                assertToken(JsonToken.END_ARRAY, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 18L, 2, 7);
                _assertLocation(bytes, p.currentLocation(), 19L, 2, 8);
            }
        }
    }

    // for [core#37]
    @Test
    void offsetWithObjectFields() throws Exception
    {
        for (boolean bytes : BYTES_AND_CHARS) {
            try (JsonParser p = _createParser(bytes,
                    "{\"f1\":\"v1\",\"f2\":{\"f3\":\"v3\"},\"f4\":[true,false],\"f5\":5}")) {
                //    1      6      11    16 17    22      28    33 34 39      46    51
                assertToken(JsonToken.START_OBJECT, p.nextToken());

                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                _assertTokenOffset(bytes, p, 1L);
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                _assertTokenOffset(bytes, p, 6L);

                assertEquals("f2", p.nextName());
                _assertTokenOffset(bytes, p, 11L);
                assertToken(JsonToken.START_OBJECT, p.nextValue());
                _assertTokenOffset(bytes, p, 16L);

                assertEquals("f3", p.nextName());
                _assertTokenOffset(bytes, p, 17L);
                assertToken(JsonToken.VALUE_STRING, p.nextValue());
                _assertTokenOffset(bytes, p, 22L);
                assertToken(JsonToken.END_OBJECT, p.nextToken());

                assertEquals("f4", p.nextName());
                _assertTokenOffset(bytes, p, 28L);
                assertToken(JsonToken.START_ARRAY, p.nextValue());
                _assertTokenOffset(bytes, p, 33L);

                assertToken(JsonToken.VALUE_TRUE, p.nextValue());
                _assertTokenOffset(bytes, p, 34L);

                assertToken(JsonToken.VALUE_FALSE, p.nextValue());
                _assertTokenOffset(bytes, p, 39L);
                assertToken(JsonToken.END_ARRAY, p.nextToken());

                assertEquals("f5", p.nextName());
                _assertTokenOffset(bytes, p, 46L);
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                _assertTokenOffset(bytes, p, 51L);
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    @Test
    void withLazyStringRead() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[\"text\"]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals(1, p.currentLocation().getLineNr());
                if (mode == MODE_DATA_INPUT) {
                    // DataInput-backed reader does not track column, so cannot
                    // verify much; but force finishToken() regardless
                    p.finishToken();
                    assertEquals("text", p.getString());
                    continue;
                }
                // initially location pointing to first character
                assertEquals(3, p.currentLocation().getColumnNr());
                p.finishToken();
                // but will move once we force reading
                assertEquals(8, p.currentLocation().getColumnNr());
                // and no change if we call again (but is ok to call)
                p.finishToken();
                assertEquals(8, p.currentLocation().getColumnNr());

                // also just for fun, verify content
                assertEquals("text", p.getString());
                assertEquals(8, p.currentLocation().getColumnNr());
            }
        }
    }

    // [core#603]
    @Test
    void bigPayload() throws Exception
    {
        final String doc = "{\"key\":\"" + _generateRandomAlpha(50000) + "\"}";
        for (int mode : ALL_STREAMING_MODES) {
            final boolean bytes = (mode == MODE_INPUT_STREAM) || (mode == MODE_INPUT_STREAM_THROTTLED);
            try (JsonParser p = createParser(mode, doc)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 0L, 1, 1);
                _assertLocation(bytes, p.currentLocation(), 1L, 1, 2);

                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 1L, 1, 2);
                _assertLocation(bytes, p.currentLocation(), 8L, 1, 9);

                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                _assertLocation(bytes, p.currentTokenLocation(), 7L, 1, 8);
                _assertLocation(bytes, p.currentLocation(), 8L, 1, 9);

                p.getStringCharacters();
                _assertLocation(bytes, p.currentTokenLocation(), 7L, 1, 8);
                _assertLocation(bytes, p.currentLocation(), doc.length() - 1, 1, doc.length());
            }
        }
    }

    private JsonParser _createParser(boolean bytes, String doc) {
        return bytes ? JSON_FACTORY.createParser(ObjectReadContext.empty(), utf8Bytes(doc))
                : JSON_FACTORY.createParser(ObjectReadContext.empty(), doc.toCharArray());
    }

    // Verifies locations for START_OBJECT of "{ }" with given offset (and no linefeeds)
    private void _assertStartObject(boolean bytes, JsonParser p, long offset)
    {
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        _assertLocation(bytes, p.currentTokenLocation(), offset, 1, (int) offset + 1);
        _assertLocation(bytes, p.currentLocation(), offset + 1, 1, (int) offset + 2);
    }

    private void _assertLocation(boolean bytes, TokenStreamLocation loc, long offset, int row, int col)
    {
        assertEquals(row, loc.getLineNr());
        assertEquals(col, loc.getColumnNr());
        assertEquals(bytes ? offset : -1L, loc.getByteOffset());
        assertEquals(bytes ? -1L : offset, loc.getCharOffset());
    }

    private void _assertTokenOffset(boolean bytes, JsonParser p, long offset)
    {
        TokenStreamLocation loc = p.currentTokenLocation();
        assertEquals(bytes ? offset : -1L, loc.getByteOffset());
        assertEquals(bytes ? -1L : offset, loc.getCharOffset());
    }

    private static byte[] _withUtf8Bom(String prefix, String doc) {
        return utf8Bytes(prefix, new int[] { 0xEF, 0xBB, 0xBF }, doc);
    }

    private static String _generateRandomAlpha(int length) {
        StringBuilder sb = new StringBuilder(length);
        Random rnd = new Random(length);
        for (int i = 0; i < length; ++i) {
            // let's limit it not to include surrogate pairs:
            sb.append((char) ('A' + rnd.nextInt(26)));
        }
        return sb.toString();
    }
}

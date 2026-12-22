package tools.jackson.core.unittest.write;

import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SerializedStringWriteTest
    extends JacksonCoreTestBase
{
    final static String NAME_WITH_QUOTES = "\"name\"";
    final static String NAME_WITH_LATIN1 = "P\u00f6ll\u00f6";

    final static String VALUE_WITH_QUOTES = "\"Value\"";
    final static String VALUE2 = _generateLongName(9000);

    private final static TokenStreamFactory JSON_F = sharedStreamFactory();

    private final SerializedString quotedName = new SerializedString(NAME_WITH_QUOTES);
    private final SerializedString latin1Name = new SerializedString(NAME_WITH_LATIN1);

    @Test
    void simpleNames() throws Exception
    {
        for (boolean useBytes : new boolean[] { false, true }) {
            String json = WriteTestHelper.write(JSON_F, useBytes, this::_writeSimple);
            try (JsonParser p = createParser(JSON_F, useBytes ? MODE_INPUT_STREAM : MODE_READER, json)) {
                _verifySimple(p);
            }
        }
    }

    @Test
    void simpleValues() throws Exception
    {
        for (boolean useBytes : new boolean[] { false, true }) {
            String json = WriteTestHelper.write(JSON_F, useBytes, this::_writeSimpleValues);
            try (JsonParser p = createParser(JSON_F, useBytes ? MODE_INPUT_STREAM : MODE_READER, json)) {
                _verifySimpleValues(p);
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _writeSimple(JsonGenerator gen)
    {
        // Let's just write array of 2 objects
        gen.writeStartArray();

        gen.writeStartObject();
        gen.writeName(quotedName);
        gen.writeString("a");
        gen.writeName(latin1Name);
        gen.writeString("b");
        gen.writeEndObject();

        gen.writeStartObject();
        gen.writeName(latin1Name);
        gen.writeString("c");
        gen.writeName(quotedName);
        gen.writeString("d");
        gen.writeEndObject();

        gen.writeEndArray();
    }

    private void _writeSimpleValues(JsonGenerator gen)
    {
        // Let's just write an array of 2 objects
        gen.writeStartArray();
        gen.writeStartObject();
        gen.writeName(NAME_WITH_QUOTES);
        gen.writeString(new SerializedString(VALUE_WITH_QUOTES));
        gen.writeName(NAME_WITH_LATIN1);
        gen.writeString(VALUE2);
        gen.writeEndObject();

        gen.writeStartObject();
        gen.writeName(NAME_WITH_LATIN1);
        gen.writeString(VALUE_WITH_QUOTES);
        gen.writeName(NAME_WITH_QUOTES);
        gen.writeString(new SerializedString(VALUE2));
        gen.writeEndObject();

        gen.writeEndArray();
    }

    private void _verifySimple(JsonParser p) throws Exception
    {
        assertToken(JsonToken.START_ARRAY, p.nextToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_QUOTES, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("a", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_LATIN1, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("b", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_LATIN1, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("c", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_QUOTES, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("d", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertToken(JsonToken.END_ARRAY, p.nextToken());
        assertNull(p.nextToken());
    }

    private void _verifySimpleValues(JsonParser p) throws Exception
    {
        assertToken(JsonToken.START_ARRAY, p.nextToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_QUOTES, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(VALUE_WITH_QUOTES, p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_LATIN1, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(VALUE2, p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_LATIN1, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(VALUE_WITH_QUOTES, p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(NAME_WITH_QUOTES, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(VALUE2, p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertToken(JsonToken.END_ARRAY, p.nextToken());
        assertNull(p.nextToken());
    }

    private static String _generateLongName(int minLen)
    {
        StringBuilder sb = new StringBuilder();
        Random rnd = new Random(123);
        while (sb.length() < minLen) {
            int ch = rnd.nextInt(96);
            if (ch < 32) { // ascii (single byte)
                sb.append((char) (48 + ch));
            } else if (ch < 64) { // 2 byte
                sb.append((char) (128 + ch));
            } else { // 3 byte
                sb.append((char) (4000 + ch));
            }
        }
        return sb.toString();
    }
}

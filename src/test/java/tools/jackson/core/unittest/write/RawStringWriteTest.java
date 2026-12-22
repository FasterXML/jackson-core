package tools.jackson.core.unittest.write;

import java.io.*;
import java.util.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RawStringWriteTest extends JacksonCoreTestBase
{
    private final static JsonFactory JSON_F = sharedStreamFactory();

    /**
     * Unit test for "JsonGenerator.writeRawUTF8String()"
     */
    @Test
    void utf8RawStrings() throws Exception
    {
        // Let's create set of Strings to output; no ctrl chars as we do raw
        // 10-Dec-2026, tatu: Reduced from 750000 for faster test runs
        Random rnd = new Random(28);
        List<byte[]> strings = generateStrings(rnd, 200000, false);
        // plus enough short Strings to ensure some do not fit in remaining buffer
        for (int i = 0; i < 100; ++i) {
            strings.add(generateString(rnd, 100, false).getBytes("UTF-8"));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(16000);
        JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), out, JsonEncoding.UTF8);
        g.writeStartArray();
        for (byte[] str : strings) {
            g.writeRawUTF8String(str, 0, str.length);
        }
        g.writeEndArray();
        g.close();
        byte[] json = out.toByteArray();

        // Ok: let's verify that stuff was written out ok
        JsonParser jp = JSON_F.createParser(ObjectReadContext.empty(), json);
        assertToken(JsonToken.START_ARRAY, jp.nextToken());
        for (byte[] inputBytes : strings) {
            assertToken(JsonToken.VALUE_STRING, jp.nextToken());
            String string = jp.getString();
            byte[] outputBytes = string.getBytes("UTF-8");
            assertEquals(inputBytes.length, outputBytes.length);
            assertArrayEquals(inputBytes, outputBytes);
        }
        assertToken(JsonToken.END_ARRAY, jp.nextToken());
        jp.close();
    }

    /**
     * Unit test for "JsonGenerator.writeUTF8String()", which needs
     * to handle escaping properly
     */
    @Test
    void utf8StringsWithEscaping() throws Exception
    {
        // Let's create set of Strings to output; do include control chars too:
        // 10-Dec-2026, tatu: Reduced from 720000 for faster test runs
        List<byte[]> strings = generateStrings(new Random(28), 200000, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream(16000);
        JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), out, JsonEncoding.UTF8);
        g.writeStartArray();

        for (byte[] str : strings) {
            g.writeUTF8String(str, 0, str.length);
            g.writeRaw('\n');
        }
        g.writeEndArray();
        g.close();
        byte[] json = out.toByteArray();

        // Ok: let's verify that stuff was written out ok
        JsonParser jp = JSON_F.createParser(ObjectReadContext.empty(), json);
        assertToken(JsonToken.START_ARRAY, jp.nextToken());
        for (byte[] inputBytes : strings) {
            assertToken(JsonToken.VALUE_STRING, jp.nextToken());
            String string = jp.getString();

            byte[] outputBytes = string.getBytes("UTF-8");
            assertEquals(inputBytes.length, outputBytes.length);
            assertArrayEquals(inputBytes, outputBytes);
        }
        assertToken(JsonToken.END_ARRAY, jp.nextToken());
        jp.close();
    }

    @Test
    void writeRawWithSerializable() throws Exception
    {
        for (boolean useBytes : new boolean[] { false, true }) {
            String json = WriteTestHelper.write(JSON_F, useBytes, g -> {
                g.writeStartArray();
                g.writeRawValue(new SerializedString("\"foo\""));
                g.writeRawValue(new SerializedString("12"));
                g.writeRaw(new SerializedString(", false"));
                g.writeEndArray();
            });
            try (JsonParser p = createParser(JSON_F, useBytes ? MODE_INPUT_STREAM : MODE_READER, json)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("foo", p.getString());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(12, p.getIntValue());
                assertToken(JsonToken.VALUE_FALSE, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    @Test
    void raw() throws Exception
    {
        String json = WriteTestHelper.write(JSON_F, false, g -> {
            g.writeStartArray();
            g.writeRaw("-123, true");
            g.writeRaw(", \"x\"  ");
            g.writeEndArray();
        });
        try (JsonParser p = createParserUsingReader(JSON_F, json)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(-123, p.getIntValue());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals("x", p.getString());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        }
    }

    @Test
    void rawValue() throws Exception
    {
        String json = WriteTestHelper.write(JSON_F, false, g -> {
            g.writeStartArray();
            g.writeRawValue("7");
            g.writeRawValue("[ null ]");
            g.writeRawValue("false");
            g.writeEndArray();
        });
        try (JsonParser p = createParserUsingReader(JSON_F, json)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(7, p.getIntValue());
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NULL, p.nextToken());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_FALSE, p.nextToken());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private List<byte[]> generateStrings(Random rnd, int totalLength, boolean includeCtrlChars)
        throws IOException
    {
        ArrayList<byte[]> strings = new ArrayList<>();
        do {
            int len = 2;
            int bits = rnd.nextInt(13);
            while (--bits >= 0) {
                len += len;
            }
            len = 1 + ((len + len) / 3);
            String str = generateString(rnd, len, includeCtrlChars);
            byte[] bytes = str.getBytes("UTF-8");
            strings.add(bytes);
            totalLength -= bytes.length;
        } while (totalLength > 0);
        return strings;
    }

    private String generateString(Random rnd, int length, boolean includeCtrlChars)
    {
        StringBuilder sb = new StringBuilder(length);
        do {
            int i;
            switch (rnd.nextInt(3)) {
            case 0: // 3 byte one
                i = 2048 + rnd.nextInt(16383);
                break;
            case 1: // 2 byte
                i = 128 + rnd.nextInt(1024);
                break;
            default: // ASCII
                i = rnd.nextInt(192);
                if (!includeCtrlChars) {
                    i += 32;
                    // but also need to avoid backslash, double-quote
                    if (i == '\\' || i == '"') {
                        i = '@'; // just arbitrary choice
                    }
                }
            }
            sb.append((char) i);
        } while (sb.length() < length);
        return sb.toString();
    }
}

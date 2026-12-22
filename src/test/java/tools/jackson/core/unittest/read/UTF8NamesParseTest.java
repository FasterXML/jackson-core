package tools.jackson.core.unittest.read;

import java.io.*;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.JsonTokenId;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the basic parser
 * functionality works as expected.
 */
public class UTF8NamesParseTest
    extends JacksonCoreTestBase
{
    final static String[] UTF8_2BYTE_STRINGS = new String[] {
        // This may look funny, but UTF8 scanner has fairly elaborate decoding
        // machinery, and it is indeed necessary to try out various combinations...
        "b", "\u00d8", "A\u00D8", "ab\u00D8d", "abc\u00d8", "c3p0",
        "1234\u00C75",
        "......",
        "Long\u00FAer",
        "Latin1-fully-\u00BE-develop\u00A8d",
        "Some very long name, ridiculously long actually to see that buffer expansion works: \u00BF?"
    };

    final static String[] UTF8_3BYTE_STRINGS = new String[] {
        "\uC823?", "A\u400F", "1\u1234?", "ab\u1234d",
        "Ab123\u4034",
        "Long \uC023 ish",
        "Bit longer:\uC023",
        "Even-longer:\u3456",
        "Yet bit longer \uC023",
        "Even more \u3456 longer",
        "\uC023 Possibly ridiculous",
        "But \uC023 this takes the cake",
    };

    @Test
    void emptyName() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            _testEmptyName(mode);
        }
    }

    private void _testEmptyName(int mode) throws Exception
    {
        final String DOC = "{ \"\" : \"\" }";
        JsonParser p = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("", p.currentName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.close();
    }

    @Test
    void utf8Names() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            _testUtf8Name2Bytes(mode);
            _testUtf8Name3Bytes(mode);
        }
    }

    private void _testUtf8Name2Bytes(int mode) throws Exception
    {
        final String[] NAMES = UTF8_2BYTE_STRINGS;

        for (int i = 0; i < NAMES.length; ++i) {
            String NAME = NAMES[i];
            String DOC = "{ \""+NAME+"\" : 0 }";
            JsonParser p = createParser(mode, DOC);
            assertToken(JsonToken.START_OBJECT, p.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());

            assertTrue(p.hasToken(JsonToken.PROPERTY_NAME));
            assertTrue(p.hasTokenId(JsonTokenId.ID_PROPERTY_NAME));

            assertEquals(NAME, p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertTrue(p.hasToken(JsonToken.VALUE_NUMBER_INT));
            assertTrue(p.hasTokenId(JsonTokenId.ID_NUMBER_INT));

            // should retain name during value entry, too
            assertEquals(NAME, p.currentName());

            assertToken(JsonToken.END_OBJECT, p.nextToken());
            p.close();
        }
    }

    private void _testUtf8Name3Bytes(int mode) throws Exception
    {
        final String[] NAMES = UTF8_3BYTE_STRINGS;

        for (int i = 0; i < NAMES.length; ++i) {
            String NAME = NAMES[i];
            String DOC = "{ \""+NAME+"\" : true }";

            JsonParser p = createParser(mode, DOC);
            assertToken(JsonToken.START_OBJECT, p.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals(NAME, p.currentName());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertEquals(NAME, p.currentName());

            assertToken(JsonToken.END_OBJECT, p.nextToken());

            p.close();
        }
    }

    // How about tests for Surrogate-Pairs?

    @Test
    void utf8StringTrivial() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            _testUtf8StringTrivial(mode);
        }
    }

    private void _testUtf8StringTrivial(int mode) throws Exception
    {
        String[] VALUES = UTF8_2BYTE_STRINGS;
        for (int i = 0; i < VALUES.length; ++i) {
            String VALUE = VALUES[i];
            String DOC = "[ \""+VALUE+"\" ]";
            JsonParser p = createParser(mode, DOC);
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            String act = getAndVerifyText(p);
            if (act.length() != VALUE.length()) {
                fail("Failed for value #"+(i+1)+"/"+VALUES.length+": length was "+act.length()+", should be "+VALUE.length());
            }
            assertEquals(VALUE, act);
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }

        VALUES = UTF8_3BYTE_STRINGS;
        for (int i = 0; i < VALUES.length; ++i) {
            String VALUE = VALUES[i];
            String DOC = "[ \""+VALUE+"\" ]";
            JsonParser p = createParser(mode, DOC);
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals(VALUE, getAndVerifyText(p));
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }
    }

    @Test
    void utf8StringValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            _testUtf8StringValue(mode, 2900);
            _testUtf8StringValue(mode, 5300);
        }
    }

    private void _testUtf8StringValue(int mode, int len) throws Exception
    {
        Random r = new Random(13);
        StringBuilder sb = new StringBuilder(len + 20);
        while (sb.length() < len) {
            int c;
            if (r.nextBoolean()) { // ascii
                c = 32 + (r.nextInt() & 0x3F);
                if (c == '"' || c == '\\') {
                    c = ' ';
                }
            } else if (r.nextBoolean()) { // 2-byte
                c = 160 + (r.nextInt() & 0x3FF);
            } else if (r.nextBoolean()) { // 3-byte (non-surrogate)
                c = 8000 + (r.nextInt() & 0x7FFF);
            } else { // surrogates (2 chars)
                int value = r.nextInt() & 0x3FFFF; // 20-bit, ~ 1 million
                sb.append((char) (0xD800 + (value >> 10)));
                c = (0xDC00 + (value & 0x3FF));

            }
            sb.append((char) c);
        }

        final String VALUE = sb.toString();
        ByteArrayOutputStream bout = new ByteArrayOutputStream(len + (len >> 2));
        OutputStreamWriter out = new OutputStreamWriter(bout, "UTF-8");
        out.write("[\"");
        out.write(VALUE);
        out.write("\"]");
        out.close();

        JsonParser p = createParser(mode, bout.toByteArray());
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        String act = p.getString();

        assertEquals(VALUE.length(), act.length());
        assertEquals(VALUE, act);
        p.close();

        // But how about as key
        bout = new ByteArrayOutputStream(len + (len >> 2));
        out = new OutputStreamWriter(bout, "UTF-8");
        out.write("{\"");
        out.write(VALUE);
        out.write("\":42}");
        out.close();

        p = createParser(mode, bout.toByteArray());
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());

        act = p.getString();
        assertEquals(VALUE.length(), act.length());
        assertEquals(VALUE, act);

        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(42, p.getIntValue());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        p.close();
    }

    @Test
    void nextFieldName() throws IOException
    {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        os.write('{');
        os.write(utf8Bytes(" ".repeat(3994)));
        os.write(utf8Bytes("\"id\":2"));
        os.write('}');
        byte[] data = os.toByteArray();

        for (int mode : ALL_BINARY_MODES) {
            _testNextFieldName(mode, data);
        }
    }

    private void _testNextFieldName(int mode, byte[] doc) throws IOException
    {
        SerializedString id = new SerializedString("id");
        JsonParser parser = createParser(mode, doc);
        assertEquals(parser.nextToken(), JsonToken.START_OBJECT);
        assertTrue(parser.nextName(id));
        assertEquals(parser.nextToken(), JsonToken.VALUE_NUMBER_INT);
        assertEquals(parser.nextToken(), JsonToken.END_OBJECT);
        parser.close();
    }

    // https://github.com/FasterXML/jackson-dataformats-text/issues/497
    // (merged from former `UTF8ParsingTest`)
    @Test
    void utf8Char3BytesAfterLongPrefix() throws Exception
    {
        final String value = "a".repeat(4000) + "\u5496";
        final String json = "{ \"value\": \"" + value + "\" }";
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, json)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("value", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals(value, p.getString());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }
}

package tools.jackson.core.unittest.json;

import java.io.*;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the string
 * generation, including character escaping, works as expected;
 * Strings written as {@link String}, {@code char[]} and via {@link Reader}.
 */
class StringGenerationTest
        extends JacksonCoreTestBase
{
    final static String[] SAMPLES = new String[] {
        "\"test\"",
        "\n", "\\n", "\r\n", "a\\b", "tab:\nok?",
        "a\tb\tc\n\fdef\t \tg\"\"\"h\"\\ijklmn\b",
        "\"\"\"", "\\r)'\"",
        "Longer text & other stuff:\twith some\r\n\r\n random linefeeds etc added in to cause some \"special\" handling \\\\ to occur...\n"
    };

    // Ways to pass String value to generator
    enum WriteMode { STRING, CHARS, READER }

    // 17-Sep-2024, tatu: [core#223] change to surrogates, let's use old behavior
    //   for now for simpler testing
    private final static JsonFactory FACTORY = JsonFactory.builder()
            .disable(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8)
            .build();

    @Test
    void basicEscaping() throws Exception
    {
        for (WriteMode wm : WriteMode.values()) {
            _testBasicEscaping(wm);
        }
    }

    // for [core#194]
    @Test
    void mediumStrings() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int size : new int[] { 1100, 2300, 3800, 7500, 19000, 33333 }) {
                final String text = _generateMediumText(size);
                for (WriteMode wm : WriteMode.values()) {
                    _testMediumStrings(mode, wm, text);
                }
            }
        }
    }

    // Let's generate ~75k of pseudo-random characters, half in 7-bit ascii range
    @Test
    void longerRandomSingleChunk() throws Exception
    {
        // 09-Dec-2026, tatu: Reduced from 80 for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 20
        for (int round = 0; round < 6; ++round) {
            final String content = _generateRandom(75000+round);
            for (WriteMode wm : WriteMode.values()) {
                _testLongerRandom(content, wm);
            }
        }
    }

    @Test
    void longerRandomMultiChunk() throws Exception
    {
        // 09-Dec-2026, tatu: Reduced from 70 for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 18
        for (int round = 0; round < 6; ++round) {
            final String content = _generateRandom(73000+round);
            for (WriteMode wm : WriteMode.values()) {
                _testLongerRandomMulti(content, wm);
            }
        }
    }

    // [core#556]
    @Test
    void issue556() throws Exception
    {
        JsonGenerator g = FACTORY.createGenerator(ObjectWriteContext.empty(),
                new ByteArrayOutputStream());
        g.writeStartArray();
        for (String value : new String[] { '"' + "a".repeat(7988) + '"', "b", "c" }) {
            g.writeString(new StringReader(value), -1);
        }
        g.writeEndArray();
        g.close();
    }

    /*
    /**********************************************************
    /* Internal methods
    /**********************************************************
     */

    private static void _writeString(JsonGenerator g, WriteMode wm, String text, int offset)
    {
        switch (wm) {
        case STRING:
            g.writeString(text);
            break;
        case CHARS:
            char[] buf = new char[text.length() + offset];
            text.getChars(0, text.length(), buf, offset);
            g.writeString(buf, offset, text.length());
            break;
        case READER:
            g.writeString(new StringReader(text), -1);
            break;
        }
    }

    private String _generateMediumText(int minLen)
    {
        StringBuilder sb = new StringBuilder(minLen + 1000);
        Random rnd = new Random(minLen);
        do {
            switch (rnd.nextInt(4)) {
            case 0:
                sb.append(" foo");
                break;
            case 1:
                sb.append(" bar");
                break;
            case 2:
                sb.append(String.valueOf(sb.length()));
                break;
            default:
                sb.append(" \"stuff\"");
                break;
            }
        } while (sb.length() < minLen);
        return sb.toString();
    }

    private String _generateRandom(int len)
    {
        StringBuilder sb = new StringBuilder(len+1000); // pad for surrogates
        Random r = new Random(len);
        for (int i = 0; i < len; ++i) {
            if (r.nextBoolean()) { // non-ascii
                int value = r.nextInt() & 0xFFFF;
                // Otherwise easy, except that need to ensure that
                // surrogates are properly paired: and, also
                // their values do not exceed 0x10FFFF
                if (value >= 0xD800 && value <= 0xDFFF) {
                    // Let's discard first value, then, and produce valid pair
                    int fullValue = (r.nextInt() & 0xFFFFF);
                    sb.append((char) (0xD800 + (fullValue >> 10)));
                    value = 0xDC00 + (fullValue & 0x3FF);
                }
                sb.append((char) value);
            } else { // ascii
                sb.append((char) (r.nextInt() & 0x7F));
            }
        }
        return sb.toString();
    }

    private void _testMediumStrings(int readMode, WriteMode wm, String text) throws Exception
    {
        StringWriter sw = new StringWriter();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        JsonGenerator gen = (readMode != MODE_READER) ? FACTORY.createGenerator(ObjectWriteContext.empty(), bytes)
                : FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        gen.writeStartArray();
        _writeString(gen, wm, text, 0);
        gen.writeEndArray();
        gen.close();

        JsonParser p;
        if (readMode == MODE_READER) {
            p = FACTORY.createParser(ObjectReadContext.empty(), sw.toString());
        } else {
            p = createParser(FACTORY, readMode, bytes.toByteArray());
        }
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(text, p.getString());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();
    }

    private void _testBasicEscaping(WriteMode wm) throws Exception
    {
        for (int i = 0; i < SAMPLES.length; ++i) {
            String VALUE = SAMPLES[i];
            StringWriter sw = new StringWriter();
            JsonGenerator gen = FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
            gen.writeStartArray();
            _writeString(gen, wm, VALUE, i);
            gen.writeEndArray();
            gen.close();
            String docStr = sw.toString();
            JsonParser p = createParserUsingReader(FACTORY, docStr);
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            JsonToken t = p.nextToken();
            assertEquals(JsonToken.VALUE_STRING, t);
            assertEquals(VALUE, p.getString());
            assertEquals(JsonToken.END_ARRAY, p.nextToken());
            assertNull(p.nextToken());
            p.close();
        }
    }

    private void _testLongerRandom(String text, WriteMode wm) throws Exception
    {
        ByteArrayOutputStream bow = new ByteArrayOutputStream(text.length());
        JsonGenerator gen = FACTORY.createGenerator(ObjectWriteContext.empty(), bow, JsonEncoding.UTF8);
        gen.writeStartArray();
        _writeString(gen, wm, text, 0);
        gen.writeEndArray();
        gen.close();
        final byte[] docData = bow.toByteArray();

        for (int readMode : ALL_TEXT_MODES) {
            JsonParser p = createParser(FACTORY, readMode, docData);
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            assertEquals(JsonToken.VALUE_STRING, p.nextToken());
            String act = p.getString();
            assertEquals(text.length(), act.length(), "String length");
            _verifySegment(text, 0, act);
            assertEquals(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }
    }

    private void _testLongerRandomMulti(String text, WriteMode wm) throws Exception
    {
        ByteArrayOutputStream bow = new ByteArrayOutputStream(text.length());
        JsonGenerator gen = FACTORY.createGenerator(ObjectWriteContext.empty(), bow, JsonEncoding.UTF8);
        gen.writeStartArray();

        Random rnd = new Random(text.length());
        int offset = 0;

        while (offset < text.length()) {
            int shift = 1 + ((rnd.nextInt() & 0xFFFFF) % 12); // 1 - 12
            int len = (1 << shift) + shift; // up to 4k
            if ((offset + len) >= text.length()) {
                len = text.length() - offset;
            } else {
                // Need to avoid splitting surrogates though
                char c = text.charAt(offset+len-1);
                if (c >= 0xD800 && c < 0xDC00) {
                    ++len;
                }
            }
            _writeString(gen, wm, text.substring(offset, offset+len), 0);
            offset += len;
        }

        gen.writeEndArray();
        gen.close();
        final byte[] docData = bow.toByteArray();

        for (int readMode : ALL_TEXT_MODES) {
            JsonParser p = createParser(FACTORY, readMode, docData);
            assertEquals(JsonToken.START_ARRAY, p.nextToken());

            // Let's verify, piece by piece
            offset = 0;
            while (p.nextToken() == JsonToken.VALUE_STRING) {
                String act = p.getString();
                _verifySegment(text, offset, act);
                offset += act.length();
            }
            assertEquals(JsonToken.END_ARRAY, p.currentToken());
            assertEquals(text.length(), offset);
            p.close();
        }
    }

    // Verify that `act` matches `text` at `offset`; fail with details of first difference
    private static void _verifySegment(String text, int offset, String act)
    {
        if (text.regionMatches(offset, act, 0, act.length())) {
            return;
        }
        if (offset + act.length() > text.length()) {
            fail("String segment ["+offset+" - "+(offset+act.length())+"[ exceeds expected length "+text.length());
        }
        int i = 0;
        while (text.charAt(offset+i) == act.charAt(i)) {
            ++i;
        }
        fail("String segment ["+offset+" - "+(offset+act.length())+"[ differs at offset #"+i
                +"; expected char 0x"+Integer.toHexString(text.charAt(offset+i))
                +", actual 0x"+Integer.toHexString(act.charAt(i)));
    }
}

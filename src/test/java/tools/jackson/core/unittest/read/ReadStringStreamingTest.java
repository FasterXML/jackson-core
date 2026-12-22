package tools.jackson.core.unittest.read;

import java.io.StringWriter;
import java.io.Writer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonParser#readString(Writer)} streaming functionality
 * (added for [core#1288]).
 *
 * @since 3.1
 */
class ReadStringStreamingTest extends JacksonCoreTestBase
{
    // Size of the intermediate output buffer used by _streamString
    private static final int OUT_BUF_SIZE = 1024;

    /*
    /**********************************************************************
    /* String values: empty, trivial, escapes, multi-byte UTF-8
    /**********************************************************************
     */

    @Test
    void emptyAndTrivialStrings() throws Exception
    {
        _testReadString("\"\"", "");
        _testReadString("\"x\"", "x");
    }

    @Test
    void escapeSequences() throws Exception
    {
        // \", \\, \/, \b, \f, \n, \r, \t
        _testReadString("\"\\\"  \\\\  \\/  \\b  \\f  \\n  \\r  \\t\"",
                "\"  \\  /  \b  \f  \n  \r  \t");
        // U+00E9 = é, U+4E2D = 中, U+0000 = NUL
        _testReadString("\"caf\\u00e9 \\u4e2d \\u0000\"", "caf\u00e9 \u4e2d \u0000");
        // In throttled modes (1 byte/char at a time) escape sequences will be split
        // across input loads
        _testReadString("\"\\n\\t\\r\\\"\\\\\\u00e9\"", "\n\t\r\"\\\u00e9");
    }

    @Test
    void escapesAtOutputBufferBoundary() throws Exception
    {
        // Put an escape sequence right at the flush boundary to ensure
        // the flush-and-continue logic handles partially-seen escapes:
        // first one char before the boundary.
        // Then with buffer *exactly* full when the escape is reached: the ASCII
        // loop only flushes before appending, so on exit `outPtr` can equal the
        // buffer length and the escape branch must make room for itself.
        for (int prefixLen : new int[] { OUT_BUF_SIZE - 1, OUT_BUF_SIZE, OUT_BUF_SIZE * 2 }) {
            String prefix = "x".repeat(prefixLen);
            _testReadString("\"" + prefix + "\\n\"", prefix + "\n");
        }
    }

    @Test
    void multiByteUtf8() throws Exception
    {
        // é = U+00E9, encoded as 2 bytes in UTF-8
        _testReadString(q("caf\u00e9"), "caf\u00e9");
        // 中 = U+4E2D, encoded as 3 bytes in UTF-8
        _testReadString(q("\u4e2d\u6587"), "\u4e2d\u6587");
        // U+1F600, encoded as 4 bytes in UTF-8, represented as surrogate pair in Java
        _testReadString(q("\uD83D\uDE00 emoji \uD83D\uDE00"), "\uD83D\uDE00 emoji \uD83D\uDE00");
    }

    @Test
    void multiByteAtOutputBufferBoundary() throws Exception
    {
        // Place a surrogate-pair character right at the output buffer boundary
        // to exercise the mid-surrogate flush path in _streamString: put one
        // char before flush boundary so the high surrogate falls exactly at
        // position OUT_BUF_SIZE-1.
        String value = "x".repeat(OUT_BUF_SIZE - 1) + "\uD83D\uDE00" + "tail";
        _testReadString(q(value), value);

        // Same boundary as escapesAtOutputBufferBoundary(), but reached via 2-, 3- and
        // 4-byte UTF-8 characters instead of a backslash escape.
        for (String ch : new String[] { "\u00e9", "\u4e2d", "\uD83D\uDE00" }) {
            for (int prefixLen : new int[] { OUT_BUF_SIZE, OUT_BUF_SIZE * 2 }) {
                value = "x".repeat(prefixLen) + ch + "tail";
                _testReadString(q(value), value);
            }
        }
    }

    @Test
    void stringsAroundOutputBufferSize() throws Exception
    {
        // exactly buffer-size: buffer fills completely, then closing quote arrives
        for (int length : new int[] { OUT_BUF_SIZE, OUT_BUF_SIZE + 1,
                OUT_BUF_SIZE * 2, OUT_BUF_SIZE * 2 + 1 }) {
            String value = "a".repeat(length);
            _testReadString(q(value), value);
        }
        // Long string: stresses input-buffer-boundary logic in throttled modes
        String value = "abcdefghij".repeat(200);
        _testReadString(q(value), value);
    }

    @Test
    void mixedContent() throws Exception
    {
        // ASCII, escape sequences, and non-ASCII chars all in one string
        _testReadString("\"Hello \\n\\t\\u00e9 \\u4e2d\\u6587 \\uD83D\\uDE00 end\"",
                "Hello \n\t\u00e9 \u4e2d\u6587 \uD83D\uDE00 end");

        // Long string (> OUT_BUF_SIZE) with interspersed non-ASCII chars.
        // Control characters are excluded since q() doesn't escape them;
        // those code paths are covered by the dedicated escape tests.
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            sb.append("ASCII_block_");
            sb.append("\u00e9"); // 2-byte UTF-8
            sb.append("\u4e2d"); // 3-byte UTF-8
            sb.append("\uD83D\uDE00"); // surrogate pair (4-byte UTF-8)
        }
        String expected = sb.toString();
        _testReadString(q(expected), expected);
    }

    // Value of `[ <json> ]` read with `readString()`, then verifying it is consumed
    private void _testReadString(String json, String expected) throws Exception
    {
        _testReadString(JSON_FACTORY, "[" + json + "]", expected);
    }

    private void _testReadString(JsonFactory f, String doc, String expected) throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(f, mode, doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());

                Writer w = new StringWriter();
                long len = p.readString(w);
                assertEquals(expected, w.toString(), "mode=" + mode);
                assertEquals((long) expected.length(), len, "mode=" + mode);
                // getString() after readString() must return empty
                assertEquals("", p.getString());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    /*
    /**********************************************************************
    /* Constraint enforcement at boundaries
    /**********************************************************************
     */

    @Test
    void constraintAtExactLimit() throws Exception
    {
        // A string of exactly maxLen chars must NOT throw
        final int maxLen = 1000;
        String value = "x".repeat(maxLen);
        _testReadString(_factoryWithMaxLength(maxLen), "[" + q(value) + "]", value);
    }

    @Test
    void constraintsViolated() throws Exception
    {
        // maxLen set to OUT_BUF_SIZE - 1, so violation is detected at first flush
        _testConstraintViolation(OUT_BUF_SIZE - 1, OUT_BUF_SIZE + 100);
        // maxLen set to OUT_BUF_SIZE, so a string of OUT_BUF_SIZE+1 triggers it
        _testConstraintViolation(OUT_BUF_SIZE, OUT_BUF_SIZE + 1);
        // Long String spanning input buffers, way over the limit
        // (10-Dec-2026, tatu: Reduced from 100_000 for faster test runs)
        _testConstraintViolation(1000, 20_000);
    }

    private void _testConstraintViolation(int maxLen, int valueLen) throws Exception
    {
        final JsonFactory f = _factoryWithMaxLength(maxLen);
        final String doc = "{\"a\":" + q("x".repeat(valueLen)) + "}";
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(f, mode, doc)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());

                StreamConstraintsException ex = assertThrows(StreamConstraintsException.class,
                        () -> p.readString(new StringWriter()), "mode=" + mode);
                verifyException(ex, "String value length");
                verifyException(ex, "exceeds the maximum allowed");
            }
        }
    }

    @Test
    void readStringWithIncreasedLimit() throws Exception
    {
        // 10-Dec-2026, tatu: Reduced from 100_000 for faster test runs
        final String longText = "x".repeat(20_000);
        _testReadString(_factoryWithMaxLength(200_000), "[" + q(longText) + "]", longText);
    }

    private static JsonFactory _factoryWithMaxLength(int maxLen) {
        return JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(maxLen).build())
                .build();
    }

    /*
    /**********************************************************************
    /* Other token types; consuming semantics, sequential calls
    /**********************************************************************
     */

    @Test
    void readStringOnOtherTokens() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "{\"myKey\":[42, 3.14, true, null]}")) {
                // No nextToken() called yet: current token is null, should return 0
                _verifyReadString(p, "", 0);
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                _verifyReadString(p, "myKey", 5);
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                _verifyReadString(p, "42", 2);
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                _verifyReadString(p, "3.14", 4);
                assertToken(JsonToken.VALUE_TRUE, p.nextToken());
                _verifyReadString(p, "true", 4);
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                _verifyReadString(p, "null", 4);
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    @Test
    void consumingSemantics() throws Exception
    {
        final String INPUT_TEXT = "this is a sample text for json parsing using readString() method";
        final String JSON = "{\"a\":\""+INPUT_TEXT+"\",\"b\":[\"first\",\"second\",\"third\"],\"d\":\"foobar!\"}";
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, JSON)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("a", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                _verifyReadString(p, INPUT_TEXT, INPUT_TEXT.length());
                // getString() after readString() must return empty
                assertEquals("", p.getString());

                // Parser must have advanced past consumed values
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("b", p.currentName());
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (String exp : new String[] { "first", "second", "third" }) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    _verifyReadString(p, exp, exp.length());
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());

                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("d", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                _verifyReadString(p, "foobar!", 7);
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    private void _verifyReadString(JsonParser p, String exp, long expLen) throws Exception
    {
        Writer w = new StringWriter();
        assertEquals(expLen, p.readString(w));
        assertEquals(exp, w.toString());
    }
}

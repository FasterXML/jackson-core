package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests for JSON-escaped surrogate pairs (escaped surrogate chars, like U+D83D U+DC4D)
 * in field names:
 *<ul>
 * <li>[jackson-core#1541]: must work correctly, same as they do in string values
 *  </li>
 * <li>[jackson-core#1683]: lone surrogates must be rejected by the Reader-based
 *   parser too (String values are not validated, and must pass through as-is)
 *  </li>
 * <li>[jackson-core#1744]: must be decoded by all blocking parsers, including
 *   {@code UTF8DataInputJsonParser}
 *  </li>
 *</ul>
 * See also {@code AsyncEscapedSurrogateInFieldName1541Test} for async parser tests.
 */
class EscapedSurrogateInFieldName1541Test
    extends JacksonCoreTestBase
{
    // Local pseudo-mode for `JsonFactory.createParser(String)` (whole content
    // in one buffer, never refilled), in addition to regular modes
    private final static int MODE_STRING = -1;

    private final static int[] MODES = new int[] {
        MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED,
        MODE_READER, MODE_READER_THROTTLED, MODE_DATA_INPUT,
        MODE_STRING
    };

    // [core#1683]: Reader-only modes
    private final static int[] TEXT_MODES = new int[] {
        MODE_STRING, MODE_READER, MODE_READER_THROTTLED
    };

    // Size of char input buffer `ReaderBasedJsonParser` reads into
    // (BufferRecycler.CHAR_TOKEN_BUFFER)
    private final static int INPUT_BUFFER_LEN = 4000;

    private final static JsonFactory APOS_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    private final static JsonFactory ANY_ESCAPE_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER)
            .build();

    // U+1F44D THUMBS UP SIGN = U+D83D U+DC4D (UTF-8: F0 9F 91 8D)
    private static final String THUMBS_UP = "\uD83D\uDC4D";

    // U+1D11E MUSICAL SYMBOL G CLEF = U+D834 U+DD1E (UTF-8: F0 9D 84 9E)
    private static final String G_CLEF = "\uD834\uDD1E";

    // U+1F600 GRINNING FACE
    private static final String SMILEY = "\uD83D\uDE00";

    // Escaped form of surrogate pairs for use in JSON
    private static final String ESC_THUMBS = "\\ud83d\\udc4d";
    private static final String ESC_GCLEF = "\\ud834\\udd1e";
    private static final String ESC_SMILEY = "\\uD83D\\uDE00";

    // 6-char escapes for high and low surrogate of U+1F600
    private final static String HI_ESCAPE = "\\uD83D";
    private final static String LO_ESCAPE = "\\uDE00";

    /*
    /**********************************************************************
    /* Test methods, success cases
    /**********************************************************************
     */

    // Pairs of escaped name, expected name
    private final static String[][] NAMES = {
        // Different ASCII prefix lengths exercise different quad boundary
        // alignments for the 4-byte UTF-8 supplementary character:
        //   0 bytes -> quad offset 0
        //   1 byte  -> quad offset 1, straddles boundary
        //   2 bytes -> quad offset 2, straddles boundary
        //   3 bytes -> quad offset 3, straddles boundary
        //   4 bytes -> full quad flushed, offset 0 again
        { ESC_THUMBS, THUMBS_UP },
        { "a" + ESC_THUMBS, "a" + THUMBS_UP },
        { "ab" + ESC_THUMBS, "ab" + THUMBS_UP },
        { "abc" + ESC_THUMBS, "abc" + THUMBS_UP },
        { "abcd" + ESC_THUMBS, "abcd" + THUMBS_UP },
        { "abcde" + ESC_THUMBS, "abcde" + THUMBS_UP },
        // Suffix after surrogate pair
        { ESC_THUMBS + "z", THUMBS_UP + "z" },
        // Sandwiched: ASCII + surrogate + ASCII
        { "x" + ESC_THUMBS + "y", "x" + THUMBS_UP + "y" },
        // Two consecutive surrogate pairs
        { ESC_THUMBS + ESC_THUMBS, THUMBS_UP + THUMBS_UP },
        { ESC_SMILEY + ESC_SMILEY, SMILEY + SMILEY },
        // Two different supplementary characters
        { ESC_THUMBS + ESC_GCLEF, THUMBS_UP + G_CLEF },
        // Different supplementary character alone
        { ESC_GCLEF, G_CLEF },
        { "\\uD800\\uDC00", "\uD800\uDC00" },
        // Long prefix (>12 bytes to exercise parseLongName path)
        { "abcdefghijklm" + ESC_THUMBS, "abcdefghijklm" + THUMBS_UP },
        // Long prefix + suffix
        { "abcdefghijklm" + ESC_THUMBS + "n", "abcdefghijklm" + THUMBS_UP + "n" },
        // Long name with surrogate in the middle and more ASCII after
        { "abcdefgh" + ESC_THUMBS + "ijklmnop", "abcdefgh" + THUMBS_UP + "ijklmnop" },
        // Long name with multiple different surrogates
        { "abcdefgh" + ESC_THUMBS + "ij" + ESC_GCLEF + "klmn",
            "abcdefgh" + THUMBS_UP + "ij" + G_CLEF + "klmn" },
        // [core#1744]: prefixes, including non-ASCII ones, with suffix
        { ESC_SMILEY + "xyz", SMILEY + "xyz" },
        { "a" + ESC_SMILEY + "xyz", "a" + SMILEY + "xyz" },
        { "ab" + ESC_SMILEY + "xyz", "ab" + SMILEY + "xyz" },
        { "abc" + ESC_SMILEY + "xyz", "abc" + SMILEY + "xyz" },
        { "abcd" + ESC_SMILEY + "xyz", "abcd" + SMILEY + "xyz" },
        { "\u00e9" + ESC_SMILEY + "xyz", "\u00e9" + SMILEY + "xyz" },
        { "\u20ac" + ESC_SMILEY + "xyz", "\u20ac" + SMILEY + "xyz" },
    };

    @Test
    void surrogatesInFieldName() throws Exception
    {
        for (int mode : MODES) {
            // New factories for each mode: names must not yet be in symbol tables
            // (byte-based parsers share one)
            final JsonFactory f = new JsonFactory();
            final JsonFactory aposF = APOS_FACTORY.rebuild().build();
            for (String[] name : NAMES) {
                _testName(f, mode, '"', name[0], name[1]);
                _testName(aposF, mode, '\'', name[0], name[1]);
            }
        }
    }

    // Long enough (> 64 bytes as UTF-8) to require growing quad buffer
    @Test
    void longNameWithEscapedSurrogatePairs() throws Exception
    {
        final String esc = ESC_SMILEY.repeat(40);
        final String exp = SMILEY.repeat(40);
        for (int mode : MODES) {
            for (String prefix : new String[] { "", "a", "ab", "abc" }) {
                _testName(JSON_FACTORY, mode, '"', prefix + esc, prefix + exp);
                _testName(APOS_FACTORY, mode, '\'', prefix + esc, prefix + exp);
            }
        }
    }

    // [core#1683]: Regression test for the buffer overflow that would occur if the high
    // surrogate write in {@code _parseName2} landed on the last slot of the
    // current text-buffer segment. Without the bounds check between the hi
    // and lo writes, the fall-through path would then write the low
    // surrogate at index {@code outBuf.length}, throwing
    // {@link ArrayIndexOutOfBoundsException} instead of returning a valid
    // astral field name.
    //
    // The default first-segment size in {@code TextBuffer} is 200 UTF-16
    // code units; we sweep several padding sizes so at least one lands the
    // high-surrogate write on {@code outBuf.length - 1}.
    @Test
    void longFieldNameWithSurrogatePairAtSegmentBoundary() throws Exception {
        // New factory: recycled buffers (text buffer segments) must not have grown
        final JsonFactory f = new JsonFactory();
        for (int mode : TEXT_MODES) {
            for (int pad : SEGMENT_PADS) {
                String doc = "{\"" + "a".repeat(pad) + HI_ESCAPE + LO_ESCAPE + "\":1}";
                try (JsonParser p = _parser(f, mode, doc)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    String name = p.currentName();
                    assertEquals(pad + 1, name.codePointCount(0, name.length()),
                            "codepoint count for pad=" + pad + ", mode=" + mode);
                    assertEquals(0x1F600, name.codePointAt(pad),
                            "astral cp at index " + pad + " for pad=" + pad + ", mode=" + mode);
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                }
            }
        }
    }

    private final static int[] SEGMENT_PADS = { 199, 200, 201, 399, 400, 401, 4000 };

    /*
    /**********************************************************************
    /* Test methods, String values: not validated
    /**********************************************************************
     */

    @Test
    void escapedSurrogatesInStringValue() throws Exception
    {
        for (int mode : MODES) {
            try (JsonParser p = _parser(JSON_FACTORY, mode, "{\"field\":\"" + ESC_THUMBS + "\"}")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("field", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals(THUMBS_UP, p.getString());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
        // [core#1683]: lone and reversed surrogates pass through, with Reader-based parsers
        _testStringValuePassThrough(JSON_FACTORY, "[\"\\uD800\",\"\\uDC00\",\"\\uDC00\\uD800\",\"\\uD800\\uDC00\"]");
        _testStringValuePassThrough(APOS_FACTORY, "['\\uD800','\\uDC00','\\uDC00\\uD800','\\uD800\\uDC00']");
        for (int mode : TEXT_MODES) {
            try (JsonParser p = _parser(JSON_FACTORY, mode, "{\"outer\":{\"k\":\"\\uDC00\\uD800\"}}")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                p.skipChildren();
                assertToken(JsonToken.END_OBJECT, p.currentToken());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    private void _testStringValuePassThrough(JsonFactory f, String doc) throws Exception {
        for (int mode : TEXT_MODES) {
            try (JsonParser p = _parser(f, mode, doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("\uD800", p.getString(), "mode=" + mode);
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("\uDC00", p.getString(), "mode=" + mode);
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("\uDC00\uD800", p.getString(), "mode=" + mode);
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("\uD800\uDC00", p.getString(), "mode=" + mode);
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    /*
    /**********************************************************************
    /* Test methods, error cases
    /**********************************************************************
     */

    @Test
    void brokenSurrogatePairInFieldName() throws Exception
    {
        for (int mode : MODES) {
            // high surrogate not followed by escape
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83Dx\":1}", "Broken surrogate pair");
            _testBroken(JSON_FACTORY, mode, "{\"\\uD800x\":1}", "surrogate");
            // high surrogate right before closing quote
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\":1}", "Broken surrogate pair");
            _testBroken(JSON_FACTORY, mode, "{\"\\uD800\":1}", "surrogate");
            // high surrogate followed by non-low-surrogate escape
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\\u0041\":1}", "Broken surrogate pair");
            // high surrogate followed by another high surrogate
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\\uD83D\":1}", "Broken surrogate pair");
            // lone low surrogate; reversed pair
            _testBroken(JSON_FACTORY, mode, "{\"\\uDE00\":1}", "Unexpected low surrogate");
            _testBroken(JSON_FACTORY, mode, "{\"\\uDC00\":1}", "surrogate");
            _testBroken(JSON_FACTORY, mode, "{\"\\uDC00\\uD800\":1}", "surrogate");
            _testBroken(APOS_FACTORY, mode, "{'\\uD83Dx':1}", "Broken surrogate pair");
            _testBroken(APOS_FACTORY, mode, "{'\\uDE00':1}", "Unexpected low surrogate");
            _testBroken(APOS_FACTORY, mode, "{'\\uDC00':1}", "surrogate");
            // hex-escaped high surrogate followed by raw low surrogate
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\uDE00\":1}", "Broken surrogate pair");
        }
    }

    // [core#1683]: lone trailing surrogate at segment boundary must still be
    // rejected cleanly rather than overflowing
    @Test
    void longFieldNameWithLoneTrailingSurrogateAtSegmentBoundary() throws Exception {
        // New factory: recycled buffers (text buffer segments) must not have grown
        final JsonFactory f = new JsonFactory();
        for (int mode : TEXT_MODES) {
            for (int pad : SEGMENT_PADS) {
                _testBroken(f, mode, "{\"" + "a".repeat(pad) + "\\uDC00\":1}", "surrogate");
            }
        }
    }

    // [core#1683]: High-surrogate escape ending exactly at the end of the first input
    // buffer, so the following low-surrogate escape (or other char, or EOF)
    // is only seen after {@code _loadMore()}. Applies to Reader-backed input
    // only: String input is never refilled.
    @Test
    void highSurrogateAtInputBufferEndInFieldName() throws Exception {
        final String lead = "{\"" + "a".repeat(INPUT_BUFFER_LEN - 2 - HI_ESCAPE.length()) + HI_ESCAPE;
        assertEquals(INPUT_BUFFER_LEN, lead.length());

        for (int mode : ALL_TEXT_MODES) {
            // Valid pair split across buffers: accepted
            try (JsonParser p = _parser(JSON_FACTORY, mode, lead + LO_ESCAPE + "\":1}")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                String name = p.currentName();
                assertEquals(0x1F600, name.codePointAt(name.length() - 2), "mode=" + mode);
            }
            // High surrogate followed by non-escape char in next buffer
            _testBroken(JSON_FACTORY, mode, lead + "x\":1}", "surrogate");
            // High surrogate as the very last content
            _testBroken(JSON_FACTORY, mode, lead, "end-of-input");
        }
    }

    // Backslash-escaped supplementary character cannot be decoded as single char:
    // must be rejected, not truncated to 16 bits (U+10027 would become apostrophe)
    @Test
    void backslashEscapedSupplementaryCharRejected() throws Exception
    {
        final String apos = new String(Character.toChars(0x10027));
        for (int mode : MODES) {
            for (String doc : new String[] {
                    "{\"\\" + SMILEY + "\":1}",
                    "[\"\\" + SMILEY + "\"]",
                    "{\"" + ESC_SMILEY + "\\" + SMILEY + "\":1}",
            }) {
                _testBroken(JSON_FACTORY, mode, doc, "Unrecognized character escape");
                _testBroken(ANY_ESCAPE_FACTORY, mode, doc, "Unrecognized character escape");
            }
            _testBroken(APOS_FACTORY, mode, "{\"\\" + apos + "\":1}", "Unrecognized character escape");
            _testBroken(APOS_FACTORY, mode, "[\"\\" + apos + "\"]", "Unrecognized character escape");
        }
    }

    // Same for invalid UTF-8 after backslash (only possible with byte input)
    @Test
    void backslashEscapedInvalidUTF8() throws Exception
    {
        // beyond U+10FFFF
        final int[] tooBig = { 0xF4, 0x90, 0x80, 0x80 };
        // CESU-8 style encoded high surrogate U+D83D
        final int[] cesu = { 0xED, 0xA0, 0xBD };
        final JsonFactory f = ANY_ESCAPE_FACTORY;
        for (int mode : ALL_BINARY_MODES) {
            // (3.x already rejects this as invalid UTF-8 when decoding)
            _testBroken(createParser(f, mode, utf8Bytes("{\"\\", tooBig, "\":1}")), mode,
                    "Unrecognized character escape", "Invalid UTF-8");
            _testBroken(createParser(f, mode, utf8Bytes("[\"\\", tooBig, "\"]")), mode,
                    "Unrecognized character escape", "Invalid UTF-8");
            _testBroken(createParser(f, mode, utf8Bytes("{\"\\", cesu, "\\uDE00\":1}")), mode,
                    "Unrecognized character escape");
            _testBroken(createParser(f, mode, utf8Bytes("[\"\\", cesu, "\\uDE00\"]")), mode,
                    "Unrecognized character escape");
        }
    }

    // Truncated escape must be reported as JsonEOFException by all backends
    @Test
    void eofWithinEscape() throws Exception
    {
        for (int mode : MODES) {
            // within surrogate pair in field name
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D", "Unexpected end-of-input");
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\\", "Unexpected end-of-input");
            _testBroken(JSON_FACTORY, mode, "{\"\\uD83D\\uDE", "Unexpected end-of-input");
            // within any escape
            _testBroken(JSON_FACTORY, mode, "{\"\\", "Unexpected end-of-input");
            _testBroken(JSON_FACTORY, mode, "{\"\\uD8", "Unexpected end-of-input");
            _testBroken(JSON_FACTORY, mode, "[\"\\", "Unexpected end-of-input");
            _testBroken(JSON_FACTORY, mode, "[\"\\u00", "Unexpected end-of-input");
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private JsonParser _parser(JsonFactory f, int mode, String doc) {
        if (mode == MODE_STRING) {
            return f.createParser(ObjectReadContext.empty(), doc);
        }
        return createParser(f, mode, doc);
    }

    private void _testName(JsonFactory f, int mode, char q, String escName, String expName)
        throws Exception
    {
        String doc = "{" + q + escName + q + ":" + q + "value" + q + "}";
        try (JsonParser p = _parser(f, mode, doc)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals(expName, p.currentName(), "mode " + mode);
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals("value", p.getString());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    private void _testBroken(JsonFactory f, int mode, String doc, String... expMsgs)
        throws Exception
    {
        _testBroken(_parser(f, mode, doc), mode, expMsgs);
    }

    private void _testBroken(JsonParser parser, int mode, String... expMsgs) throws Exception
    {
        try (JsonParser p = parser) {
            while (p.nextToken() != null) {
                if (p.currentToken() == JsonToken.VALUE_STRING) {
                    p.getString();
                }
            }
            fail("Should not pass, mode " + mode);
        } catch (StreamReadException e) {
            verifyException(e, expMsgs);
        }
    }
}

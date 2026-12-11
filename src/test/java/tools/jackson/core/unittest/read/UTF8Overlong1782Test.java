package tools.jackson.core.unittest.read;

import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests that byte-based parsers reject invalid UTF-8 sequences (overlong forms,
 * surrogates, code points beyond U+10FFFF) in String values and comments,
 * whether decoded or skipped.
 *<p>
 * Also contains tests for [jackson-core#363]: 3-byte UTF-8 sequences that encode
 * surrogate code points (U+D800 to U+DFFF) must be rejected (formerly
 * {@code UTF8SurrogateValidation363Test}).
 */
class UTF8Overlong1782Test extends JacksonCoreTestBase
{
    private final static JsonFactory FACTORY = JSON_FACTORY;

    private final static JsonFactory APOS_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    private final static JsonFactory COMMENTS_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_YAML_COMMENTS)
            .build();

    static final int[][] INVALID = {
        { 0xC0, 0x80 }, // U+0000
        { 0xC0, 0xAF }, // '/'
        { 0xC1, 0xA1 }, // 'a'
        { 0xC1, 0xBF }, // U+007F
        { 0xE0, 0x80, 0x80 }, // U+0000
        { 0xE0, 0x80, 0xAF }, // '/'
        { 0xE0, 0x9F, 0xBF }, // U+07FF
        { 0xED, 0xA0, 0x80 }, // U+D800 (surrogate)
        { 0xED, 0xBF, 0xBF }, // U+DFFF (surrogate)
        { 0xED, 0xAA, 0xBC }, // U+DABC (surrogate) [core#363]
        { 0xF0, 0x80, 0x80, 0xAF }, // '/'
        { 0xF0, 0x8F, 0xBF, 0xBF }, // U+FFFF
        { 0xF0, 0x8D, 0xA0, 0x80 }, // U+D800: overlong, not (just) surrogate
        { 0xF4, 0x90, 0x80, 0x80 }, // U+110000
        { 0xF5, 0x80, 0x80, 0x80 }, // U+140000
        { 0xF7, 0xBF, 0xBF, 0xBF }, // U+1FFFFF
    };

    static final String[] INVALID_MSG = {
        "Invalid UTF-8 start byte 0xc0",
        "Invalid UTF-8 start byte 0xc0",
        "Invalid UTF-8 start byte 0xc1",
        "Invalid UTF-8 start byte 0xc1",
        "Invalid UTF-8: overlong 3-byte encoding of 0x0",
        "Invalid UTF-8: overlong 3-byte encoding of 0x2f",
        "Invalid UTF-8: overlong 3-byte encoding of 0x7ff",
        "Invalid UTF-8: Illegal surrogate character 0xd800",
        "Invalid UTF-8: Illegal surrogate character 0xdfff",
        "Invalid UTF-8: Illegal surrogate character 0xdabc",
        "Invalid UTF-8 4-byte sequence (0xF0 0x80 ...): overlong encoding",
        "Invalid UTF-8 4-byte sequence (0xF0 0x8F ...): overlong encoding",
        "Invalid UTF-8 4-byte sequence (0xF0 0x8D ...): overlong encoding",
        "Invalid UTF-8 4-byte sequence (0xF4 0x90 ...): code point exceeds U+10FFFF",
        "Invalid UTF-8 start byte 0xf5",
        "Invalid UTF-8 start byte 0xf7",
    };

    // Skipped (not decoded) sequences are reported based on lead and second byte
    static final String[] INVALID_SKIP_MSG = {
        "Invalid UTF-8 start byte 0xc0",
        "Invalid UTF-8 start byte 0xc0",
        "Invalid UTF-8 start byte 0xc1",
        "Invalid UTF-8 start byte 0xc1",
        "Invalid UTF-8: overlong encoding (lead byte 0xe0, second byte 0x80)",
        "Invalid UTF-8: overlong encoding (lead byte 0xe0, second byte 0x80)",
        "Invalid UTF-8: overlong encoding (lead byte 0xe0, second byte 0x9f)",
        "Invalid UTF-8: surrogate (lead byte 0xed, second byte 0xa0)",
        "Invalid UTF-8: surrogate (lead byte 0xed, second byte 0xbf)",
        "Invalid UTF-8: surrogate (lead byte 0xed, second byte 0xaa)",
        "Invalid UTF-8: overlong encoding (lead byte 0xf0, second byte 0x80)",
        "Invalid UTF-8: overlong encoding (lead byte 0xf0, second byte 0x8f)",
        "Invalid UTF-8: overlong encoding (lead byte 0xf0, second byte 0x8d)",
        "Invalid UTF-8: code point beyond U+10FFFF (lead byte 0xf4, second byte 0x90)",
        "Invalid UTF-8 start byte 0xf5",
        "Invalid UTF-8 start byte 0xf7",
    };

    // Shortest-form boundary characters: must still be accepted
    static final int[][] VALID = {
        { 0xC2, 0x80 }, // U+0080
        { 0xDF, 0xBF }, // U+07FF
        { 0xE0, 0xA0, 0x80 }, // U+0800
        { 0xED, 0x9F, 0xBF }, // U+D7FF
        { 0xEE, 0x80, 0x80 }, // U+E000
        { 0xEF, 0xBF, 0xBF }, // U+FFFF
        { 0xF0, 0x90, 0x80, 0x80 }, // U+10000
        { 0xF4, 0x8F, 0xBF, 0xBF }, // U+10FFFF
    };

    static final String[] VALID_DECODED = { "\u0080", "\u07FF", "\u0800",
            "\uD7FF", "\uE000", "\uFFFF", "\uD800\uDC00", "\uDBFF\uDFFF" };

    // Long prefix so that sequence is not in first input buffer
    // (10-Dec-2026, tatu: only used with non-throttled InputStream, as other
    //   modes have no such boundary or have it at every byte)
    private static final String LONG_PREFIX = "x".repeat(9000);

    @Test
    void rejectOverlongInValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (String prefix : _prefixes(mode)) {
                for (int i = 0; i < INVALID.length; ++i) {
                    final int[] seq = INVALID[i];
                    byte[] doc = doc("{\"a\":\"" + prefix, seq, "\"}");
                    try (JsonParser p = createParser(FACTORY, mode, doc)) {
                        assertToken(JsonToken.START_OBJECT, p.nextToken());
                        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        p.getString();
                        fail("Should not pass for mode " + mode + ", sequence " + hex(seq));
                    } catch (StreamReadException e) {
                        verifyException(e, INVALID_MSG[i]);
                    }
                }
            }
        }
    }

    @Test
    void rejectOverlongInSkippedValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (String prefix : _prefixes(mode)) {
                for (int i = 0; i < INVALID.length; ++i) {
                    final int[] seq = INVALID[i];
                    byte[] doc = doc("[\"" + prefix, seq, "\",1]");
                    try (JsonParser p = createParser(FACTORY, mode, doc)) {
                        assertToken(JsonToken.START_ARRAY, p.nextToken());
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        // skip String value without accessing it
                        p.nextToken();
                        fail("Should not pass for mode " + mode + ", sequence " + hex(seq));
                    } catch (StreamReadException e) {
                        verifyException(e, INVALID_SKIP_MSG[i]);
                    }
                }
            }
        }
    }

    @Test
    void rejectOverlongInAposValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (int i = 0; i < INVALID.length; ++i) {
                final int[] seq = INVALID[i];
                byte[] doc = doc("{\"a\":'", seq, "'}");
                try (JsonParser p = createParser(APOS_FACTORY, mode, doc)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    p.getString();
                    fail("Should not pass for mode " + mode + ", sequence " + hex(seq));
                } catch (StreamReadException e) {
                    verifyException(e, INVALID_MSG[i]);
                }
            }
        }
    }

    @Test
    void rejectOverlongInComment() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (int i = 0; i < INVALID.length; ++i) {
                final int[] seq = INVALID[i];
                for (String[] comment : new String[][] {
                        { "/* ", " */" }, { "// ", "\n" }, { "# ", "\n" } }) {
                    byte[] doc = doc("[" + comment[0], seq, comment[1] + "1]");
                    try (JsonParser p = createParser(COMMENTS_FACTORY, mode, doc)) {
                        assertToken(JsonToken.START_ARRAY, p.nextToken());
                        p.nextToken();
                        fail("Should not pass for mode " + mode + ", sequence " + hex(seq));
                    } catch (StreamReadException e) {
                        verifyException(e, INVALID_SKIP_MSG[i]);
                    }
                }
            }
        }
    }

    @Test
    void acceptShortestFormBoundaries() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (int i = 0; i < VALID.length; ++i) {
                byte[] doc = doc("[\"", VALID[i], "\",\"", VALID[i], "\"]");
                try (JsonParser p = createParser(FACTORY, mode, doc)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals(VALID_DECODED[i], p.getString());
                    // second one skipped
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                }
            }
        }
    }

    // [core#363]: same for property names (not lazily decoded)
    @Test
    void rejectSurrogateInName() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            for (int[] seq : new int[][] { { 0xED, 0xA0, 0x80 }, { 0xED, 0xBF, 0xBF } }) {
                try (JsonParser p = createParser(FACTORY, mode, doc("{\"", seq, "\":\"value\"}"))) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    p.nextToken();
                    fail("Should not pass for mode " + mode + ", sequence " + hex(seq));
                } catch (StreamReadException e) {
                    verifyException(e, "Invalid UTF-8");
                }
            }
        }
    }

    private static String[] _prefixes(int mode) {
        return (mode == MODE_INPUT_STREAM) ? new String[] { "", LONG_PREFIX }
            : new String[] { "" };
    }

    static byte[] doc(Object... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (Object part : parts) {
            if (part instanceof String) {
                byte[] bytes = ((String) part).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                b.write(bytes, 0, bytes.length);
            } else {
                for (int x : (int[]) part) {
                    b.write(x);
                }
            }
        }
        return b.toByteArray();
    }

    static String hex(int[] seq) {
        StringBuilder sb = new StringBuilder();
        for (int x : seq) {
            sb.append(String.format("%02X ", x));
        }
        return sb.toString().trim();
    }
}

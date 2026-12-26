package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests to verify that String values are decoded the same regardless of where
 * (relative to start of value, and of input) characters that need special
 * handling are: parsers may scan multiple bytes at a time.
 */
class StringValueScanTest extends JacksonCoreTestBase
{
    private final static int MAX_LEN = 34;

    // Pairs of content as encoded in JSON, decoded value
    private final static String[] SPECIALS = {
        "", "",
        "\\\"", "\"",
        "\\\\", "\\",
        "\\n", "\n",
        "\\u0041", "A",
        "\u007F", "\u007F",
        "\u0080", "\u0080",
        "\u00E9", "\u00E9",
        "\u20AC", "\u20AC",
        "\uD83D\uDE00", "\uD83D\uDE00",
        // neighbors of characters that end scanning
        " !#", " !#",
        "[]", "[]",
    };

    private final JsonFactory JSON_F = newStreamFactory();

    @Test
    void specialCharsAtAllPositions() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int len = 0; len <= MAX_LEN; ++len) {
                for (int pos = 0; pos <= len; ++pos) {
                    for (int i = 0; i < SPECIALS.length; i += 2) {
                        _verifyValue(mode, len, pos, SPECIALS[i], SPECIALS[i+1]);
                    }
                }
            }
        }
    }

    @Test
    void controlCharsAtAllPositions() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int len = 0; len <= MAX_LEN; ++len) {
                for (int pos = 0; pos <= len; ++pos) {
                    for (char c : new char[] { '\u0000', '\t', '\u001F' }) {
                        _verifyControlChar(mode, len, pos, c);
                    }
                }
            }
        }
    }

    // Other accessors need to work after value has been accessed as String
    @Test
    void otherAccessAfterGetString() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int len = 0; len <= MAX_LEN; ++len) {
                final String value = _ascii(len);
                try (JsonParser p = createParser(JSON_F, mode, "[" + q(value) + "]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals(value, p.getString());
                    assertEquals(len, p.getStringLength());
                    assertEquals(value, new String(p.getStringCharacters(),
                            p.getStringOffset(), p.getStringLength()));
                    assertEquals(value, p.getString());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                }
            }
        }
    }

    // Failure for too long value must not be lost: later access needs to fail too
    @Test
    void tooLongValueFailsOnRepeatedAccess() throws Exception
    {
        final int maxLen = 100;
        final JsonFactory f = JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                        .maxStringLength(maxLen).build())
                .build();
        for (int mode : ALL_MODES) {
            // longest allowed value is fine
            try (JsonParser p = createParser(f, mode, "[" + q(_ascii(maxLen)) + "]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals(_ascii(maxLen), p.getString());
                assertEquals(_ascii(maxLen), p.getString());
            }
            for (int len : new int[] { maxLen + 1, maxLen + 50, 250, 5000 }) {
                try (JsonParser p = createParser(f, mode, "[" + q(_ascii(len)) + "]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    for (int i = 0; i < 2; ++i) {
                        try {
                            String str = p.getString();
                            fail("Should not pass, got String of length "+str.length()
                                    +" (value length "+len+", access #"+i+")");
                        } catch (StreamConstraintsException e) {
                            verifyException(e, "String value length");
                        }
                    }
                    try {
                        p.getStringCharacters();
                        fail("Should not pass (value length "+len+")");
                    } catch (StreamConstraintsException e) {
                        verifyException(e, "String value length");
                    }
                }
            }
        }
    }

    private void _verifyValue(int mode, int len, int pos, String special, String decoded)
        throws Exception
    {
        final String prefix = _ascii(pos), suffix = _ascii(len - pos);
        final String exp = prefix + decoded + suffix;
        final String quoted = q(prefix + special + suffix);
        // same value twice: both followed by more content, and at the end of input
        try (JsonParser p = createParser(JSON_F, mode, "[" + quoted + "," + quoted + "]")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals(exp, p.getString());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals(exp, p.getString());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        }
    }

    private void _verifyControlChar(int mode, int len, int pos, char c) throws Exception
    {
        String doc = "[" + q(_ascii(pos) + c + _ascii(len - pos)) + "]";
        try (JsonParser p = createParser(JSON_F, mode, doc)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            try {
                p.nextToken();
                p.getString();
                fail("Should not pass for control char at "+pos+" of "+len);
            } catch (StreamReadException e) {
                verifyException(e, "Illegal unquoted character");
            }
        }
    }

    private static String _ascii(int len)
    {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; ++i) {
            sb.append((char) ('a' + (i % 26)));
        }
        return sb.toString();
    }
}

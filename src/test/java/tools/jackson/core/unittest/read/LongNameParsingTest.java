package tools.jackson.core.unittest.read;

import java.util.Arrays;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reproduction test for:
 * <a href="https://github.com/FasterXML/jackson-core/issues/1516">Issue #1516</a>
 * <p>
 * Buffer overflow bug in {@code UTF8StreamJsonParser._matchLongName()} that causes
 * {@code ArrayIndexOutOfBoundsException} when parsing JSON with long names
 * (longer than 64 characters).
 */
public class LongNameParsingTest
    extends JacksonCoreTestBase
{
    // 65 character name as mentioned in the issue
    private final static String NAME_65 = "01234567890123456789012345678901234567890123456789012345678901234";

    /**
     * Test for the exact case mentioned in issue #1516:
     * A 65-character name should not cause ArrayIndexOutOfBoundsException
     */
    @Test
    void longName65Characters() throws Exception
    {
        assertEquals(65, NAME_65.length(), "Name should be exactly 65 characters");
        String json = "{\"a\": \"123\", \"" + NAME_65 + "\": \"value\"}";

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, json)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());

                // First property
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("a", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("123", p.getString());

                // Second property with long name - this triggers the bug in 1516
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals(NAME_65, p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("value", p.getString());

                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    /**
     * Test multiple long names in the same document; including one (200 chars)
     * long enough to require growing of quad buffer more than once
     */
    @Test
    void multipleLongNames() throws Exception
    {
        final String[] names = {
            "field1_" + "x".repeat(65),
            "field2_" + "y".repeat(70),
            "field3_" + "z".repeat(80),
            "0123456789".repeat(20)
        };
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < names.length; ++i) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(names[i]).append("\": ").append(i + 1);
        }
        final String json = sb.append('}').toString();

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, json)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                for (int i = 0; i < names.length; ++i) {
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals(names[i], p.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(i + 1, p.getIntValue());
                }
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    /**
     * Test long names with UTF-8 multi-byte characters
     */
    @Test
    void longNamesWithUTF8() throws Exception
    {
        // 65+ character name with UTF-8 characters
        String name = "field_\u00E9\u00F1\u00FC_" + "a".repeat(60);
        assertTrue(name.length() >= 65, "Name should be at least 65 characters");
        byte[] jsonBytes = utf8Bytes("{\"" + name + "\": \"test\"}");

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, jsonBytes)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals(name, p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("test", p.getString());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    /**
     * Test using PropertyNameMatcher with long names (64, 65 and 80 characters):
     * this is the code path that triggers the bug in _matchLongName()
     */
    @Test
    void longNamesWithMatcher() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testNamesWithMatcher(mode, "a", NAME_65);
            _testNamesWithMatcher(mode, "shortField",
                    "field64chars_" + "x".repeat(51), // 64 chars
                    "field65chars_" + "y".repeat(52), // 65 chars
                    "field80chars_" + "z".repeat(67)); // 80 chars
        }
    }

    private void _testNamesWithMatcher(int mode, String... names) throws Exception
    {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < names.length; ++i) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(names[i]).append("\": ").append(i + 1);
        }
        final String json = sb.append('}').toString();
        PropertyNameMatcher matcher = JSON_FACTORY.constructNameMatcher(
                Arrays.stream(names).map(Named::fromString).toList(), false);

        try (JsonParser p = createParser(mode, json)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            for (int i = 0; i < names.length; ++i) {
                assertEquals(i, p.nextNameMatch(matcher));
                assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
                assertEquals(names[i], p.currentName());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(i + 1, p.getIntValue());
            }
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    /*
    /**********************************************************************
    /* Long name scanning in UTF8StreamJsonParser (#1778)
    /**********************************************************************
     */

    // All lengths, to end the name at every byte position within a quad
    @Test
    void longNamesAllLengths() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int len = 9; len <= 150; ++len) {
                _verifyLongName(mode, _longName(len), _longName(len));
            }
        }
    }

    // 10-Dec-2026, tatu: Reduced from all lengths 9 - 100, escape at all offsets,
    //    for faster test runs: short and medium names (all quad offsets, both for
    //    escape and end of name), and names around the point of quad buffer
    //    growth (64 bytes), with escape at start or around growth point
    private final static int[] ESCAPED_NAME_LENGTHS = IntStream.concat(
            IntStream.rangeClosed(9, 36), IntStream.rangeClosed(60, 70)).toArray();

    @Test
    void longNamesEscapeAtAnyOffset() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (int len : ESCAPED_NAME_LENGTHS) {
                String plain = _longName(len);
                for (int at = 0; at < len; ++at) {
                    if (len > 36 && at >= 16 && at < 48) {
                        continue;
                    }
                    String json = plain.substring(0, at) + "\\n" + plain.substring(at + 1);
                    String exp = plain.substring(0, at) + "\n" + plain.substring(at + 1);
                    _verifyLongName(mode, json, exp);
                }
            }
        }
    }

    // Name straddling the end of the (8000 byte) input buffer: scanning loop exits
    // with bytes remaining, so the pointer must be synced before the offline call
    // (10-Dec-2026, tatu: no longer with DataInput which has no input buffer; and only
    //   paddings that make name, or quote following it, cross buffer end: was 7900 - 7999)
    @Test
    void longNamesSplitAtInputBufferEnd() throws Exception
    {
        for (int len : new int[] { 13, 27, 40, 66, 90 }) {
            String name = _longName(len);
            for (int pad = 8000 - len - 4; pad < 8000; ++pad) {
                _verifyLongName(MODE_INPUT_STREAM, " ".repeat(pad), name, name);
            }
        }
    }

    private String _longName(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; ++i) {
            sb.append((char) ('a' + (i % 26)));
        }
        return sb.toString();
    }

    private void _verifyLongName(int mode, String rawName, String expName) throws Exception {
        _verifyLongName(mode, "", rawName, expName);
    }

    private void _verifyLongName(int mode, String padding, String rawName, String expName)
        throws Exception
    {
        // second property verifies the input pointer is correct after the name
        String doc = "{" + padding + "\"" + rawName + "\":1,\"x\":2}";
        try (JsonParser p = createParser(mode, doc)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals(expName, p.currentName(), () -> "mode "+mode+", name "+rawName);
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(1, p.getIntValue());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("x", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }
}

package tools.jackson.core.unittest.read.loc;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Set of tests that checks currentLocation() and currentTokenLocation() are as expected
 * during parsing, for both byte- and char-based input.
 */
class LocationDuringParsingTest extends JacksonCoreTestBase
{
    @Test
    void locationsDuringParsing() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            for (LocationTestCase test : LocationTestCase.values()) {
                _testLocations(mode, test);
            }
        }
    }

    // for [core#455]
    @Test
    void eofLocation() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            final String desc = "mode " + mode;
            try (JsonParser p = createParser(mode, "42")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(42, p.getIntValue());
                _assertLocation(desc, _isByteMode(mode), p.currentLocation(), at(1, 3, 2));
                assertNull(p.nextToken());
                _assertLocation(desc, _isByteMode(mode), p.currentLocation(), at(1, 3, 2));
            }
        }
    }

    private void _testLocations(int mode, LocationTestCase test) throws Exception
    {
        final boolean bytes = _isByteMode(mode);
        final String desc = test + " (mode " + mode + ")";
        try (JsonParser p = createParser(mode, test.json)) {
            _assertLocation(desc, bytes, p.currentLocation(), at(1, 1, 0));
            int i = 0;
            while (p.nextToken() != null) {
                _assertLocation(desc, bytes, p.currentTokenLocation(), test.locations[i++]);
            }
            // last LocData is end of input
            assertEquals(test.locations.length, i + 1, desc);
            _assertLocation(desc, bytes, p.currentLocation(), test.locations[i]);
            assertNull(p.nextToken());
            _assertLocation(desc, bytes, p.currentLocation(), test.locations[i]);
        }
    }

    private static boolean _isByteMode(int mode) {
        return (mode == MODE_INPUT_STREAM) || (mode == MODE_INPUT_STREAM_THROTTLED);
    }

    private void _assertLocation(String desc, boolean bytes, TokenStreamLocation loc, LocData exp)
    {
        String expected = String.format("(%d, %d, %d)", exp.line,
                bytes ? exp.byteColumn : exp.column, bytes ? exp.byteOffset : exp.offset);
        String actual = String.format("(%d, %d, %d)", loc.getLineNr(), loc.getColumnNr(),
                bytes ? loc.getByteOffset() : loc.getCharOffset());
        assertEquals(expected, actual, desc);
        assertEquals(-1L, bytes ? loc.getCharOffset() : loc.getByteOffset(), desc);
    }

    record LocData(long line, long column, long offset, long byteColumn, long byteOffset) { }

    static LocData at(long line, long column, long offset) {
        return new LocData(line, column, offset, column, offset);
    }

    // For content with multi-byte UTF-8 characters, byte input differs from char input
    static LocData at(long line, long column, long offset, long byteColumn, long byteOffset) {
        return new LocData(line, column, offset, byteColumn, byteOffset);
    }

    /**
     * Adapted liberally from https://github.com/leadpony/jsonp-test-suite, also
     * released under the Apache License v2.
     */
    enum LocationTestCase
    {
        SIMPLE_VALUE("42", at(1, 1, 0), at(1, 3, 2)),

        SIMPLE_VALUE_WITH_PADDING("   1337  ", at(1, 4, 3), at(1, 10, 9)),

        SIMPLE_VALUE_WITH_MULTIBYTE_CHARS("\"Правда\"",
                at(1, 1, 0),
                // bytes: one for each ", two for each Cyrillic char
                at(1, 9, 8, 15, 14)
        ),

        SIMPLE_VALUE_INCLUDING_SURROGATE_PAIR_CHARS("\"a П 😁\"",
                at(1, 1, 0),
                // chars: surrogate pair counts as two chars;
                // bytes: one for each ", a and space; two for Cyrillic char, four for emoji
                at(1, 9, 8, 12, 11)
        ),

        ARRAY_IN_ONE_LINE("[\"hello\",42,true]",
                at(1, 1, 0), // [
                at(1, 2, 1), // "hello"
                at(1, 10, 9), // 42
                at(1, 13, 12), // true
                at(1, 17, 16), // ]
                at(1, 18, 17) // end of input
        ),

        ARRAY_IN_ONE_LINE_WITH_PADDING("  [ \"hello\" ,   42   ,   true   ]   ",
                at(1, 3, 2), // [
                at(1, 5, 4), // "hello"
                at(1, 17, 16), // 42
                at(1, 26, 25), // true
                at(1, 33, 32), // ]
                at(1, 37, 36) // end of input
        ),

        ARRAY_IN_MULTIPLE_LINES("[\n" + "    \"hello\",\n" + "    42,\n" + "    true\n" + "]",
                at(1, 1, 0), // [
                at(2, 5, 6), // "hello"
                at(3, 5, 19), // 42
                at(4, 5, 27), // true
                at(5, 1, 32), // ]
                at(5, 2, 33) // end of input
        ),

        ARRAY_IN_MULTIPLE_LINES_WITH_WEIRD_SPACING(" [\n" + "  \"hello\" ,  \n" + " 42   ,\n" + "      true\n" + " ]",
                at(1, 2, 1), // [
                at(2, 3, 5), // "hello"
                at(3, 2, 18), // 42
                at(4, 7, 31), // true
                at(5, 2, 37), // ]
                at(5, 3, 38) // end of input
        ),

        ARRAY_IN_MULTIPLE_LINES_CRLF("[\r\n" + "    \"hello\",\r\n" + "    42,\r\n" + "    true\r\n" + "]",
                at(1, 1, 0), // [
                at(2, 5, 7), // "hello"
                at(3, 5, 21), // 42
                at(4, 5, 30), // true
                at(5, 1, 36), // ]
                at(5, 2, 37) // end of input
        ),

        OBJECT_IN_ONE_LINE("{\"first\":\"hello\",\"second\":42}",
                at(1, 1, 0), // {
                at(1, 2, 1), // "first"
                at(1, 10, 9), // "hello"
                at(1, 18, 17), // "second"
                at(1, 27, 26), // 42
                at(1, 29, 28), // }
                at(1, 30, 29) // end of input
        ),

        OBJECT_IN_MULTIPLE_LINES("{\n" + "    \"first\":\"hello\",\n" + "    \"second\":42\n" + "}",
                at(1, 1, 0), // {
                at(2, 5, 6), // "first"
                at(2, 13, 14), // "hello"
                at(3, 5, 27), // "second"
                at(3, 14, 36), // 42
                at(4, 1, 39), // }
                at(4, 2, 40) // end of input
        ),

        OBJECT_IN_MULTIPLE_LINES_CRLF("{\r\n" + "    \"first\":\"hello\",\r\n" + "    \"second\":42\r\n" + "}",
                at(1, 1, 0), // {
                at(2, 5, 7), // "first"
                at(2, 13, 15), // "hello"
                at(3, 5, 29), // "second"
                at(3, 14, 38), // 42
                at(4, 1, 42), // }
                at(4, 2, 43) // end of input
        ),
        ;

        final String json;
        final LocData[] locations;

        LocationTestCase(String json, LocData... locations)
        {
            this.json = json;
            this.locations = locations;
        }
    }
}

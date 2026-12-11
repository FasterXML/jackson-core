package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of additional unit for verifying array parsing, specifically
 * edge cases.
 */
public class ArrayParsingTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory MISSING_VALUES_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_MISSING_VALUES).build();

    @Test
    void testValidEmpty() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[   \n  ]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    @Test
    void testInvalidEmptyMissingClose() throws Exception
    {
        _testInvalid("[ ", "expected close marker for ARRAY");
    }

    @Test
    void testInvalidMissingFieldName() throws Exception
    {
        _testInvalid("[  : 3 ] ", "Unexpected character");
    }

    @Test
    void testInvalidExtraComma() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[ 24, ] ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(24, p.getIntValue());
                StreamReadException e = assertThrows(StreamReadException.class, p::nextToken);
                // (message differs between parsers)
                verifyException(e, "expected a value", "expected a valid value");
            }
        }
    }

    private void _testInvalid(String doc, String expMsg) throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                StreamReadException e = assertThrows(StreamReadException.class, p::nextToken);
                verifyException(e, expMsg);
            }
        }
    }

    /**
     * Tests the missing value as 'null' in an array
     * This needs enabling of the Feature.ALLOW_MISSING_VALUES in JsonParser
     */
    @Test
    void testMissingValueAsNullByEnablingFeature() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(MISSING_VALUES_F, mode, "[ \"a\",,,,\"abc\", ] ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("a", p.getValueAsString());

                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
            }

            // And another take
            try (JsonParser p = createParser(MISSING_VALUES_F, mode, "[,] ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    /**
     * Tests the missing value in an array by not enabling
     * the Feature.ALLOW_MISSING_VALUES
     */
    @Test
    void testMissingValueAsNullByNotEnablingFeature() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[ \"a\",,\"abc\"] ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("a", p.getValueAsString());
                StreamReadException e = assertThrows(StreamReadException.class, p::nextToken);
                verifyException(e, "expected a valid value", "expected a value");
            }
        }
    }

    /**
     * Tests the not missing any value in an array by enabling the
     * Feature.ALLOW_MISSING_VALUES in JsonParser
     */
    @Test
    void testNotMissingValueByEnablingFeature() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(MISSING_VALUES_F, mode, "[ \"a\",\"abc\"] ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertEquals("a", p.getValueAsString());

                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }
}

package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Set of basic unit tests for verifying that Array/Object scopes
 * are properly matched.
 */
public class ParserScopeMatchingTest extends JacksonCoreTestBase
{
    @Test
    void unclosedArray() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[ 1, 2 ")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(2, p.getIntValue());
                try {
                    p.nextToken();
                    fail("Expected an exception for unclosed ARRAY (mode: " + mode + ")");
                } catch (StreamReadException pe) {
                    verifyException(pe, "expected close marker for ARRAY");
                }
            }
        }
    }

    @Test
    void unclosedObject() throws Exception
    {
        _verifyFailure("{ \"key\" : 3  ", "expected close marker for OBJECT",
                JsonToken.START_OBJECT, JsonToken.PROPERTY_NAME, JsonToken.VALUE_NUMBER_INT);
    }

    @Test
    void eofInName() throws Exception
    {
        // DataInput behaves bit differently
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "{ \"abcd")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                try {
                    p.nextToken();
                    fail("Expected an exception for EOF");
                } catch (StreamReadException pe) {
                    verifyException(pe, "Unexpected end-of-input");
                } catch (JacksonException ie) {
                    if (mode != MODE_DATA_INPUT) {
                        fail("Should not end up in here");
                    }
                    verifyException(ie, "end-of-input");
                }
            }
        }
    }

    @Test
    void weirdToken() throws Exception
    {
        _verifyFailure("[ nil ]", "Unrecognized token", JsonToken.START_ARRAY);
    }

    @Test
    void mismatchArrayToObject() throws Exception
    {
        _verifyFailure("[ 1, 2 }", "Unexpected close marker '}': expected ']'",
                JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT, JsonToken.VALUE_NUMBER_INT);
    }

    @Test
    void mismatchObjectToArray() throws Exception
    {
        _verifyFailure("{ ]", "Unexpected close marker ']': expected '}'",
                JsonToken.START_OBJECT);
    }

    @Test
    void missingColon() throws Exception
    {
        // can be either with name, or with value...
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "{ \"a\" \"b\" }")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                try {
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    p.nextToken();
                    fail("Expected an exception for missing semicolon");
                } catch (StreamReadException pe) {
                    verifyException(pe, "was expecting a colon");
                }
            }
        }
    }

    // [core#1394]
    @Test
    void extraEndArray() throws Exception
    {
        _verifyFailure("{ }]", "Unexpected close marker ']': no open Array",
                JsonToken.START_OBJECT, JsonToken.END_OBJECT);
    }

    // [core#1394]
    @Test
    void extraEndObject() throws Exception
    {
        _verifyFailure("[ ]}", "Unexpected close marker '}': no open Object",
                JsonToken.START_ARRAY, JsonToken.END_ARRAY);
    }

    // Verify that given tokens are read successfully (for all modes) and that the
    // next token then fails with expected message
    private void _verifyFailure(String doc, String expMsg, JsonToken... expTokens)
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, doc)) {
                for (JsonToken t : expTokens) {
                    assertToken(t, p.nextToken());
                }
                try {
                    p.nextToken();
                    fail("Expected an exception for doc '"+doc+"' (mode: " + mode + ")");
                } catch (StreamReadException e) {
                    verifyException(e, expMsg);
                }
            }
        }
    }
}

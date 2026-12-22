package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Set of basic unit tests for verifying that the basic parser
 * functionality works as expected.
 */
class AsyncCharEscapingTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    // {padding, bytesPerRead}
    private final static int[][] READ_MODES = {
            { 0, 99 }, { 0, 5 }, { 0, 3 }, { 0, 2 }, { 0, 1 }, { 1, 99 }, { 1, 3 }, { 1, 1 }
    };

    @Test
    void missingLinefeedEscaping() throws Exception
    {
        byte[] doc = _jsonDoc("""
                ["Linefeed: \n."]""");
        for (int[] mode : READ_MODES) {
            _testMissingLinefeedEscaping(doc, mode[0], mode[1]);
        }
    }

    private void _testMissingLinefeedEscaping(byte[] doc, int offset, int readSize)
            throws Exception
    {
        AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, doc, offset);
        assertToken(JsonToken.START_ARRAY, r.nextToken());
        try {
            // This may or may not trigger exception
            JsonToken t = r.nextToken();
            assertToken(JsonToken.VALUE_STRING, t);
            fail("Expected an exception for un-escaped linefeed in string value");
        } catch (StreamReadException jex) {
            verifyException(jex, "has to be escaped");
        }
        r.close();
    }

    @Test
    void simpleEscaping() throws Exception
    {
        // Note: must use escaped backslashes, so that javac won't try to handle
        // escape and inline null char
        final String[][] CASES = {
                { "[\"LF=\\n\"]", "LF=\n" },
                { "[\"NULL:\\u0000!\"]", "NULL:\0!" },
                // Then just a single char escaping
                { "[\"\\u0123\"]", "\u0123" },
                // And then double sequence
                { "[\"\\u0041\\u0043\"]", "AC" },
                // and escape followed by more hex digits
                { "[\"\\u00411234\"]", "A1234" }
        };
        for (String[] testCase : CASES) {
            byte[] doc = _jsonDoc(testCase[0]);
            for (int[] mode : READ_MODES) {
                try (AsyncReaderWrapper r = asyncForBytes(JSON_F, mode[1], doc, mode[0])) {
                    assertToken(JsonToken.START_ARRAY, r.nextToken());
                    assertToken(JsonToken.VALUE_STRING, r.nextToken());
                    assertEquals(testCase[1], r.currentText());
                }
            }
        }
    }
}

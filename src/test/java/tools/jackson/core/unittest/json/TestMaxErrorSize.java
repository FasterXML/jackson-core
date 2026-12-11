package tools.jackson.core.unittest.json;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.StreamReadException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test size of parser error messages
 */
public class TestMaxErrorSize
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    private final static int EXPECTED_MAX_TOKEN_LEN = 256; // ParserBase.MAX_ERROR_TOKEN_LENGTH

    private final static int[] MODES = new int[] {
            MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED, MODE_READER };

    @Test
    void longErrorMessage() throws Exception
    {
        final String DOC = "A".repeat(283);
        for (int mode : MODES) {
            // token truncated
            _testErrorMessage(mode, DOC, "...': was expecting", EXPECTED_MAX_TOKEN_LEN);
        }
    }

    @Test
    void shortErrorMessage() throws Exception
    {
        final String DOC = "A".repeat(137);
        for (int mode : MODES) {
            _testErrorMessage(mode, DOC, "': was expecting", DOC.length());
        }
    }

    private void _testErrorMessage(int mode, String doc, String expectedSuffix, int expTokenLen)
    {
        JsonParser p = createParser(mode, doc);
        try {
            p.nextToken();
            fail("Expected an exception for unrecognized token");
        } catch (StreamReadException jpe) {
            String msg = jpe.getMessage();
            final String expectedPrefix = "Unrecognized token '";
            verifyException(jpe, expectedPrefix);
            verifyException(jpe, expectedSuffix);
            assertTrue(msg.contains(expectedSuffix));
            int tokenLen = msg.indexOf(expectedSuffix) - expectedPrefix.length();
            assertEquals(expTokenLen, tokenLen);
        }
        p.close();
    }
}

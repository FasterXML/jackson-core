package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

// [core#1849]: keyword literal followed by '[' or '{' (without white space)
// must terminate the keyword token, as with blocking parsers
class AsyncKeywordTerminator1849Test extends AsyncTestBase
{
    private final JsonFactory F = newStreamFactory();

    @Test
    void keywordFollowedByStructureAtRoot() throws Exception
    {
        _verifyTokens("true[1]", JsonToken.VALUE_TRUE, JsonToken.START_ARRAY,
                JsonToken.VALUE_NUMBER_INT, JsonToken.END_ARRAY);
        _verifyTokens("null[]", JsonToken.VALUE_NULL, JsonToken.START_ARRAY,
                JsonToken.END_ARRAY);
        _verifyTokens("false{}", JsonToken.VALUE_FALSE, JsonToken.START_OBJECT,
                JsonToken.END_OBJECT);
        _verifyTokens("true{}", JsonToken.VALUE_TRUE, JsonToken.START_OBJECT,
                JsonToken.END_OBJECT);
    }

    @Test
    void keywordFollowedByStructureInContainer() throws Exception
    {
        _verifyFails("[true[1]]", new JsonToken[] { JsonToken.START_ARRAY, JsonToken.VALUE_TRUE },
                "was expecting comma to separate Array entries");
        _verifyFails("[null[]]", new JsonToken[] { JsonToken.START_ARRAY, JsonToken.VALUE_NULL },
                "was expecting comma to separate Array entries");
        _verifyFails("{\"a\":true[1]}", new JsonToken[] { JsonToken.START_OBJECT,
                JsonToken.PROPERTY_NAME, JsonToken.VALUE_TRUE },
                "was expecting comma to separate Object entries");
    }

    private void _verifyTokens(String doc, JsonToken... expected) throws Exception
    {
        final byte[] data = _jsonDoc(doc);
        for (int bytesPerRead = 1; bytesPerRead <= data.length; ++bytesPerRead) {
            _verifyTokens(asyncForBytes(F, bytesPerRead, data, 0), expected);
            _verifyTokens(asyncForByteBuffer(F, bytesPerRead, data, 1), expected);
        }
    }

    private void _verifyTokens(AsyncReaderWrapper p, JsonToken... expected) throws Exception
    {
        try (p) {
            for (JsonToken exp : expected) {
                assertToken(exp, p.nextToken());
            }
            assertNull(p.nextToken());
        }
    }

    private void _verifyFails(String doc, JsonToken[] beforeError, String expMsg) throws Exception
    {
        final byte[] data = _jsonDoc(doc);
        for (int bytesPerRead = 1; bytesPerRead <= data.length; ++bytesPerRead) {
            _verifyFails(asyncForBytes(F, bytesPerRead, data, 0), beforeError, expMsg);
            _verifyFails(asyncForByteBuffer(F, bytesPerRead, data, 1), beforeError, expMsg);
        }
    }

    private void _verifyFails(AsyncReaderWrapper p, JsonToken[] beforeError, String expMsg)
        throws Exception
    {
        try (p) {
            for (JsonToken exp : beforeError) {
                assertToken(exp, p.nextToken());
            }
            p.nextToken();
            fail("Should not pass");
        } catch (StreamReadException e) {
            verifyException(e, expMsg);
        }
    }
}

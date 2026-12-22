package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

// [core#1849]: keyword literal followed by '[' or '{' (without white space)
// must terminate the keyword token, as with blocking parsers
class AsyncKeywordTerminator1849Test extends AsyncTestBase
{
    private final JsonFactory F = newStreamFactory();

    private final JsonFactory F_NON_STD = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .build();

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

    // Multi-byte UTF-8 char right after keyword must not terminate it
    // (signed byte must not pass as "< '0'"): 2-byte, 3-byte and 4-byte cases,
    // letters and non-letters. Error token ends before the non-ASCII char
    // (no raw bytes as garbled chars)
    @Test
    void keywordFollowedByNonAscii() throws Exception
    {
        final JsonToken[] none = new JsonToken[0];
        final JsonToken[] inArray = new JsonToken[] { JsonToken.START_ARRAY };
        for (String suffix : new String[] { "\u00E9", "\u00A0", "\u4E2D", "\uD83D\uDE00" }) {
            for (String kw : new String[] { "true", "false", "null" }) {
                final String exp = "Unrecognized token '" + kw + "':";
                _verifyFails(F, kw + suffix, none, exp);
                _verifyFails(F, "[" + kw + suffix + "]", inArray, exp);
                _verifyFails(F, "[" + kw + suffix + ",1]", inArray, exp);
                _verifyFails(F, "[" + kw + "x" + suffix + "y]", inArray,
                        "Unrecognized token '" + kw + "x':");
            }
            _verifyFails(F_NON_STD, "NaN" + suffix, none, "Unrecognized token 'NaN':");
            _verifyFails(F_NON_STD, "[NaN" + suffix + "]", inArray, "Unrecognized token 'NaN':");
            _verifyFails(F_NON_STD, "[-Infinity" + suffix + "]", inArray,
                    "Unrecognized token '-Infinity':");
        }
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
        _verifyFails(F, doc, beforeError, expMsg);
    }

    private void _verifyFails(JsonFactory f, String doc, JsonToken[] beforeError, String expMsg)
        throws Exception
    {
        final byte[] data = _jsonDoc(doc);
        for (int bytesPerRead = 1; bytesPerRead <= data.length; ++bytesPerRead) {
            _verifyFails(asyncForBytes(f, bytesPerRead, data, 0), beforeError, expMsg);
            _verifyFails(asyncForByteBuffer(f, bytesPerRead, data, 1), beforeError, expMsg);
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

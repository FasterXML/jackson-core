package tools.jackson.core.unittest.tofix.async;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;
import tools.jackson.core.unittest.testutil.failure.JacksonTestFailureExpected;

import static org.junit.jupiter.api.Assertions.fail;

// Tests for handling token decoding fails for non-Root values
// (within Object / Array)
class AsyncTokenBranchNumberErrorTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    @JacksonTestFailureExpected
    @ParameterizedTest
    @ValueSource(strings = { "123true", "1.5false" })
    void mangledNonRootNumber(String value) throws Exception
    {
        try (AsyncReaderWrapper p = asyncForBytes(JSON_F, 1, _jsonDoc("[ "+value+" ]"), 1)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            JsonToken t = p.nextToken();
            fail("Should have gotten an exception; instead got token: "+t);
        } catch (StreamReadException e) {
            verifyException(e, "expected space");
        }
    }
}

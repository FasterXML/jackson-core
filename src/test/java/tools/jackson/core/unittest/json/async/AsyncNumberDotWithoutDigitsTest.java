package tools.jackson.core.unittest.json.async;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests that a number must have at least one digit, even with both
 * leading and trailing decimal point allowed.
 */
class AsyncNumberDotWithoutDigitsTest extends AsyncTestBase
{
    private final static JsonFactory F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .build();

    private final static int[] BYTES_PER_READ = { 1, 2, 3, 5, 100 };

    private final static String EXP_MSG = "Decimal point not followed by a digit";

    @Test
    void dotWithoutDigitsInArray() throws Exception
    {
        for (String value : new String[] { ".", ".e5", "-.", "+.", "-.e5" }) {
            _testFails("[1," + value + "]", JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT);
        }
    }

    @Test
    void dotWithoutDigitsAfterColon() throws Exception
    {
        _testFails("{\"a\":.}", JsonToken.START_OBJECT, JsonToken.PROPERTY_NAME);
    }

    // Root-level value: both with trailing space and ending at end-of-input
    @Test
    void dotWithoutDigitsAtRoot() throws Exception
    {
        for (String json : new String[] { ". ", ".", "-.", "+." }) {
            _testFails(json);
        }
    }

    // Trailing decimal point with integer part, ending at end-of-input, still fine
    @Test
    void trailingDotAtRootEOF() throws Exception
    {
        _forAllReads("1.", p -> {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(1.0, p.getDoubleValue());
        });
    }

    @Test
    void singleDigitAllowed() throws Exception
    {
        _forAllReads("[1.,.5,-.5,-1.,1.e2]", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            for (double exp : new double[] { 1.0, 0.5, -0.5, -1.0, 100.0 }) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(exp, p.getDoubleValue());
            }
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    private void _testFails(String json, JsonToken... expTokens)
    {
        _forAllReads(json, p -> {
            for (JsonToken exp : expTokens) {
                assertToken(exp, p.nextToken());
            }
            try {
                p.nextToken();
                fail("Should not pass");
            } catch (StreamReadException e) {
                verifyException(e, EXP_MSG);
            }
        });
    }

    private void _forAllReads(String json, Consumer<AsyncReaderWrapper> check)
    {
        final byte[] doc = utf8Bytes(json);
        for (int bytesPerRead : BYTES_PER_READ) {
            for (AsyncInput in : AsyncInput.values()) {
                try (AsyncReaderWrapper p = in.wrap(F, bytesPerRead, doc)) {
                    check.accept(p);
                } catch (AssertionError e) {
                    throw new AssertionError("For '" + json + "' (" + in + ", "
                            + bytesPerRead + " bytes/read): " + e.getMessage(), e);
                }
            }
        }
    }
}

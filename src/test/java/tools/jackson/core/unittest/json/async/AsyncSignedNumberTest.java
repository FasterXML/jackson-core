package tools.jackson.core.unittest.json.async;

import java.math.BigInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests that the non-blocking parser decodes signed numbers to correct values,
 * with same text as blocking parsers (sign retained, [core#784]),
 * regardless of chunking. Also that a number starting with {@code 0} does not
 * inherit the sign of a preceding negative number.
 */
class AsyncSignedNumberTest extends AsyncTestBase
{
    private final static JsonFactory F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS)
            .build();

    private final static int[] BYTES_PER_READ = { 1, 2, 3, 5, 100 };

    @Test
    void signedZeroInArray() throws Exception
    {
        _testInArray("+0", JsonToken.VALUE_NUMBER_INT, "+0", 0.0);
        _testInArray("-0", JsonToken.VALUE_NUMBER_INT, "-0", 0.0);
        _testInArray("+00", JsonToken.VALUE_NUMBER_INT, "+0", 0.0);
        _testInArray("-00", JsonToken.VALUE_NUMBER_INT, "-0", 0.0);
        _testInArray("+05", JsonToken.VALUE_NUMBER_INT, "+5", 5.0);
        _testInArray("+0.5", JsonToken.VALUE_NUMBER_FLOAT, "+0.5", 0.5);
        _testInArray("-0.5", JsonToken.VALUE_NUMBER_FLOAT, "-0.5", -0.5);
        _testInArray("+0e2", JsonToken.VALUE_NUMBER_FLOAT, "+0e2", 0.0);
    }

    // Root-level "+0" / "-0" / "0" terminated by end-of-input: exercises the
    // MINOR_NUMBER_PLUSZERO / MINOR_NUMBER_MINUSZERO / MINOR_NUMBER_ZERO branches
    // of `_finishTokenWithEOF` (where sign used to be discarded)
    @Test
    void signedZeroAtRootEOF() throws Exception
    {
        for (String json : new String[] { "+0", "-0", "0" }) {
            _forAllReads(json, p -> {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(json, p.currentText());
                assertEquals(0, p.getIntValue());
            });
        }
    }

    // 18/19-digit values exercise the long fast paths of number decoding
    @Test
    void longValuesWithPlusSign() throws Exception
    {
        _testLong("+999999999999999999", 999999999999999999L);
        _testLong("+0999999999999999999", 999999999999999999L);
        _testLong("+1000000000000000000", 1000000000000000000L);
        _testLong("+9223372036854775807", Long.MAX_VALUE);
        _testLong("-999999999999999999", -999999999999999999L);
        _testLong("-0999999999999999999", -999999999999999999L);
        _testLong("+2147483648", 2147483648L);
    }

    @Test
    void bigIntegerWithPlusSign() throws Exception
    {
        _forAllReads("[+9223372036854775808]", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(new BigInteger("9223372036854775808"), p.getBigIntegerValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    @Test
    void leadingZeroAfterNegative() throws Exception
    {
        _testTwoInts("[-12,0012]", -12, 12);
        _testTwoInts("[-1,05]", -1, 5);
        _testTwoInts("[-1,0]", -1, 0);
        _testTwoInts("[-123456789012,00123456789012]", -123456789012L, 123456789012L);
    }

    @Test
    void leadingZeroFloatAfterNegative() throws Exception
    {
        _forAllReads("[-1,0.5,00.25]", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(-1, p.getIntValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.25, p.getDoubleValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    private void _testLong(String value, long exp) throws Exception
    {
        _forAllReads("[" + value + "]", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(exp, p.getLongValue());
            // sign retained in text, but leading zeroes trimmed
            assertEquals((value.startsWith("+") ? "+" : "") + exp, p.currentText());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    private void _testInArray(String value, JsonToken expToken, String expText,
            double expValue) throws Exception
    {
        _forAllReads("[" + value + "]", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(expToken, p.nextToken());
            assertEquals(expText, p.currentText());
            assertEquals(expValue, p.getDoubleValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    private void _testTwoInts(String json, long first, long second) throws Exception
    {
        _forAllReads(json, p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(first, p.getLongValue());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(second, p.getLongValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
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

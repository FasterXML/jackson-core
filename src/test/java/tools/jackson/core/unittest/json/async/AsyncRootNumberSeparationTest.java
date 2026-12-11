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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests that a root-level number must be followed by white space (or end-of-input),
 * as with blocking parsers, and that malformed numbers are reported
 * regardless of where input chunk boundaries fall
 * (see [core#1506] for the original root-level issue).
 */
class AsyncRootNumberSeparationTest extends AsyncTestBase
{
    private final static JsonFactory F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS)
            .build();

    private final static JsonFactory RS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
            .build();

    private final static int[] BYTES_PER_READ = { 1, 2, 3, 5, 100 };

    private final static String EXP_MISSING_SPACE = "Expected space separating root-level values";

    // Must fail on the very first token: no number returned before the error
    @Test
    void missingSeparatorAfterRootNumber() throws Exception
    {
        for (String json : new String[] {
                "12-3 ", "1.5-2 ", "1e5-1 ", "0-1 ", "-0-1 ", "-.5-.5 ",
                "1[2] ", "1{} ", "1\"a\" ", "1true ", "1.5true ", "1.5false ", "1e5.5 ",
                "0.5x ", "1,2 ", "1]", "1}",
                // [core#1506]: also without trailing space
                "123true", "1.5false"
        }) {
            _testFails(F, json, EXP_MISSING_SPACE);
        }
    }

    // Non-ASCII character reported decoded, if fully buffered; lead byte if not
    @Test
    void nonAsciiAfterRootNumber() throws Exception
    {
        _testFails(F, "1\u00e9 ", EXP_MISSING_SPACE);
        _testFailsWith(AsyncInput.BYTE_ARRAY, "1\u00e9 ", "('\u00e9' (code 233))");
        _testFailsWith(AsyncInput.BYTE_BUFFER, "1.5\u20ac ", "(code 8364 / 0x20ac)");
    }

    // As with blocking parsers, unexpected character just ends the number
    @Test
    void unexpectedCharAfterRootNumber() throws Exception
    {
        for (String json : new String[] { "1.5f ", "1.5D ", "0a ", "0]" }) {
            _testFails(F, json, EXP_MISSING_SPACE);
        }
    }

    // [core#679]: second decimal point fails on the number itself
    @Test
    void secondDecimalPoint() throws Exception
    {
        _testFails(F, "1.5.5 ", "more than one decimal point");
        _testFails(F, "[1.5.5]", "more than one decimal point", JsonToken.START_ARRAY);
        _testFails(F, "[-.5.5]", "more than one decimal point", JsonToken.START_ARRAY);
    }

    // [core#707]: hex literal without feature enabled fails on the number itself
    @Test
    void hexWithoutFeature() throws Exception
    {
        final String EXP = "hexadecimal number literals require enabling";
        _testFails(F, "0x ", EXP);
        _testFails(F, "-0x ", EXP);
        _testFails(F, "[0x]", EXP, JsonToken.START_ARRAY);
        _testFails(F, "[-0x]", EXP, JsonToken.START_ARRAY);
    }

    // Inside Arrays/Objects, as with blocking parsers, unexpected character ends
    // the number, then fails as missing comma (regardless of chunk boundaries)
    @Test
    void unexpectedCharAfterNumberInArray() throws Exception
    {
        _testFailsAfterNumber("[1.5f]", "1.5");
        _testFailsAfterNumber("[1.5D]", "1.5");
        _testFailsAfterNumber("[1e5f]", "1e5");
    }

    // But decimal point must still be followed by a digit
    @Test
    void decimalPointWithoutDigitInArray() throws Exception
    {
        _testFails(F, "[1..5]", "Decimal point not followed by a digit", JsonToken.START_ARRAY);
        _testFails(F, "[1.f]", "Decimal point not followed by a digit", JsonToken.START_ARRAY);
        // Non-ASCII byte ending fraction reported same regardless of chunking
        _testFails(F, "[1.\u00e9]", "(code 195)", JsonToken.START_ARRAY);
    }

    @Test
    void validRootSeparators() throws Exception
    {
        for (String json : new String[] { "1 2", "1\n2", "1\t2", "1\r2", "1\r\n2", "1 2 " }) {
            _forAllReads(F, json, p -> {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(1, p.getIntValue());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(2, p.getIntValue());
                assertNull(p.nextToken());
            });
        }
    }

    // RS (JSON Text Sequences) accepted after root-level number, if enabled
    @Test
    void recordSeparatorAfterRootNumber() throws Exception
    {
        for (String json : new String[] { "1\u001E2", "1.5\u001E2", "1e2\u001E2", "0\u001E2", "-0\u001E2" }) {
            _forAllReads(RS_F, json, p -> {
                assertTrue(p.nextToken().isNumeric());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(2, p.getIntValue());
                assertNull(p.nextToken());
            });
        }
        // but not without feature enabled
        _testFails(F, "1\u001E2", EXP_MISSING_SPACE);
    }

    @Test
    void validRootFloats() throws Exception
    {
        _forAllReads(F, "1.5 .5\n-.25e1 0", p -> {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(1.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(-2.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(0, p.getIntValue());
            assertNull(p.nextToken());
        });
    }

    // Fails right after given tokens (if any): no number returned before the error
    private void _testFails(JsonFactory f, String json, String expMsg, JsonToken... expTokens)
    {
        _forAllReads(f, json, p -> {
            for (JsonToken exp : expTokens) {
                assertToken(exp, p.nextToken());
            }
            try {
                JsonToken t = p.nextToken();
                fail("Should not pass; got token " + t + " ('" + p.currentText() + "')");
            } catch (StreamReadException e) {
                verifyException(e, expMsg);
            }
        });
    }

    // With whole content available at once
    private void _testFailsWith(AsyncInput in, String json, String expMsg)
    {
        try (AsyncReaderWrapper p = in.wrap(F, 100, utf8Bytes(json))) {
            p.nextToken();
            fail("Should not pass");
        } catch (StreamReadException e) {
            verifyException(e, expMsg);
        }
    }

    private void _testFailsAfterNumber(String json, String expText)
    {
        _forAllReads(F, json, p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(expText, p.currentText());
            try {
                JsonToken t = p.nextToken();
                fail("Should not pass; got token " + t);
            } catch (StreamReadException e) {
                verifyException(e, "was expecting comma to separate Array entries");
            }
        });
    }

    private void _forAllReads(JsonFactory f, String json, Consumer<AsyncReaderWrapper> check)
    {
        final byte[] doc = utf8Bytes(json);
        for (int bytesPerRead : BYTES_PER_READ) {
            for (AsyncInput in : AsyncInput.values()) {
                try (AsyncReaderWrapper p = in.wrap(f, bytesPerRead, doc)) {
                    check.accept(p);
                } catch (AssertionError e) {
                    throw new AssertionError("For '" + json + "' (" + in + ", "
                            + bytesPerRead + " bytes/read): " + e.getMessage(), e);
                }
            }
        }
    }
}

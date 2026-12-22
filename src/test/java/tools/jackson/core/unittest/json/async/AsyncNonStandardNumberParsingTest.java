package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncNonStandardNumberParsingTest extends AsyncTestBase
{
    private final static JsonFactory DEFAULT_F = new JsonFactory();

    private final static JsonFactory LEADING_DOT_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static JsonFactory PLUS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .build();

    private final static JsonFactory PLUS_AND_DOT_F = PLUS_F.rebuild()
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static JsonFactory TRAILING_DOT_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static JsonFactory LEADING_ZEROS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS)
            .build();

    @Test
    void defaultsForAsync() throws Exception {
        assertFalse(DEFAULT_F.isEnabled(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS));
    }

    // Without enabling, should get an exception
    @Test
    void nonStandardNumbersDisabled() throws Exception
    {
        _testFailsInArray(DEFAULT_F, "[ 0xc0ffee ]", "Unexpected character ('x'");
        _testFailsInArray(DEFAULT_F, "[ 0XC0FFEE ]", "Unexpected character ('X'");
        _testFailsInArray(DEFAULT_F, "[ -0xc0ffee ]", "Unexpected character ('x'");
        _testFailsInArray(DEFAULT_F, "[ -0.123.456 ]", "Unexpected character ('.'");
        // The format ".NNN" (as opposed to "0.NNN") is not valid JSON
        _testFailsInArray(DEFAULT_F, "[ .123 ]", "Unexpected character ('.'");
        // The format "+NNN" (as opposed to "NNN") is not valid JSON
        _testFailsInArray(DEFAULT_F, "[ +123 ]", "Unexpected character ('+'");
        _testFailsInArray(DEFAULT_F, "[ +0.123 ]", "Unexpected character ('+'");
        // The format "NNN." (as opposed to "NNN") is not valid JSON
        // (the message does not match non-async parsers)
        _testFailsInArray(DEFAULT_F, "[ 123. ]", "Unexpected character (' '");
        // plus sign allowed but leading decimal point not
        _testFailsInArray(PLUS_F, "[ +.123 ]", "Unexpected character ('.'");
    }

    // 09-Oct-2026, tatu: as with blocking parsers, unexpected character ends
    //    the number, then fails as missing comma
    @Test
    void floatAndDoubleMarker() throws Exception
    {
        for (char marker : new char[] { 'f', 'd' }) {
            try (AsyncReaderWrapper p = _createParser(DEFAULT_F, "[ -0.123" + marker + " ]", 1)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals("-0.123", p.currentText());
                p.nextToken();
                fail("Expected exception");
            } catch (StreamReadException e) {
                verifyException(e, "Unexpected character ('" + marker + "'");
            }
        }
    }

    @Test
    void nonStandardNumbersEnabled() throws Exception
    {
        _testValueInArray(LEADING_DOT_F, "[ .123 ]", JsonToken.VALUE_NUMBER_FLOAT, 0.123, "0.123", ".123");
        _testValueInArray(LEADING_DOT_F, "[ -.123 ]", JsonToken.VALUE_NUMBER_FLOAT, -0.123, "-0.123", "-.123");
        _testValueInArray(PLUS_F, "[ +123 ]", JsonToken.VALUE_NUMBER_INT, 123.0, "123", "+123");
        // The async parser retains the leading '+' here too, matching the blocking
        // parsers. Previously the explicit '+' followed by leading zero was lost
        // on the byte-by-byte resumption path.
        _testValueInArray(PLUS_F, "[ +0.123 ]", JsonToken.VALUE_NUMBER_FLOAT, 0.123, "0.123", "+0.123");
        _testValueInArray(PLUS_F, "[ +123.123 ]", JsonToken.VALUE_NUMBER_FLOAT, 123.123, "123.123", "+123.123");
        _testValueInArray(PLUS_AND_DOT_F, "[ +.123 ]", JsonToken.VALUE_NUMBER_FLOAT, 0.123, "0.123", "+.123");
        // may want to work on this to get this match JsonToken.VALUE_NUMBER_INT instead
        _testValueInArray(TRAILING_DOT_F, "[ 123. ]", JsonToken.VALUE_NUMBER_FLOAT, 123.0, "123", "123.");
    }

    @Test
    void leadingZeroesInt() throws Exception
    {
        for (String ws : new String[] { "", " " }) {
            _testLeadingZeroes(ws + "00003", JsonToken.VALUE_NUMBER_INT, 3);
            _testLeadingZeroes("00003" + ws, JsonToken.VALUE_NUMBER_INT, 3);
            _testLeadingZeroes(ws + "-00007", JsonToken.VALUE_NUMBER_INT, -7);
            _testLeadingZeroes("-00007" + ws, JsonToken.VALUE_NUMBER_INT, -7);
            _testLeadingZeroes(ws + "056", JsonToken.VALUE_NUMBER_INT, 56);
            _testLeadingZeroes("056" + ws, JsonToken.VALUE_NUMBER_INT, 56);
            _testLeadingZeroes(ws + "-04", JsonToken.VALUE_NUMBER_INT, -4);
            _testLeadingZeroes("-04" + ws + ws, JsonToken.VALUE_NUMBER_INT, -4);
            _testLeadingZeroes(ws + "0" + Integer.MAX_VALUE, JsonToken.VALUE_NUMBER_INT, Integer.MAX_VALUE);
            _testLeadingZeroes("0" + Integer.MAX_VALUE + ws, JsonToken.VALUE_NUMBER_INT, Integer.MAX_VALUE);
        }
    }

    @Test
    void leadingZeroesFloat() throws Exception
    {
        for (String ws : new String[] { "", "  " }) {
            _testLeadingZeroes(ws + "00.25", JsonToken.VALUE_NUMBER_FLOAT, 0.25);
            _testLeadingZeroes("00.25" + ws, JsonToken.VALUE_NUMBER_FLOAT, 0.25);
            _testLeadingZeroes(ws + "-000.5", JsonToken.VALUE_NUMBER_FLOAT, -0.5);
            _testLeadingZeroes("-000.5" + ws, JsonToken.VALUE_NUMBER_FLOAT, -0.5);
        }
    }

    @Test
    void leadingPeriodFloat() throws Exception
    {
        for (int bytesPerRead : new int[] { 1, 100 }) {
            _testLeadingPeriodFloat(".25", 0.25, bytesPerRead);
            _testLeadingPeriodFloat(" .25 ", 0.25, bytesPerRead);
            _testLeadingPeriodFloat(".1", 0.1, bytesPerRead);
            _testLeadingPeriodFloat(".6125 ", 0.6125, bytesPerRead);
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private void _testFailsInArray(JsonFactory f, String doc, String expMsg)
    {
        try (AsyncReaderWrapper p = _createParser(f, doc, 1)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            p.nextToken();
            fail("Expected exception for: " + doc);
        } catch (StreamReadException e) {
            verifyException(e, expMsg);
        }
    }

    private void _testValueInArray(JsonFactory f, String doc, JsonToken expToken,
            double expDouble, String expDecimal, String expText)
    {
        try (AsyncReaderWrapper p = _createParser(f, doc, 1)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertEquals(expToken, p.nextToken());
            assertEquals(expDouble, p.getDoubleValue());
            assertEquals(expDecimal, p.getDecimalValue().toString());
            assertEquals(expText, p.currentText());
        }
    }

    private void _testLeadingZeroes(String doc, JsonToken expToken, double value)
    {
        // first: verify that we get an exception
        try (AsyncReaderWrapper p = _createParser(DEFAULT_F, doc, 1)) {
            p.nextToken();
            p.currentText();
            fail("Should have thrown an exception for doc <"+doc+">");
        } catch (StreamReadException e) {
            verifyException(e, "invalid numeric value");
        }

        // and then verify it's ok when enabled
        try (AsyncReaderWrapper p = _createParser(LEADING_ZEROS_F, doc, 1)) {
            assertToken(expToken, p.nextToken());
            if (expToken == JsonToken.VALUE_NUMBER_INT) {
                assertEquals((int) value, p.getIntValue());
                assertEquals(String.valueOf((int) value), p.currentText());
            } else {
                assertEquals(String.valueOf(value), p.currentText());
                assertEquals(value, p.getDoubleValue());
            }
        }
    }

    private void _testLeadingPeriodFloat(String doc, double value, int bytesPerRead)
    {
        // first: verify that we get an exception
        try (AsyncReaderWrapper p = _createParser(DEFAULT_F, doc, bytesPerRead)) {
            p.nextToken();
            p.currentText();
            fail("Should have thrown an exception for doc <"+doc+">");
        } catch (StreamReadException e) {
            verifyException(e, "Unexpected character ('.'");
            verifyException(e, "expected a valid value");
        }

        // and then verify it's ok when enabled
        try (AsyncReaderWrapper p = _createParser(LEADING_DOT_F, doc, bytesPerRead)) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(value, p.getDoubleValue());
            assertEquals(doc.trim(), p.currentText());
        }
    }

    private AsyncReaderWrapper _createParser(JsonFactory f, String doc, int bytesPerRead)
    {
        return asyncForBytes(f, bytesPerRead, _jsonDoc(doc), 1);
    }
}

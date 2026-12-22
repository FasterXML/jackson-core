package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncNaNHandlingTest extends AsyncTestBase
{
    private final static JsonFactory DEFAULT_F = new JsonFactory();

    private final static JsonFactory NON_STD_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .build();

    private final static int[] READ_SIZES = { 99, 5, 3, 2, 1 };

    @Test
    void defaultsForAsync() throws Exception {
        assertFalse(DEFAULT_F.isEnabled(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS));
    }

    @Test
    void disallowNaN() throws Exception
    {
        final String JSON = "[ NaN]";

        // without enabling, should get an exception
        for (AsyncInput in : AsyncInput.values()) {
            try (AsyncReaderWrapper p = createParser(DEFAULT_F, JSON, 1, in)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                p.nextToken();
                fail("Expected exception");
            } catch (StreamReadException e) {
                verifyException(e, "non-standard");
            }
        }
    }

    @Test
    void allowNaN() throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            for (int readBytes : READ_SIZES) {
                _testAllowNaN("[ NaN]", readBytes, in);
            }
        }
    }

    // [core#1849]: as with blocking parsers, '[' terminates a non-standard token
    @Test
    void nonStdNumberFollowedByStructure() throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            for (int readBytes : new int[] { 99, 1 }) {
                try (AsyncReaderWrapper p = createParser(NON_STD_F, "[NaN[1]]", readBytes, in)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    p.nextToken();
                    fail("Expected exception");
                } catch (StreamReadException e) {
                    verifyException(e, "was expecting comma to separate Array entries");
                }
            }
        }
    }

    private void _testAllowNaN(String doc, int readBytes, AsyncInput in) throws Exception
    {
        AsyncReaderWrapper p = createParser(NON_STD_F, doc, readBytes, in);
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());

        double d = p.getDoubleValue();
        assertTrue(Double.isNaN(d));
        assertTrue(p.parser().isNaN());
        assertEquals("NaN", p.currentText());

        try {
            /*BigDecimal dec =*/ p.getDecimalValue();
            fail("Should fail when trying to access NaN as BigDecimal");
        } catch (StreamReadException e) {
            // [core#1828]: wrapped, no longer raw `NumberFormatException`
            verifyException(e, "Cannot convert non-numeric value (NaN) to `java.math.BigDecimal`");
        }

        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();

        // finally, should also work with skipping
        p = createParser(NON_STD_F, doc, readBytes, in);
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();
    }

    // [core#1817]: non-blocking parsers must report `isNaN()` like the
    // blocking ones, and a regular number following a non-standard one
    // must not inherit the flag.
    // Tested for both byte-array and ByteBuffer parsers with multiple chunk sizes.
    @Test
    void nonStdNumbersReportIsNaN() throws Exception {
        for (AsyncInput in : AsyncInput.values()) {
            for (int readBytes : READ_SIZES) {
                _testNonStdIsNaN(readBytes, in);
                _testNonStdIsNaNRoot(readBytes, in);
            }
        }
    }

    private void _testNonStdIsNaN(int readBytes, AsyncInput in) throws Exception {
        final String JSON = "[NaN, 1.5, Infinity, 2, -Infinity, 0, +Infinity, 10.5, 25]";
        AsyncReaderWrapper p = createParser(NON_STD_F, JSON, readBytes, in);
        assertFalse(p.parser().isNaN());

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertFalse(p.parser().isNaN());

        // NaN -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("NaN", p.currentText());
        assertTrue(Double.isNaN(p.getDoubleValue()));
        assertTrue(p.parser().isNaN());

        // 1.5 -> false
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("1.5", p.currentText());
        assertEquals(1.5, p.getDoubleValue());
        assertFalse(p.parser().isNaN());

        // Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("Infinity", p.currentText());
        assertEquals(Double.POSITIVE_INFINITY, p.getDoubleValue());
        assertTrue(p.parser().isNaN());

        // 2 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(2, p.getIntValue());
        assertFalse(p.parser().isNaN());

        // -Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("-Infinity", p.currentText());
        assertEquals(Double.NEGATIVE_INFINITY, p.getDoubleValue());
        assertTrue(p.parser().isNaN());

        // 0 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(0, p.getIntValue());
        assertFalse(p.parser().isNaN());

        // +Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("+Infinity", p.currentText());
        assertEquals(Double.POSITIVE_INFINITY, p.getDoubleValue());
        assertTrue(p.parser().isNaN());

        // 10.5 -> false
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals("10.5", p.currentText());
        assertEquals(10.5, p.getDoubleValue());
        assertFalse(p.parser().isNaN());

        // 25 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(25, p.getIntValue());
        assertFalse(p.parser().isNaN());

        assertToken(JsonToken.END_ARRAY, p.nextToken());
        assertFalse(p.parser().isNaN());

        p.close();
    }

    private void _testNonStdIsNaNRoot(int readBytes, AsyncInput in) throws Exception {
        final String JSON = "NaN 1.5 Infinity 2 -Infinity 0 +Infinity 10.5 25";
        AsyncReaderWrapper p = createParser(NON_STD_F, JSON, readBytes, in);
        assertFalse(p.parser().isNaN());

        // NaN -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertTrue(p.parser().isNaN());

        // 1.5 -> false
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertFalse(p.parser().isNaN());

        // Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertTrue(p.parser().isNaN());

        // 2 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertFalse(p.parser().isNaN());

        // -Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertTrue(p.parser().isNaN());

        // 0 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertFalse(p.parser().isNaN());

        // +Infinity -> true
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertTrue(p.parser().isNaN());

        // 10.5 -> false
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertFalse(p.parser().isNaN());

        // 25 -> false
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertFalse(p.parser().isNaN());

        assertNull(p.nextToken());
        assertFalse(p.parser().isNaN());
        p.close();
    }

    @Test
    void disallowInf() throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            // these are serializations of JDK itself (plus sort of alias for first one)
            for (String token : new String[] { "Infinity", "-Infinity", "+Infinity" }) {
                for (int readBytes : new int[] { 99, 1 }) {
                    // without enabling, should get an exception
                    try (AsyncReaderWrapper p = createParser(DEFAULT_F, "[" + token + "]", readBytes, in)) {
                        assertToken(JsonToken.START_ARRAY, p.nextToken());
                        JsonToken t = p.nextToken();
                        fail("Expected exception; got "+t+" (text ["+p.currentText()+"])");
                    } catch (StreamReadException e) {
                        verifyException(e, "Non-standard token '"+token+"'");
                    }
                }
            }
        }
    }

    @Test
    void allowInf() throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            for (int readBytes : READ_SIZES) {
                _testAllowInf("[ Infinity, +Infinity, -Infinity ]", readBytes, in);
            }
            for (int readBytes : new int[] { 99, 1 }) {
                _testAllowInf("[Infinity,+Infinity,-Infinity]", readBytes, in);
                _testAllowInf("[Infinity  ,   +Infinity   ,   -Infinity]", readBytes, in);
            }
        }
    }

    private void _testAllowInf(String doc, int readBytes, AsyncInput in) throws Exception
    {
        // 06-Jun-2017, tatu: Leave out "-INF" and "+INF" for now due to overlap with
        //   somewhat more standard (wrt JDK) "-Infinity" and "+Infinity"

        AsyncReaderWrapper p = createParser(NON_STD_F, doc, readBytes, in);
        assertToken(JsonToken.START_ARRAY, p.nextToken());

        double d;

        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        d = p.getDoubleValue();
        assertEquals("Infinity", p.currentText());
        assertTrue(Double.isInfinite(d));
        assertEquals(Double.POSITIVE_INFINITY, d);
        assertTrue(p.parser().isNaN());

        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        d = p.getDoubleValue();
        assertEquals("+Infinity", p.currentText());
        assertTrue(Double.isInfinite(d));
        assertEquals(Double.POSITIVE_INFINITY, d);
        assertTrue(p.parser().isNaN());

        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        d = p.getDoubleValue();
        assertEquals("-Infinity", p.currentText());
        assertTrue(Double.isInfinite(d));
        assertEquals(Double.NEGATIVE_INFINITY, d);
        assertTrue(p.parser().isNaN());

        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();

        // finally, should also work with skipping
        p = createParser(NON_STD_F, doc, readBytes, in);

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());

        p.close();
    }

    private AsyncReaderWrapper createParser(JsonFactory f, String doc, int readBytes, AsyncInput in)
    {
        byte[] bytes = _jsonDoc(doc);
        return (in == AsyncInput.BYTE_BUFFER) ? asyncForByteBuffer(f, readBytes, bytes, 1)
                : asyncForBytes(f, readBytes, bytes, 1);
    }
}

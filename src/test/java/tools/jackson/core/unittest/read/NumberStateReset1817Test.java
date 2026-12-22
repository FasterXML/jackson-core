package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for [core#1817] (and related): per-number state (NaN, hex, deferred
 * decoding) of one number token must not leak into the next one, for
 * both blocking and non-blocking parsers.
 */
class NumberStateReset1817Test extends AsyncTestBase
{
    private final static JsonFactory F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_HEXADECIMAL_NUMBERS)
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .build();

    private final static String MIXED_DOC = "[0x1F, 12345, NaN, 0x10, 7, 1.5, 0x20, Infinity, 0]";

    // Root-level: hex values ended by separator (not end-of-input), followed by regular ints;
    // trailing space needed for DataInput (cannot detect end of root-level number)
    private final static String ROOT_DOC = "0x10 12345 -0x20 7 ";

    // Deferred decoding state of a floating-point value must not leak into
    // following hex value; root-level so that last hex value ends at end-of-input
    private final static String DEFERRED_DOC = "1.25 0x10 2.5 0x20";

    @Test
    void mixedNumbers() throws Exception
    {
        _verifyAll(MIXED_DOC, MIXED_DOC, (p, src) -> {
            assertToken(JsonToken.START_ARRAY, src.nextToken());
            _verifyInt(p, src.nextToken(), 0x1F);
            _verifyInt(p, src.nextToken(), 12345);
            _verifyNaN(p, src.nextToken(), Double.NaN);
            _verifyInt(p, src.nextToken(), 0x10);
            _verifyInt(p, src.nextToken(), 7);
            _verifyDouble(p, src.nextToken(), 1.5);
            _verifyInt(p, src.nextToken(), 0x20);
            _verifyNaN(p, src.nextToken(), Double.POSITIVE_INFINITY);
            _verifyInt(p, src.nextToken(), 0);
            assertToken(JsonToken.END_ARRAY, src.nextToken());
        });
    }

    @Test
    void rootLevelHexThenInt() throws Exception
    {
        _verifyAll(ROOT_DOC, ROOT_DOC, (p, src) -> {
            _verifyInt(p, src.nextToken(), 0x10);
            _verifyInt(p, src.nextToken(), 12345);
            _verifyInt(p, src.nextToken(), -0x20);
            _verifyInt(p, src.nextToken(), 7);
            assertNull(src.nextToken());
        });
    }

    @Test
    void deferredFloatThenHex() throws Exception
    {
        // trailing space needed for DataInput (cannot detect end of root-level number)
        _verifyAll(DEFERRED_DOC + " ", DEFERRED_DOC, (p, src) -> {
            _verifyDeferred(p, src.nextToken(), "1.25");
            _verifyInt(p, src.nextToken(), 0x10);
            _verifyDeferred(p, src.nextToken(), "2.5");
            _verifyInt(p, src.nextToken(), 0x20);
            assertNull(src.nextToken());
        });
    }

    // Verify with all blocking modes, and non-blocking parsers with different read sizes
    private void _verifyAll(String blockingDoc, String asyncDoc, Verifier v)
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(F, mode, blockingDoc)) {
                v.verify(p, p::nextToken);
            }
        }
        for (int readSize : new int[] { 1, 2, 3, 1000 }) {
            for (boolean bb : new boolean[] { false, true }) {
                try (AsyncReaderWrapper r = _asyncParser(asyncDoc, readSize, bb)) {
                    v.verify(r.parser(), r::nextToken);
                }
            }
        }
    }

    @FunctionalInterface
    interface TokenSource {
        JsonToken nextToken();
    }

    @FunctionalInterface
    interface Verifier {
        void verify(JsonParser p, TokenSource src);
    }

    private AsyncReaderWrapper _asyncParser(String doc, int readSize, boolean byteBuffer) {
        return byteBuffer
                ? asyncForByteBuffer(F, readSize, _jsonDoc(doc), 0)
                : asyncForBytes(F, readSize, _jsonDoc(doc), 0);
    }

    // `getNumberType()` leaves decoding of `double` deferred
    private void _verifyDeferred(JsonParser p, JsonToken t, String exp) {
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, t);
        assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
        assertEquals(exp, p.getString());
    }

    private void _verifyInt(JsonParser p, JsonToken t, int exp) {
        assertToken(JsonToken.VALUE_NUMBER_INT, t);
        assertFalse(p.isNaN());
        assertEquals(exp, p.getIntValue());
        assertEquals((double) exp, p.getDoubleValue());
        // second call uses cached `double` (must not be stale deferred state)
        assertEquals((double) exp, p.getDoubleValue());
    }

    private void _verifyDouble(JsonParser p, JsonToken t, double exp) {
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, t);
        assertFalse(p.isNaN());
        assertEquals(exp, p.getDoubleValue());
    }

    private void _verifyNaN(JsonParser p, JsonToken t, double exp) {
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, t);
        assertTrue(p.isNaN());
        assertEquals(exp, p.getDoubleValue());
    }
}

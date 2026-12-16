package tools.jackson.core.unittest.read;

import java.math.BigInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class NumberOverflowTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory FACTORY = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(1_000_000).build())
            .build();

    // NOTE: this should be long enough to trigger perf problems
    private final static int BIG_NUM_LEN = 199_999;
    private final static String BIG_POS_INTEGER = "9".repeat(BIG_NUM_LEN);

    private final static String BIG_POS_DOC = "["+BIG_POS_INTEGER+"]";
    private final static String BIG_NEG_DOC = "[ -"+BIG_POS_INTEGER+"]";

    @Test
    void simpleLongOverflow() throws Exception
    {
        BigInteger below = BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE);
        BigInteger above = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);

        for (int mode : ALL_MODES) {
            for (BigInteger value : new BigInteger[] { below, above }) {
                try (JsonParser p = createParser(FACTORY, mode, value + " ")) {
                    p.nextToken();
                    try {
                        long x = p.getLongValue();
                        fail("Expected an exception for overflow (input "+p.getString()+"): instead, got long value: "+x);
                    } catch (InputCoercionException e) {
                        verifyException(e, "out of range of `long`");
                        assertEquals(JsonToken.VALUE_NUMBER_INT, e.getInputType());
                        assertEquals(Long.TYPE, e.getTargetType());
                    }
                }
            }
        }
    }

    // `Long.MAX_VALUE` is not representable as `double`: rounds up to 2^63, out of range
    @Test
    void fpToLongAtUpperBound() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (String doc : new String[] { "9223372036854775808.0", "9.223372036854775808E18" }) {
                _verifyFPToLongOverflow(mode, doc, p -> { });
                // and should not matter if accessed as another type first
                _verifyFPToLongOverflow(mode, doc, JsonParser::getFloatValue);
                _verifyFPToLongOverflow(mode, doc, JsonParser::getDoubleValue);
                _verifyFPToLongOverflow(mode, doc, JsonParser::getDecimalValue);
            }
            // Fits only without the fraction
            _verifyFPToLongOverflow(mode, "9223372036854775807.5", p -> { });
            // In range, but rounds up to 2^63 as `double`: exact value needed
            for (String doc : new String[] { "9223372036854775807.0", "9.223372036854775807E18" }) {
                _verifyFPToLong(mode, doc, Long.MAX_VALUE);
                _verifyFPToLong(mode, doc, Long.MAX_VALUE, JsonParser::getFloatValue);
                _verifyFPToLong(mode, doc, Long.MAX_VALUE, JsonParser::getDoubleValue);
                _verifyFPToLong(mode, doc, Long.MAX_VALUE, JsonParser::getDecimalValue);
            }
            _verifyFPToLong(mode, "9223372036854775296.0", 9223372036854775296L);
            // Biggest `double` below 2^63
            _verifyFPToLong(mode, "9223372036854774784.0", 9223372036854774784L);
        }
    }

    @Test
    void fpToLongAtLowerBound() throws Exception
    {
        for (int mode : ALL_MODES) {
            // `Long.MIN_VALUE` is exactly representable as `double`
            _verifyFPToLong(mode, "-9223372036854775808.0", Long.MIN_VALUE);
            // Biggest `double` below -2^63
            _verifyFPToLongOverflow(mode, "-9223372036854777856.0", p -> { });
            // Out of range, but rounds up to -2^63 as `double`: exact value needed
            for (String doc : new String[] { "-9223372036854775809.0", "-9.223372036854775809E18",
                    "-9223372036854775808.5" }) {
                _verifyFPToLongOverflow(mode, doc, p -> { });
                _verifyFPToLongOverflow(mode, doc, JsonParser::getFloatValue);
                _verifyFPToLongOverflow(mode, doc, JsonParser::getDoubleValue);
                _verifyFPToLongOverflow(mode, doc, JsonParser::getDecimalValue);
            }
            _verifyFPToLong(mode, "-9.223372036854775808E18", Long.MIN_VALUE);
            _verifyFPToLong(mode, "-9223372036854775807.5", -Long.MAX_VALUE);
        }
    }

    private void _verifyFPToLong(int mode, String doc, long exp) throws Exception
    {
        _verifyFPToLong(mode, doc, exp, p -> { });
    }

    private void _verifyFPToLong(int mode, String doc, long exp, Consumer<JsonParser> firstAccess)
        throws Exception
    {
        try (JsonParser p = createParser(FACTORY, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            firstAccess.accept(p);
            assertEquals(exp, p.getLongValue());
        }
    }

    private void _verifyFPToLongOverflow(int mode, String doc, Consumer<JsonParser> firstAccess)
        throws Exception
    {
        try (JsonParser p = createParser(FACTORY, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            firstAccess.accept(p);
            InputCoercionException e = assertThrows(InputCoercionException.class, p::getLongValue);
            verifyException(e, "out of range of `long`");
            assertEquals(Long.TYPE, e.getTargetType());
        }
    }

    // Note: only 4 cardinal types; `short`, `byte` and `char` use same code paths

    // [jackson-core#488]
    @Test
    void maliciousIntegralOverflow() throws Exception
    {
        for (int mode : ALL_MODES) {
            for (String doc : new String[] { BIG_POS_DOC, BIG_NEG_DOC }) {
                try (JsonParser p = createParser(FACTORY, mode, doc)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    // failed coercion does not change state, so can check both
                    try {
                        p.getLongValue();
                        fail("Should not pass");
                    } catch (InputCoercionException e) {
                        verifyException(e, "out of range of `long`");
                        verifyException(e, "Integer with "+BIG_NUM_LEN+" digits");
                        assertEquals(JsonToken.VALUE_NUMBER_INT, e.getInputType());
                        assertEquals(Long.TYPE, e.getTargetType());
                    }
                    try {
                        p.getIntValue();
                        fail("Should not pass");
                    } catch (InputCoercionException e) {
                        verifyException(e, "out of range of `int`");
                        verifyException(e, "Integer with "+BIG_NUM_LEN+" digits");
                        assertEquals(JsonToken.VALUE_NUMBER_INT, e.getInputType());
                        assertEquals(Integer.TYPE, e.getTargetType());
                    }
                }
            }
        }
    }

    // [jackson-core#488]
    @Test
    void maliciousBigIntToFloatingPoint() throws Exception
    {
        final double expD = Double.valueOf(BIG_POS_INTEGER);
        final float expF = Float.valueOf(BIG_POS_INTEGER);
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(FACTORY, mode, BIG_POS_DOC)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(expD, p.getDoubleValue());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
            try (JsonParser p = createParser(FACTORY, mode, BIG_POS_DOC)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(expF, p.getFloatValue());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }
}

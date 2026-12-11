package tools.jackson.core.unittest.read;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

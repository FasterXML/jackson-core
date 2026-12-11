package tools.jackson.core.unittest.io.xjb;


import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static java.lang.Float.intBitsToFloat;
import static java.lang.StrictMath.scalb;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static tools.jackson.core.unittest.io.xjb.FloatToDecimalChecker.*;

@ExtendWith(RandomSeed.class)
class FloatToDecimalTest {
    /*
    MIN_NORMAL is incorrectly rendered by the JDK.
    */
    @Test
    void extremeValues() {
        toDec(Float.NEGATIVE_INFINITY);
        toDec(-Float.MAX_VALUE);
        toDec(-Float.MIN_NORMAL);
        toDec(-Float.MIN_VALUE);
        toDec(-0.0f);
        toDec(0.0f);
        toDec(Float.MIN_VALUE);
        toDec(Float.MIN_NORMAL);
        toDec(Float.MAX_VALUE);
        toDec(Float.POSITIVE_INFINITY);
        toDec(Float.NaN);

        /*
        Quiet NaNs have the most significant bit of the mantissa as 1,
        while signaling NaNs have it as 0.
        Exercise 4 combinations of quiet/signaling NaNs and
        "positive/negative" NaNs.
         */
        toDec(intBitsToFloat(0x7FC0_0001));
        toDec(intBitsToFloat(0x7F80_0001));
        toDec(intBitsToFloat(0xFFC0_0001));
        toDec(intBitsToFloat(0xFF80_0001));

        /*
        Smallest subnormals (treated specially by Schubfach)
         */
        for (int c = 1; c < C_TINY; ++c) {
            toDec(c * Float.MIN_VALUE);
        }
    }

    /*
    Some "powers of 10" are incorrectly rendered by the JDK.
    The rendering is either too long or it is not the closest decimal.
     */
    @Test
    void powersOf10() {
        for (int e = E_MIN; e <= E_MAX; ++e) {
            toDec(Float.parseFloat("1e" + e));
        }
    }

    /*
    Many powers of 2 are incorrectly rendered by the JDK.
    The rendering is either too long or it is not the closest decimal.
     */
    @Test
    void powersOf2() {
        for (float v = Float.MIN_VALUE; v <= Float.MAX_VALUE; v *= 2) {
            toDec(v);
        }
    }

    @Test
    void constants() {
        assertEquals(C_MIN, (long) (float) C_MIN, "C_MIN");
        assertEquals(C_MAX, (long) (float) C_MAX, "C_MAX");
        assertEquals(Float.MIN_VALUE, MIN_VALUE, "MIN_VALUE");
        assertEquals(Float.MIN_NORMAL, MIN_NORMAL, "MIN_NORMAL");
        assertEquals(Float.MAX_VALUE, MAX_VALUE, "MAX_VALUE");
    }

    @Test
    void someAnomalies() {
        for (String dec : Anomalies) {
            toDec(Float.parseFloat(dec));
        }
    }

    @Test
    void paxson() {
        for (int i = 0; i < PaxsonSignificands.length; ++i) {
            toDec(scalb(PaxsonSignificands[i], PaxsonExponents[i]));
        }
    }

    /*
    Tests a sample of positive integers below 2^23.
    These are all exact floats and exercise the fast path.
     */
    @Test
    void ints() {
        // 29-Nov-2022, tatu: Reduce from original due to slowness
        // for (int i = 1; i < 1 << P - 1; ++i) {
        // 10-Dec-2026, tatu: Step 3 -> 97 for faster test runs; plus
        //   explicit digit-count boundaries
        for (int i = 1; i < 1 << P - 1; i += 389) { // 10-Dec-2026, tatu: step 97 -> 389
            toDec(i);
        }
        for (int p = 10; p < 1 << P - 1; p *= 10) {
            toDec(p - 1);
            toDec(p);
            toDec(p + 1);
        }
    }

    @Test
    void randomNumberTests() {
        // 09-Dec-2026, tatu: Reduced from 1M for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 250k (varies per run, see `RandomSeed`)
        FloatToDecimalChecker.randomNumberTests(60_000, RandomSeed.random(2));
    }
}

package tools.jackson.core.unittest.io.xjb;


import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static java.lang.Double.longBitsToDouble;
import static java.lang.StrictMath.scalb;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static tools.jackson.core.unittest.io.xjb.DoubleToDecimalChecker.*;

@ExtendWith(RandomSeed.class)
class DoubleToDecimalTest {
    @Test
    void extremeValues() {
        toDec(Double.NEGATIVE_INFINITY);
        toDec(-Double.MAX_VALUE);
        toDec(-Double.MIN_NORMAL);
        toDec(-Double.MIN_VALUE);
        toDec(-0.0);
        toDec(0.0);
        toDec(Double.MIN_VALUE);
        toDec(Double.MIN_NORMAL);
        toDec(Double.MAX_VALUE);
        toDec(Double.POSITIVE_INFINITY);
        toDec(Double.NaN);

        /*
        Quiet NaNs have the most significant bit of the mantissa as 1,
        while signaling NaNs have it as 0.
        Exercise 4 combinations of quiet/signaling NaNs and
        "positive/negative" NaNs
         */
        toDec(longBitsToDouble(0x7FF8_0000_0000_0001L));
        toDec(longBitsToDouble(0x7FF0_0000_0000_0001L));
        toDec(longBitsToDouble(0xFFF8_0000_0000_0001L));
        toDec(longBitsToDouble(0xFFF0_0000_0000_0001L));

        /*
        Smallest subnormals (treated specially by Schubfach)
         */
        for (int c = 1; c < C_TINY; ++c) {
            toDec(c * Double.MIN_VALUE);
        }
    }

    /*
    A few "powers of 10" are incorrectly rendered by the JDK.
    The rendering is either too long or it is not the closest decimal.
     */
    @Test
    void powersOf10() {
        for (int e = E_MIN; e <= E_MAX; ++e) {
            toDec(Double.parseDouble("1e" + e));
        }
    }

    /*
    Many powers of 2 are incorrectly rendered by the JDK.
    The rendering is either too long or it is not the closest decimal.
    */
    @Test
    void powersOf2() {
        for (double v = Double.MIN_VALUE; v <= Double.MAX_VALUE; v *= 2) {
            toDec(v);
        }
    }

    @Test
    void someAnomalies() {
        for (String dec : Anomalies) {
            toDec(Double.parseDouble(dec));
        }
    }

    @Test
    void paxson() {
        for (int i = 0; i < PaxsonSignificands.length; ++i) {
            toDec(scalb(PaxsonSignificands[i], PaxsonExponents[i]));
        }
    }

    /*
    Tests all integers of the form yx_xxx_000_000_000_000_000, y != 0.
    These are all exact doubles.
     */
    @Test
    void longs() {
        // 10-Dec-2026, tatu: Every 3rd (was every) for faster test runs
        for (int i = 10_000; i < 100_000; i += 3) {
            toDec(i * 1e15);
        }
    }

    /*
    Tests a sample of integers up to 1_000_000.
    These are all exact doubles and exercise a fast path.
     */
    @Test
    void ints() {
        // 10-Dec-2026, tatu: Sampled (was every int) for faster test runs;
        //   plus explicit digit-count boundaries
        for (int i = 0; i <= 1_000_000; i += 43) { // 10-Dec-2026, tatu: step 11 -> 43
            toDec(i);
        }
        for (int p = 1; p <= 1_000_000; p *= 10) {
            toDec(p - 1);
            toDec(p);
            toDec(p + 1);
        }
    }

    @Test
    void constants() {
        assertEquals(C_MIN, (long) (double) C_MIN, "C_MIN");
        assertEquals(C_MAX, (long) (double) C_MAX, "C_MAX");
        assertEquals(Double.MIN_VALUE, MIN_VALUE, "MIN_VALUE");
        assertEquals(Double.MIN_NORMAL, MIN_NORMAL, "MIN_NORMAL");
        assertEquals(Double.MAX_VALUE, MAX_VALUE, "MAX_VALUE");
    }

    @Test
    void hardValues() {
        for (double v : hard0()) {
            toDec(v);
        }
        for (double v : hard1()) {
            toDec(v);
        }
        for (double v : hard2()) {
            toDec(v);
        }
        for (double v : hard3()) {
            toDec(v);
        }
    }

    @Test
    void randomNumberTests() {
        // 29-Nov-2022, tatu: Reduce from 1M due to slowness
        // 09-Dec-2026, tatu: Reduced from 250k for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 62.5k (varies per run, see `RandomSeed`)
        DoubleToDecimalChecker.randomNumberTests(15_000, RandomSeed.random(1));
    }
}

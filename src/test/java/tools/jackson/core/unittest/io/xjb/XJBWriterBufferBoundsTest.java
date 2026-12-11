package tools.jackson.core.unittest.io.xjb;

import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.io.xjb.XJBWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that {@link NumberOutput#MAX_DOUBLE_BYTES} / {@link NumberOutput#MAX_FLOAT_BYTES}
 * (and the char[] equivalents) really bound what {@link XJBWriter} touches: the writers use
 * wide (2/4/8-byte) stores, so they can write past the last logical character of the number.
 */
@ExtendWith(RandomSeed.class)
public class XJBWriterBufferBoundsTest
{
    // Longest possible double output: 17 significant digits, sign, and a 3-digit
    // negative exponent -- the case where the exponent digits are written last.
    private final static double LONGEST_DOUBLE = -2.2250738585072014E-308;

    @Test
    public void longestDoubleFitsExactBuffer() {
        assertEquals(24, Double.toString(LONGEST_DOUBLE).length());
        assertDoubleFits(LONGEST_DOUBLE);
        assertDoubleFits(-1.2345678901234567E308);
        assertDoubleFits(1.2345678901234567E-308);
        assertDoubleFits(-Double.MIN_VALUE);
        assertDoubleFits(-Double.MAX_VALUE);
        assertDoubleFits(-Double.MIN_NORMAL);
    }

    @Test
    public void randomDoublesFitExactBuffer() {
        Random r = RandomSeed.random(1234);
        // 09-Dec-2026, tatu: Reduced from 500k for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 125k
        for (int i = 0; i < 30_000; ++i) {
            assertDoubleFits(Double.longBitsToDouble(r.nextLong()));
        }
    }

    @Test
    public void randomFloatsFitExactBuffer() {
        assertFloatFits(-Float.MIN_VALUE);
        assertFloatFits(-Float.MAX_VALUE);
        assertFloatFits(-Float.MIN_NORMAL);
        Random r = RandomSeed.random(1234);
        // 09-Dec-2026, tatu: Reduced from 500k for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 125k
        for (int i = 0; i < 30_000; ++i) {
            assertFloatFits(Float.intBitsToFloat(r.nextInt()));
        }
    }

    // Wide stores touch bytes past the returned offset even for short values,
    // but must stay within MAX_* of `from`
    @Test
    public void shortValuesFitExactBuffer() {
        for (double d : new double[] { 0.001, 1.5, -0.1, 7.0, 1e-5, 123.456, 1e21, 1e22 }) {
            assertDoubleFits(d);
            assertFloatFits((float) d);
        }
    }

    // Write at non-zero offset into exact-size buffers: any store past `from + MAX_*`
    // throws, and nothing before `from` may change
    private final static int OFFSET = 3;

    private void assertDoubleFits(double d) {
        try {
            byte[] bytes = new byte[OFFSET + NumberOutput.MAX_DOUBLE_BYTES];
            NumberOutput.outputDouble(d, bytes, OFFSET);
            char[] chars = new char[OFFSET + NumberOutput.MAX_DOUBLE_CHARS];
            NumberOutput.outputDouble(d, chars, OFFSET);
            assertPrefixUntouched(bytes, chars, d);
        } catch (IndexOutOfBoundsException e) {
            fail("double "+d+" ("+Double.toString(d)+") overflowed buffer: "+e);
        }
    }

    private void assertFloatFits(float f) {
        try {
            byte[] bytes = new byte[OFFSET + NumberOutput.MAX_FLOAT_BYTES];
            NumberOutput.outputFloat(f, bytes, OFFSET);
            char[] chars = new char[OFFSET + NumberOutput.MAX_FLOAT_CHARS];
            NumberOutput.outputFloat(f, chars, OFFSET);
            assertPrefixUntouched(bytes, chars, f);
        } catch (IndexOutOfBoundsException e) {
            fail("float "+f+" ("+Float.toString(f)+") overflowed buffer: "+e);
        }
    }

    private void assertPrefixUntouched(byte[] bytes, char[] chars, Object value) {
        for (int i = 0; i < OFFSET; ++i) {
            // Messages built lazily: eager String concatenation dominated runtime
            final int ix = i;
            assertEquals(0, bytes[i], () -> "byte["+ix+"] modified writing "+value);
            assertEquals(0, chars[i], () -> "char["+ix+"] modified writing "+value);
        }
    }
}

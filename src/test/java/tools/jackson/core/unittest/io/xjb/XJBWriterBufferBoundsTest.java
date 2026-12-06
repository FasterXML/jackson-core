package tools.jackson.core.unittest.io.xjb;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.io.xjb.XJBWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that {@link NumberOutput#MAX_DOUBLE_BYTES} / {@link NumberOutput#MAX_FLOAT_BYTES}
 * (and the char[] equivalents) really bound what {@link XJBWriter} touches: the writers use
 * wide (2/4/8-byte) stores, so they can write past the last logical character of the number.
 */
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
        Random r = new Random(1234);
        for (int i = 0; i < 500_000; ++i) {
            assertDoubleFits(Double.longBitsToDouble(r.nextLong()));
        }
    }

    @Test
    public void randomFloatsFitExactBuffer() {
        assertFloatFits(-Float.MIN_VALUE);
        assertFloatFits(-Float.MAX_VALUE);
        assertFloatFits(-Float.MIN_NORMAL);
        Random r = new Random(1234);
        for (int i = 0; i < 500_000; ++i) {
            assertFloatFits(Float.intBitsToFloat(r.nextInt()));
        }
    }

    // Writers may overwrite bytes/chars past the returned offset (wide stores), even for
    // short values, but never before `from` or at/after `from + MAX_*`
    @Test
    public void writersStayWithinMaxBounds() {
        final double[] doubles = { 0.001, 1.5, -0.1, 7.0, 1e-5, 123.456, 1e21, 1e22,
                Double.MIN_VALUE, LONGEST_DOUBLE, -1.2345678901234567E308 };
        for (double d : doubles) {
            assertDoubleWithinBounds(d);
            assertFloatWithinBounds((float) d);
        }
        Random r = new Random(1234);
        for (int i = 0; i < 100_000; ++i) {
            assertDoubleWithinBounds(Double.longBitsToDouble(r.nextLong()));
            assertFloatWithinBounds(Float.intBitsToFloat(r.nextInt()));
        }
    }

    private final static int OFFSET = 3, PAD = 16;
    private final static byte SENTINEL = (byte) 0x55;

    private void assertDoubleWithinBounds(double d) {
        byte[] bytes = new byte[OFFSET + NumberOutput.MAX_DOUBLE_BYTES + PAD];
        Arrays.fill(bytes, SENTINEL);
        NumberOutput.outputDouble(d, bytes, OFFSET);
        assertBytesUntouched(bytes, NumberOutput.MAX_DOUBLE_BYTES, d);
        char[] chars = new char[OFFSET + NumberOutput.MAX_DOUBLE_CHARS + PAD];
        Arrays.fill(chars, (char) SENTINEL);
        NumberOutput.outputDouble(d, chars, OFFSET);
        assertCharsUntouched(chars, NumberOutput.MAX_DOUBLE_CHARS, d);
    }

    private void assertFloatWithinBounds(float f) {
        byte[] bytes = new byte[OFFSET + NumberOutput.MAX_FLOAT_BYTES + PAD];
        Arrays.fill(bytes, SENTINEL);
        NumberOutput.outputFloat(f, bytes, OFFSET);
        assertBytesUntouched(bytes, NumberOutput.MAX_FLOAT_BYTES, f);
        char[] chars = new char[OFFSET + NumberOutput.MAX_FLOAT_CHARS + PAD];
        Arrays.fill(chars, (char) SENTINEL);
        NumberOutput.outputFloat(f, chars, OFFSET);
        assertCharsUntouched(chars, NumberOutput.MAX_FLOAT_CHARS, f);
    }

    private void assertBytesUntouched(byte[] buf, int max, Object value) {
        for (int i = 0; i < buf.length; ++i) {
            if (i == OFFSET) {
                i += max;
            }
            if (i < buf.length) {
                assertEquals(SENTINEL, buf[i], "byte["+i+"] modified writing "+value);
            }
        }
    }

    private void assertCharsUntouched(char[] buf, int max, Object value) {
        for (int i = 0; i < buf.length; ++i) {
            if (i == OFFSET) {
                i += max;
            }
            if (i < buf.length) {
                assertEquals((char) SENTINEL, buf[i], "char["+i+"] modified writing "+value);
            }
        }
    }

    private void assertDoubleFits(double d) {
        // exact-size buffers: any wide store past the end throws
        try {
            byte[] bytes = new byte[NumberOutput.MAX_DOUBLE_BYTES];
            NumberOutput.outputDouble(d, bytes, 0);
            char[] chars = new char[NumberOutput.MAX_DOUBLE_CHARS];
            NumberOutput.outputDouble(d, chars, 0);
        } catch (IndexOutOfBoundsException e) {
            fail("double "+d+" ("+Double.toString(d)+") overflowed buffer: "+e);
        }
    }

    private void assertFloatFits(float f) {
        try {
            byte[] bytes = new byte[NumberOutput.MAX_FLOAT_BYTES];
            NumberOutput.outputFloat(f, bytes, 0);
            char[] chars = new char[NumberOutput.MAX_FLOAT_CHARS];
            NumberOutput.outputFloat(f, chars, 0);
        } catch (IndexOutOfBoundsException e) {
            fail("float "+f+" ("+Float.toString(f)+") overflowed buffer: "+e);
        }
    }
}

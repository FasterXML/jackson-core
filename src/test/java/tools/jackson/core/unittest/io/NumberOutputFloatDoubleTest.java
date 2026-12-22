package tools.jackson.core.unittest.io;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.io.xjb.XJBWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link NumberOutput#outputFloat} and {@link NumberOutput#outputDouble}
 * (both {@code char[]} and {@code byte[]} variants).
 *
 * Verifies that the NumberOutput methods produce the same output as
 * XJBWriter.toString (that is, {@code NumberOutput.toString(v, true)}),
 * that {@code NumberOutput.toString(v)} matches JDK {@code toString()},
 * that the returned position is correct, that content before the offset is
 * left untouched, and that {@code MAX_FLOAT_CHARS}/{@code MAX_DOUBLE_CHARS}
 * are large enough.
 */
public class NumberOutputFloatDoubleTest
{
    private final static float[] FLOATS = {
        // simple cases; NaN and Infinity are now handled directly
        0f, -0f, 1f, -1f, 1.5f, -1.5f, 3.14f, -3.14f,
        123.456f, -123.456f, 1.0E10f, 1.0E-10f,
        Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
        // boundary conditions
        1.0E7f, 9999999.0f, 0.001f, 0.0009999999f,
        // min/max
        Float.MAX_VALUE, Float.MIN_VALUE, Float.MIN_NORMAL,
        -Float.MAX_VALUE, -Float.MIN_VALUE,
        // longest output
        -Float.MIN_NORMAL,
        // subnormals
        Float.intBitsToFloat(0x00800000), Float.intBitsToFloat(0x00000001),
        Float.intBitsToFloat(0x00000002), Float.intBitsToFloat(0x007fffff),
        // regression
        4.7223665E21f, 8388608.0f, 1.6777216E7f, 3.3554436E7f, 6.7131496E7f,
        1.9310392E-38f, -2.47E-43f, 1.993244E-38f, 4103.9004f, 5.3399997E9f,
        6.0898E-39f, 0.0010310042f, 2.8823261E17f, 7.038531E-26f, 9.2234038E17f,
        6.7108872E7f, 1.0E-44f, 2.816025E14f, 9.223372E18f, 1.5846085E29f,
        1.1811161E19f, 5.368709E18f, 4.6143165E18f, 0.007812537f, 1.4E-45f,
        1.18697724E20f, 1.00014165E-36f, 200f, 3.3554432E7f,
        // rounding
        3.3554448E7f, 8.999999E9f, 3.4366717E10f, 0.33007812f,
        // looks like pow5
        Float.intBitsToFloat(0x5D1502F9), Float.intBitsToFloat(0x5D9502F9),
        Float.intBitsToFloat(0x5E1502F9),
    };

    private final static double[] DOUBLES = {
        // simple cases; NaN and Infinity are now handled directly
        0d, -0d, 1d, -1d, 1.5, -1.5, 3.14d, -3.14d,
        123.456789, -123.456789, 1.0E10, 1.0E-10,
        Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        // boundary conditions
        1.0E7d, 9999999.999999998d, 0.001d, 0.0009999999999999998d,
        // min/max
        Double.MAX_VALUE, Double.MIN_VALUE, Double.MIN_NORMAL,
        -Double.MAX_VALUE, -Double.MIN_VALUE,
        // longest output
        -Double.MIN_NORMAL,
        // subnormals
        Double.longBitsToDouble(0x0010000000000000L), Double.longBitsToDouble(1L),
        Double.longBitsToDouble(2L), Double.longBitsToDouble(0x000FFFFFFFFFFFFFL),
        // regression
        4.940656E-318d, 1.18575755E-316d, 2.989102097996E-312d, 9.0608011534336E15d,
        4.708356024711512E18, 9.409340012568248E18, 1.8531501765868567E21,
        -3.347727380279489E33, 1.9430376160308388E16, -6.9741824662760956E19,
        4.3816050601147837E18,
        // rounding
        -2.109808898695963E16,
    };

    @Test
    public void floatFixedValues() {
        for (float f : FLOATS) {
            for (int offset = 0; offset <= 4; offset++) {
                _assertFloat(f, offset, true);
            }
        }
    }

    @Test
    public void floatRandom() {
        // Round-trip correctness is covered by XJBRoundTripTest; here just verify outputFloat() == toString
        Random r = new Random(42);
        for (int i = 0; i < 20_000; i++) {
            _assertFloat(Float.intBitsToFloat(r.nextInt()), 0, false);
        }
    }

    @Test
    public void doubleFixedValues() {
        for (double d : DOUBLES) {
            for (int offset = 0; offset <= 4; offset++) {
                _assertDouble(d, offset, true);
            }
        }
    }

    @Test
    public void doubleRandom() {
        // Round-trip correctness is covered by XJBRoundTripTest; here just verify outputDouble() == toString
        Random r = new Random(42);
        for (int i = 0; i < 20_000; i++) {
            _assertDouble(Double.longBitsToDouble(r.nextLong()), 0, false);
            _assertDouble((r.nextDouble() - 0.5) * Math.pow(10, r.nextInt(60) - 30), 0, false);
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    // `checkToString`: also verify `NumberOutput.toString()` variants (skipped for
    // random samples as JDK `toString()` is slow)
    private static void _assertFloat(float f, int offset, boolean checkToString) {
        final String expected = XJBWriter.toString(f);
        if (checkToString) {
            assertEquals(expected, NumberOutput.toString(f, true));
            assertEquals(Float.toString(f), NumberOutput.toString(f));
        }
        assertTrue(expected.length() <= NumberOutput.MAX_FLOAT_CHARS,
            () -> String.format("float %s produced '%s' (len=%d) but MAX_FLOAT_CHARS=%d",
                f, expected, expected.length(), NumberOutput.MAX_FLOAT_CHARS));

        char[] cbuf = new char[offset + NumberOutput.MAX_FLOAT_CHARS];
        Arrays.fill(cbuf, 0, offset, '$');
        int end = NumberOutput.outputFloat(f, cbuf, offset);
        final String charsOut = new String(cbuf, offset, end - offset);
        assertEquals(expected, charsOut,
            () -> String.format("float %s (bits=0x%08X), offset %d: outputFloat(char[]) wrote '%s'",
                f, Float.floatToRawIntBits(f), offset, charsOut));

        byte[] bbuf = new byte[offset + NumberOutput.MAX_FLOAT_BYTES];
        Arrays.fill(bbuf, 0, offset, (byte) '$');
        end = NumberOutput.outputFloat(f, bbuf, offset);
        final String bytesOut = new String(bbuf, offset, end - offset, StandardCharsets.ISO_8859_1);
        assertEquals(expected, bytesOut,
            () -> String.format("float %s (bits=0x%08X), offset %d: outputFloat(byte[]) wrote '%s'",
                f, Float.floatToRawIntBits(f), offset, bytesOut));

        _verifyPrefix(cbuf, bbuf, offset);
    }

    private static void _assertDouble(double d, int offset, boolean checkToString) {
        final String expected = XJBWriter.toString(d);
        if (checkToString) {
            assertEquals(expected, NumberOutput.toString(d, true));
            assertEquals(Double.toString(d), NumberOutput.toString(d));
        }
        assertTrue(expected.length() <= NumberOutput.MAX_DOUBLE_CHARS,
            () -> String.format("double %s produced '%s' (len=%d) but MAX_DOUBLE_CHARS=%d",
                d, expected, expected.length(), NumberOutput.MAX_DOUBLE_CHARS));

        char[] cbuf = new char[offset + NumberOutput.MAX_DOUBLE_CHARS];
        Arrays.fill(cbuf, 0, offset, '$');
        int end = NumberOutput.outputDouble(d, cbuf, offset);
        final String charsOut = new String(cbuf, offset, end - offset);
        assertEquals(expected, charsOut,
            () -> String.format("double %s (bits=0x%016X), offset %d: outputDouble(char[]) wrote '%s'",
                d, Double.doubleToRawLongBits(d), offset, charsOut));

        byte[] bbuf = new byte[offset + NumberOutput.MAX_DOUBLE_BYTES];
        Arrays.fill(bbuf, 0, offset, (byte) '$');
        end = NumberOutput.outputDouble(d, bbuf, offset);
        final String bytesOut = new String(bbuf, offset, end - offset, StandardCharsets.ISO_8859_1);
        assertEquals(expected, bytesOut,
            () -> String.format("double %s (bits=0x%016X), offset %d: outputDouble(byte[]) wrote '%s'",
                d, Double.doubleToRawLongBits(d), offset, bytesOut));

        _verifyPrefix(cbuf, bbuf, offset);
    }

    private static void _verifyPrefix(char[] cbuf, byte[] bbuf, int offset) {
        for (int i = 0; i < offset; i++) {
            assertEquals('$', cbuf[i], "char[] offset area corrupted at position " + i);
            assertEquals('$', bbuf[i], "byte[] offset area corrupted at position " + i);
        }
    }
}

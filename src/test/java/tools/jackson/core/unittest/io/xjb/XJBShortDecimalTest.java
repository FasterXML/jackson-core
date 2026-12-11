package tools.jackson.core.unittest.io.xjb;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.io.xjb.XJBWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for doubles that are short decimals (up to 15 significant digits), most
 * of which take the fast path of {@link XJBWriter}: such a decimal is always the
 * shortest one that round-trips, so the output must be numerically equal to it.
 */
@ExtendWith(RandomSeed.class)
public class XJBShortDecimalTest
{
    @Test
    public void shortDecimalsNearFastPathLimits() {
        String[] decimals = {
            "1.5", "0.1", "0.3", "1.1", "2.5E-5", "0.001", "9.999999", "123.456", "1234567.5",
            "1E7", "1E15", "1E16", "1E21", "1E22", "1E23", "9E22", "123456789012345E7",
            "999999999999999E7", "999999999999999E8", "1E-5", "1E-22", "1E-23", "1E-24",
            "123456789012345E-22", "999999999999999E-37", "999999999999999E-38",
            "450359962737049.5", "0.5", "0.25", "0.75", "8.5", "1.7976931348623157E308",
            "1E-323", "1E-300", "1E300", "5E-324"
        };
        for (String s : decimals) {
            _verify(s);
            _verify("-" + s);
        }
    }

    @Test
    public void randomShortDecimals() {
        Random r = RandomSeed.random(1652);
        // 09-Dec-2026, tatu: Reduced from 2M for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 500k
        for (int i = 0; i < 125_000; i++) {
            int digits = 1 + r.nextInt(15);
            long m = 1 + (long) (r.nextDouble() * (Math.pow(10, digits) - 1));
            int e = r.nextInt(80) - 45;
            _verify((r.nextBoolean() ? "-" : "") + m + "E" + e);
        }
    }

    @Test
    public void randomShortDecimalsWideExponents() {
        Random r = RandomSeed.random(7338);
        // 09-Dec-2026, tatu: Reduced from 500k for faster test runs
        // 10-Dec-2026, tatu: Further reduced from 125k
        for (int i = 0; i < 30_000; i++) {
            int digits = 1 + r.nextInt(15);
            long m = 1 + (long) (r.nextDouble() * (Math.pow(10, digits) - 1));
            int e = r.nextInt(580) - 300;
            _verify(m + "E" + e);
        }
    }

    private void _verify(String decimal) {
        double d = Double.parseDouble(decimal);
        byte[] b = new byte[NumberOutput.MAX_DOUBLE_BYTES + 2];
        int end = XJBWriter.writeDouble(d, b, 1);
        String fromBytes = new String(b, 1, end - 1, StandardCharsets.ISO_8859_1);
        char[] c = new char[NumberOutput.MAX_DOUBLE_CHARS + 2];
        end = XJBWriter.writeDouble(d, c, 1);
        assertEquals(fromBytes, new String(c, 1, end - 1), "char[] output for " + decimal);
        assertEquals(fromBytes, XJBWriter.toString(d), "toString() for " + decimal);
        assertEquals(0, new BigDecimal(decimal).compareTo(new BigDecimal(fromBytes)),
                () -> "Expected " + decimal + ", got " + fromBytes);
        // same formatting rules as JDK: plain notation for 10^-3 <= |d| < 10^7
        double abs = Math.abs(d);
        assertEquals(abs < 1e-3 || abs >= 1e7, fromBytes.indexOf('E') >= 0,
                () -> "Notation of " + fromBytes);
    }
}

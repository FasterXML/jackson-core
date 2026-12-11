package tools.jackson.core.unittest.io;

import java.util.Random;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import tools.jackson.core.io.NumberOutput;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class NumberOutputTest
{
    @Test
    void intPrinting() throws Exception
    {
        assertIntPrint(0);
        assertIntPrint(-3);
        assertIntPrint(1234);
        assertIntPrint(-1234);
        assertIntPrint(56789);
        assertIntPrint(-56789);
        assertIntPrint(10000001);
        assertIntPrint(-10000001);
        assertIntPrint(-100000012);
        assertIntPrint(100000012);
        assertIntPrint(1999888777);
        assertIntPrint(-1999888777);
        assertIntPrint(Integer.MAX_VALUE);
        assertIntPrint(Integer.MIN_VALUE);
        assertIntPrint(Integer.MAX_VALUE-1);
        assertIntPrint(Integer.MIN_VALUE+1);

        // Digit-count boundaries (9/10, 99/100, ..., 999999999/1000000000)
        int pow = 1;
        for (int i = 1; i <= 9; ++i) {
            pow *= 10;
            assertIntPrint(pow - 1);
            assertIntPrint(pow);
            assertIntPrint(-(pow - 1));
            assertIntPrint(-pow);
        }

        Random rnd = new Random(12345L);
        for (int i = 0; i < 25_000; ++i) {
            assertIntPrint(rnd.nextInt());
        }
    }

    @Test
    void longPrinting() throws Exception
    {
        // First, let's just cover couple of edge cases
        assertLongPrint(0L, 0);
        assertLongPrint(1L, 0);
        assertLongPrint(-1L, 0);
        assertLongPrint(Long.MAX_VALUE, 0);
        assertLongPrint(Long.MIN_VALUE, 0);
        assertLongPrint(Long.MAX_VALUE-1L, 0);
        assertLongPrint(Long.MIN_VALUE+1L, 0);
        // int/long boundary
        assertLongPrint(Integer.MAX_VALUE, 0);
        assertLongPrint(Integer.MAX_VALUE+1L, 0);
        assertLongPrint(Integer.MIN_VALUE, 0);
        assertLongPrint(Integer.MIN_VALUE-1L, 0);

        // Digit-count boundaries (9/10, ..., 10^18-1/10^18)
        long pow = 1L;
        for (int i = 1; i <= 18; ++i) {
            pow *= 10L;
            assertLongPrint(pow - 1L, 0);
            assertLongPrint(pow, 0);
            assertLongPrint(-(pow - 1L), 0);
            assertLongPrint(-pow, 0);
        }

        Random rnd = new Random(12345L);
        // Bigger value space, need more iterations for long
        for (int i = 0; i < 60_000; ++i) {
            long l = ((long) rnd.nextInt() << 32) | rnd.nextInt();
            assertLongPrint(l, i);
        }
    }

    // // // Tests for divBy1000

    @Test
    void divBy1000Small()
    {
        for (int number = 0; number <= 999_999; ++number) {
            _verifyDivBy1000(number);
        }
    }

    // `divBy1000` is branch-free arithmetic, verified for the full range
    // (see `divBy1000FullRange()`): sampling is enough to catch regressions
    @Test
    void divBy1000Sampled()
    {
        // Loop ends on int overflow
        for (int number = 1_000_000; number > 0; number += 1_009) {
            _verifyDivBy1000(number);
        }
        // and the top end explicitly
        for (int i = 0; i < 1_000; ++i) {
            _verifyDivBy1000(Integer.MAX_VALUE - i);
        }
    }

    // And then full range, not included in CI since code shouldn't change;
    // but has been run to verify full range manually
    @Test
    // Comment out for manual testing:
    @Disabled
    void divBy1000FullRange() {
        // To get to Integer.MAX_VALUE, need to check for overflow
        for (int number = 0; number >= 0; ++number) {
            _verifyDivBy1000(number);
        }
    }

    /*
    /**********************************************************
    /* Internal methods
    /**********************************************************
     */

    private void _verifyDivBy1000(int number)
    {
        int expected = number / 1000;
        int actual = NumberOutput.divBy1000(number);
        if (expected != actual) { // only construct String if fail
            fail("With "+number+" should get "+expected+", got: "+actual);
        }
    }

    // NOTE: `NumberOutput` has no `toString(int)`/`toString(long)`: such calls
    // would bind to `toString(float)`, so only `outputInt()`/`outputLong()` checked
    private void assertIntPrint(int value)
    {
        String exp = ""+value;
        String act = printToString(value);

        if (!exp.equals(act)) {
            assertEquals(exp, act, "Expected conversion (exp '"+exp+"', len "+exp.length()+"; act len "+act.length()+")");
        }
    }

    private void assertLongPrint(long value, int index)
    {
        String exp = ""+value;
        String act = printToString(value);

        if (!exp.equals(act)) {
            assertEquals(exp, act, "Expected conversion (exp '"+exp+"', len "+exp.length()+"; act len "+act.length()+"; number index "+index+")");
        }
    }

    private String printToString(int value)
    {
        char[] buffer = new char[12];
        int offset = NumberOutput.outputInt(value, buffer, 0);
        return new String(buffer, 0, offset);
    }

    private String printToString(long value)
    {
        char[] buffer = new char[22];
        int offset = NumberOutput.outputLong(value, buffer, 0);
        return new String(buffer, 0, offset);
    }
}

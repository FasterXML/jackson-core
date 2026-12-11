package tools.jackson.core.unittest.io;

import java.math.BigInteger;
import java.time.Duration;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import tools.jackson.core.io.NumberInput;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

class NumberInputTest
    extends JacksonCoreTestBase
{
    @Test
    void nastySmallDouble()
    {
        //relates to https://github.com/FasterXML/jackson-core/issues/750
        //prior to jackson v2.14, this value used to be returned as Double.MIN_VALUE
        final String nastySmallDouble = "2.2250738585072012e-308";
        assertEquals(Double.parseDouble(nastySmallDouble), NumberInput.parseDouble(nastySmallDouble, false));
        assertEquals(Double.parseDouble(nastySmallDouble), NumberInput.parseDouble(nastySmallDouble, true));
    }

    @Test
    void parseFloat()
    {
        final String exampleFloat = "1.199999988079071";
        assertEquals(1.1999999f, NumberInput.parseFloat(exampleFloat, false));
        assertEquals(1.1999999f, NumberInput.parseFloat(exampleFloat, true));
        assertEquals(1.2f, (float)NumberInput.parseDouble(exampleFloat, false));
        assertEquals(1.2f, (float)NumberInput.parseDouble(exampleFloat, true));

        final String exampleFloat2 = "7.006492321624086e-46";
        assertEquals("1.4E-45", Float.toString(NumberInput.parseFloat(exampleFloat2, false)));
        assertEquals("1.4E-45", Float.toString(NumberInput.parseFloat(exampleFloat2, true)));
    }

    @Test
    void parseLongBigInteger()
    {
        for (int len : new int[] { 1000, 2000 }) {
            String num = "7".repeat(len);
            assertEquals(new BigInteger(num), NumberInput.parseBigInteger(num, false));
            assertEquals(new BigInteger(num), NumberInput.parseBigInteger(num, true));
        }
    }

    @Test
    void bigIntegerWithRadix()
    {
        final String val = "1ABCDEF";
        final int radix = 16;
        BigInteger expected = new BigInteger(val, radix);
        assertEquals(expected, NumberInput.parseBigIntegerWithRadix(val, radix, true));
        assertEquals(expected, NumberInput.parseBigIntegerWithRadix(val, radix, false));
    }

    @Test
    void bigIntegerWithRadixFromCharArray()
    {
        final int radix = 16;
        for (String num : new String[] { "1ABCDEF", "-1ABCDEF" }) {
            final BigInteger expected = new BigInteger(num, radix);
            final int len = num.length();

            // 1) offset=0, length spans the entire array.
            _verifyBigIntegerWithRadix(expected, num.toCharArray(), 0, len, radix);
            // 2) offset=0, length deliberately shorter than the array (ignore trailing chars).
            _verifyBigIntegerWithRadix(expected, (num + "zz").toCharArray(), 0, len, radix);
            // 3) offset>0, length skips both leading and trailing chars.
            _verifyBigIntegerWithRadix(expected, ("xx" + num + "yy").toCharArray(), 2, len, radix);
        }
    }

    private void _verifyBigIntegerWithRadix(BigInteger expected, char[] ch, int offset, int len, int radix)
    {
        assertEquals(expected, NumberInput.parseBigIntegerWithRadix(ch, offset, len, radix, true));
        assertEquals(expected, NumberInput.parseBigIntegerWithRadix(ch, offset, len, radix, false));
    }

    @Test
    void bigIntegerWithRadixFromCharArrayInvalid()
    {
        // Non-hex characters -> NFE on both paths.
        char[] bad = "GHIJ".toCharArray();
        assertThrows(NumberFormatException.class,
                () -> NumberInput.parseBigIntegerWithRadix(bad, 0, bad.length, 16, true));
        assertThrows(NumberFormatException.class,
                () -> NumberInput.parseBigIntegerWithRadix(bad, 0, bad.length, 16, false));
    }

    @Test
    void parseBigIntegerFailsWithENotation()
    {
        verifyException(assertThrows(NumberFormatException.class,
                () -> NumberInput.parseBigInteger("1e10", false)), "1e10");
    }

    @Test
    void looksLikeValidNumberTrue()
    {
        for (String value : new String[] {
                "0", "1", "-1", "+1", "0001", // last 2 non-JSON
                // https://github.com/FasterXML/jackson-databind/issues/4435
                ".0", "-.0", "+.0", ".01", "-.01", "+.01",
                "0.01", "-0.10", "+0.25", // last non-JSON
                "10.33", "-1.39", "+125.0", // last non-JSON
                "1E10", "-1E10", "1e-10", "1e+10", "+1e+10", "1.4E-45", "1.4e+45",
                // Fully populated form: sign, integer part, fraction, signed exponent
                "+1.2e+3", "-12.34E-56",
                // https://github.com/FasterXML/jackson-core/issues/1308
                "0.", "6.", "65.", "654.", "65432.",
                "-0.", "-6.", "-65.", "-654.", "-65432.",
                "+0.", "+6.", "+65.", "+654.", "+65432."
        }) {
            assertTrue(NumberInput.looksLikeValidNumber(value), "Should be valid: '"+value+"'");
        }
    }

    @Test
    void looksLikeValidNumberFalse()
    {
        // https://github.com/FasterXML/jackson-databind/issues/4435 and
        // https://github.com/FasterXML/jackson-core/issues/1308
        for (String value : new String[] {
                "", " ", "   ", ".", "10_000", "-", "+", "-.", "+.", "-E", "+E",
                "1.2.3", "1.e5", "1e", "1e+", "1e5x", "1e5.0", "--1", "1 ", " 1", "0x1F"
        }) {
            assertFalse(NumberInput.looksLikeValidNumber(value), "Should not be valid: '"+value+"'");
        }
    }

    // [core#1649]: hand-rolled implementation must accept exactly what the
    // original Regexp-based one did
    @Test
    void looksLikeValidNumberMatchesLegacyRegexps()
    {
        final Pattern patternFloat = Pattern.compile("[+-]?[0-9]*[\\.]?[0-9]+([eE][+-]?[0-9]+)?");
        final Pattern patternTrailingDot = Pattern.compile("[+-]?[0-9]+[\\.]");
        // Digit-class bounds ('0', '9') plus the chars just outside it ('/', ':')
        // to catch off-by-one in digit checks; rest are the structural characters
        final char[] alphabet = new char[] { '0', '9', '/', ':', '+', '-', '.', 'e', 'E' };

        // Length 5 needed to reach forms combining both signs ("+1e+1") or
        // integer + fraction + exponent ("1.2e3"); ~66k inputs, runs in ~50 msec
        _verifyAgainstRegexps(patternFloat, patternTrailingDot, alphabet, "", 5);
    }

    private void _verifyAgainstRegexps(Pattern patternFloat, Pattern patternTrailingDot,
            char[] alphabet, String prefix, int remainingLength)
    {
        if (!prefix.isEmpty()) {
            boolean exp = patternFloat.matcher(prefix).matches()
                    || patternTrailingDot.matcher(prefix).matches();
            assertEquals(exp, NumberInput.looksLikeValidNumber(prefix),
                    "Mismatch for input '"+prefix+"'");
        }
        if (remainingLength > 0) {
            for (char c : alphabet) {
                _verifyAgainstRegexps(patternFloat, patternTrailingDot, alphabet,
                        prefix + c, remainingLength - 1);
            }
        }
    }

    // [core#1649]: `null` check is the first branch of the hand-rolled scanner;
    // the exhaustive comparison above only generates non-null Strings
    @Test
    void looksLikeValidNumberNull()
    {
        assertFalse(NumberInput.looksLikeValidNumber(null));
    }

    // [core#1649]: digits are tested as `c >= '0' && c <= '9'`, matching the
    // `[0-9]` of the Regexp that used to do this. `Character.isDigit()` would
    // accept the following, which `parseDouble()`/`parseLong()` then reject
    @Test
    void looksLikeValidNumberNonAsciiDigits()
    {
        assertFalse(NumberInput.looksLikeValidNumber("\u0661\u0662\u0663")); // Arabic-Indic 123
        assertFalse(NumberInput.looksLikeValidNumber("\uFF11\uFF12\uFF13")); // Full-width 123
        assertFalse(NumberInput.looksLikeValidNumber("\u0967\u0968\u0969")); // Devanagari 123
        // ... including mixed with ASCII digits, on either side
        assertFalse(NumberInput.looksLikeValidNumber("1\u0662"));
        assertFalse(NumberInput.looksLikeValidNumber("\u06601"));
        assertFalse(NumberInput.looksLikeValidNumber("1.\u0662"));
        assertFalse(NumberInput.looksLikeValidNumber("1e\u0662"));
    }

    // [core#1649]: the Regexp implementation this replaced had adjacent
    // `[0-9]*` and `[0-9]+` over the same character class, so a failing match
    // had to try every split point between them -- quadratic. Worst case is a
    // long digit run whose only invalid character is the last one; at 1M chars
    // that took minutes, where the scan takes ~1 msec.
    @Test
    void looksLikeValidNumberLongInput()
    {
        final String digits = "9".repeat(1_000_000);

        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertTrue(NumberInput.looksLikeValidNumber(digits));
            assertTrue(NumberInput.looksLikeValidNumber("-"+digits+"."+digits+"e"+digits));
            assertFalse(NumberInput.looksLikeValidNumber(digits+"x"));
            assertFalse(NumberInput.looksLikeValidNumber(digits+"."+digits+"x"));
        });
    }

    @Test
    void parseIntFromCharArray()
    {
        // Test parsing integers from char arrays with lengths 1 to 9 (max for fast path)
        for (String num : new String[] { "5", "42", "123", "1234", "12345", "123456",
                "1234567", "12345678", "123456789" }) {
            assertEquals(Integer.parseInt(num), NumberInput.parseInt(num.toCharArray(), 0, num.length()));
        }

        // Test with offset
        assertEquals(123, NumberInput.parseInt("abc123def".toCharArray(), 3, 3));

        // Test with leading plus sign
        assertEquals(42, NumberInput.parseInt("+42".toCharArray(), 0, 3));
    }

    @Test
    void parseIntFromString()
    {
        // Positive numbers
        assertEquals(0, NumberInput.parseInt("0"));
        assertEquals(5, NumberInput.parseInt("5"));
        assertEquals(42, NumberInput.parseInt("42"));
        assertEquals(123, NumberInput.parseInt("123"));
        assertEquals(999999999, NumberInput.parseInt("999999999"));

        // Negative numbers
        assertEquals(-1, NumberInput.parseInt("-1"));
        assertEquals(-42, NumberInput.parseInt("-42"));
        assertEquals(-123, NumberInput.parseInt("-123"));
        assertEquals(-999999999, NumberInput.parseInt("-999999999"));

        // Boundary values
        assertEquals(Integer.MAX_VALUE, NumberInput.parseInt(String.valueOf(Integer.MAX_VALUE)));
        assertEquals(Integer.MIN_VALUE, NumberInput.parseInt(String.valueOf(Integer.MIN_VALUE)));
    }

    @Test
    void parseLongFromCharArray()
    {
        // Test 10, 15 and 18 digit numbers
        for (String num : new String[] { "1234567890", "123456789012345", "123456789012345678" }) {
            assertEquals(Long.parseLong(num), NumberInput.parseLong(num.toCharArray(), 0, num.length()));
        }
    }

    @Test
    void parseLong19Digits()
    {
        // Test parsing exactly 19 digit numbers
        char[] ch19 = "1234567890123456789".toCharArray();
        assertEquals(1234567890123456789L, NumberInput.parseLong19(ch19, 0, false));
        assertEquals(-1234567890123456789L, NumberInput.parseLong19(ch19, 0, true));

        // Test with offset
        char[] chOffset = "xxx9223372036854775807".toCharArray();
        assertEquals(9223372036854775807L, NumberInput.parseLong19(chOffset, 3, false));
    }

    @Test
    void parseLongFromString()
    {
        // Short values (delegates to parseInt)
        assertEquals(0L, NumberInput.parseLong("0"));
        assertEquals(123L, NumberInput.parseLong("123"));
        assertEquals(-456L, NumberInput.parseLong("-456"));

        // Long values
        assertEquals(12345678901L, NumberInput.parseLong("12345678901"));
        assertEquals(-12345678901L, NumberInput.parseLong("-12345678901"));

        // Boundary values
        assertEquals(Long.MAX_VALUE, NumberInput.parseLong(String.valueOf(Long.MAX_VALUE)));
        assertEquals(Long.MIN_VALUE, NumberInput.parseLong(String.valueOf(Long.MIN_VALUE)));
    }

    // Checks both char[] and String variants
    @Test
    void inLongRange()
    {
        // Values clearly in range
        _verifyInLongRange(true, "12345", false);
        _verifyInLongRange(true, "12345", true);

        // Boundary testing - Long.MAX_VALUE = 9223372036854775807 (19 digits)
        _verifyInLongRange(true, "9223372036854775807", false);
        // Just above Long.MAX_VALUE
        _verifyInLongRange(false, "9223372036854775808", false);

        // Long.MIN_VALUE = -9223372036854775808 (19 digits without sign)
        _verifyInLongRange(true, "9223372036854775808", true);
        // Just above Long.MIN_VALUE magnitude
        _verifyInLongRange(false, "9223372036854775809", true);

        // 20 digits - always too large
        _verifyInLongRange(false, "12345678901234567890", false);
    }

    private void _verifyInLongRange(boolean expected, String num, boolean negative)
    {
        assertEquals(expected, NumberInput.inLongRange(num.toCharArray(), 0, num.length(), negative),
                "char[] '"+num+"', negative="+negative);
        assertEquals(expected, NumberInput.inLongRange(num, negative),
                "String '"+num+"', negative="+negative);
    }
}

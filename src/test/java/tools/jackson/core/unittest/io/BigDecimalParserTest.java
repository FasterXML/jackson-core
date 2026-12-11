package tools.jackson.core.unittest.io;

import java.math.BigDecimal;

import tools.jackson.core.io.BigDecimalParser;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BigDecimalParserTest extends JacksonCoreTestBase
{
    private final static String LONG_INVALID = "A".repeat(1500);

    @Test
    void longInvalidStringParse() {
        _verifyLongInvalid(assertThrows(NumberFormatException.class,
                () -> BigDecimalParser.parse(LONG_INVALID)));
        _verifyLongInvalid(assertThrows(NumberFormatException.class,
                () -> BigDecimalParser.parseWithFastParser(LONG_INVALID)));
    }

    @Test
    void longValidStringParse() {
        String num = genLongValidString(247);
        assertEquals(250, num.length());
        _verifyParse(num);
        _verifyParse(genLongValidString(500));
    }

    @Test
    void issueDatabind4694() {
        // 12-Jan-2025, tatu: Cannot easily expose FastBigDecimalParser yet, leave out
        // assertEquals(expected, JavaBigDecimalParser.parseBigDecimal(str));
        _verifyParse("-11000." + "0".repeat(652));
    }

    private void _verifyLongInvalid(NumberFormatException nfe) {
        assertTrue(nfe.getMessage().startsWith("Value \"AAAAA"), "exception message starts as expected?");
        assertTrue(nfe.getMessage().contains("truncated"), "exception message value contains truncated");
    }

    // Parse from String and char[], with both default and fast parser
    private void _verifyParse(String num) {
        final BigDecimal exp = new BigDecimal(num);
        final char[] arr = num.toCharArray();
        assertEquals(exp, BigDecimalParser.parse(num));
        assertEquals(exp, BigDecimalParser.parse(arr, 0, arr.length));
        assertEquals(exp, BigDecimalParser.parseWithFastParser(num));
        assertEquals(exp, BigDecimalParser.parseWithFastParser(arr, 0, arr.length));
    }

    private static String genLongValidString(int len) {
        return "0." + "0".repeat(len) + "1";
    }
}

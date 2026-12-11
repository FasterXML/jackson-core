package tools.jackson.core.unittest.io;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.io.BigIntegerParser;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BigIntegerParserTest extends JacksonCoreTestBase {

    private final static String LONG_INVALID = "A".repeat(1500);

    @Test
    void fastParseBigIntegerFailsWithENotation() {
        assertThrows(NumberFormatException.class,
                () -> BigIntegerParser.parseWithFastParser("2e308"));
    }

    @Test
    void longStringFastParseBigInteger() {
        final char[] buf = LONG_INVALID.toCharArray();
        _verifyLongInvalid(assertThrows(NumberFormatException.class,
                () -> BigIntegerParser.parseWithFastParser(LONG_INVALID)), null);
        _verifyLongInvalid(assertThrows(NumberFormatException.class,
                () -> BigIntegerParser.parseWithFastParser(LONG_INVALID, 8)), "radix 8");
        _verifyLongInvalid(assertThrows(NumberFormatException.class,
                () -> BigIntegerParser.parseWithFastParser(buf, 0, buf.length, 8)), "radix 8");
    }

    @Test
    void fastParseBigIntegerCharArrayHexSlice() {
        // Decode 0xDEADBEEFCAFEBABE0123 from within a larger buffer to verify
        // that offset/length are honored and no intermediate String is required.
        char[] buf = ("xx" + "DEADBEEFCAFEBABE0123" + "yy").toCharArray();
        BigInteger actual = BigIntegerParser.parseWithFastParser(buf, 2, 20, 16);
        assertEquals(new BigInteger("DEADBEEFCAFEBABE0123", 16), actual);
    }

    private void _verifyLongInvalid(NumberFormatException nfe, String radixMsg) {
        final String msg = nfe.getMessage();
        assertTrue(msg.startsWith("Value \"AAAAA"), "exception message starts as expected?");
        assertTrue(msg.contains("truncated"), "exception message value contains: truncated");
        assertTrue(msg.contains("BigInteger"), "exception message value contains: BigInteger");
        if (radixMsg != null) {
            assertTrue(msg.contains(radixMsg), "exception message value contains: "+radixMsg);
        }
    }
}

package tools.jackson.core.unittest;

import org.junit.jupiter.api.Test;

import tools.jackson.core.Base64Variant;
import tools.jackson.core.util.ByteArrayBuilder;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for class {@link Base64Variant}.
 */
class Base64VariantTest extends JacksonCoreTestBase
{
    private final static String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    // name, no padding, padding char 'L', max line length 3
    private final Base64Variant VARIANT = new Base64Variant(ALPHABET, ALPHABET, false, 'L', 3);

    @Test
    void accessors() {
        assertEquals(ALPHABET, VARIANT.getName());
        assertEquals(ALPHABET, VARIANT.toString());
        assertFalse(VARIANT.usesPadding());
        assertEquals('L', VARIANT.getPaddingChar());
        assertEquals((byte) 'L', VARIANT.getPaddingByte());
        assertEquals(3, VARIANT.getMaxLineLength());
    }

    @Test
    void equality() {
        assertTrue(VARIANT.equals(VARIANT));
        assertFalse(VARIANT.equals(ALPHABET));
    }

    @Test
    void encodeWithLinefeeds() {
        assertEquals("\"AAAA\\nAAAA\\nAAAA\\n\"", VARIANT.encode(new byte[9], true));
    }

    @Test
    void decode() {
        ByteArrayBuilder bb = new ByteArrayBuilder();
        VARIANT.decode("PEM", bb);
        assertArrayEquals(new byte[] { 0x3C, 0x43 }, bb.toByteArray());

        try {
            VARIANT.decode("-%8en$9m=>$m", new ByteArrayBuilder());
            fail("Expecting exception: IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertEquals(Base64Variant.class.getName(), e.getStackTrace()[0].getClassName());
        }
    }
}

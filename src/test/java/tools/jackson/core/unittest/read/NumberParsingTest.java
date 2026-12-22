package tools.jackson.core.unittest.read;

import java.io.ByteArrayInputStream;
import java.io.CharArrayReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.io.NumberInput;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the basic parser
 * functionality works as expected.
 *<p>
 * Tests that decode floating-point values run both with the default
 * factory (which has {@link StreamReadFeature#USE_FAST_DOUBLE_PARSER} enabled)
 * and one with JDK floating-point parsing.
 */
@SuppressWarnings("resource")
class NumberParsingTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory JDK_FP_F = JsonFactory.builder()
            .disable(StreamReadFeature.USE_FAST_DOUBLE_PARSER)
            .build();

    private final static JsonFactory[] FACTORIES = { JSON_FACTORY, JDK_FP_F };

    private final static String ISSUE_4694_VALUE = "-11000." + "0".repeat(652);

    /*
    /**********************************************************************
    /* Tests, Boolean (why here?)
    /**********************************************************************
     */

    @Test
    void simpleBoolean() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, "[ true ]");
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertTrue(p.getBooleanValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }
    }

    // Fraction starting exactly at a text buffer segment boundary: lengths
    // of integer part cover the first segment sizes. Fresh factory per parse
    // so that recycled (possibly grown) text buffers don't shift boundaries
    @Test
    void fractionAtTextSegmentBoundary() throws Exception
    {
        for (int mode : new int[] { MODE_READER_THROTTLED, MODE_INPUT_STREAM_THROTTLED }) {
            for (int len = 1; len < 990; ++len) { // below default max number length
                final String num = "1".repeat(len) + ".5";
                try (JsonParser p = createParser(newStreamFactory(), mode, "[" + num + "]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(num, p.getString());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Tests, Int
    /**********************************************************************
     */

    @Test
    void simpleInt() throws Exception
    {
        for (int EXP_I : new int[] { 1234, -999, 0, 1, -2, 123456789 }) {
            for (int mode : ALL_MODES) {
                _testSimpleInt(EXP_I, mode);
            }
        }
    }

    private void _testSimpleInt(int EXP_I, int mode)
    {
        String DOC = "[ "+EXP_I+" ]";
        JsonParser p = createParser(mode, DOC);
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonParser.NumberType.INT, p.getNumberType());
        assertEquals(JsonParser.NumberTypeFP.UNKNOWN, p.getNumberTypeFP());
        assertTrue(p.isExpectedNumberIntToken());
        assertEquals(""+EXP_I, p.getString());

        if (((short) EXP_I) == EXP_I) {
            assertEquals((short) EXP_I, p.getShortValue());
            if (((byte) EXP_I) == EXP_I) {
                assertEquals((byte) EXP_I, p.getByteValue());
            } else {
                // verify overflow
                try {
                    p.getByteValue();
                    fail("Should get exception for non-byte value "+EXP_I);
                } catch (InputCoercionException e) {
                    verifyException(e, "Numeric value");
                    verifyException(e, "out of range");
                }
            }
        } else {
            // verify overflow
            try {
                p.getShortValue();
                fail("Should get exception for non-short value "+EXP_I);
            } catch (InputCoercionException e) {
                verifyException(e, "Numeric value");
                verifyException(e, "out of range");
            }
        }

        assertEquals(EXP_I, p.getIntValue());
        assertEquals(EXP_I, p.getValueAsInt(EXP_I + 3));
        assertEquals(EXP_I, p.getValueAsInt());
        assertEquals(EXP_I, p.getLongValue());
        assertEquals((double) EXP_I, p.getDoubleValue());
        assertEquals(BigDecimal.valueOf(EXP_I), p.getDecimalValue());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();

        DOC = String.valueOf(EXP_I);
        p = createParser(mode, DOC + " "); // DataInput requires separator
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertTrue(p.isExpectedNumberIntToken());
        assertEquals(DOC, p.getString());

        int i = p.getIntValue();

        assertEquals(EXP_I, i);
        assertEquals(EXP_I, p.getLongValue());
        assertEquals((double) EXP_I, p.getDoubleValue());
        assertEquals(BigDecimal.valueOf(EXP_I), p.getDecimalValue());
        p.close();

        // and finally, coercion from double to int; couple of variants
        DOC = String.valueOf(EXP_I)+".0";
        for (JsonFactory f : FACTORIES) {
            p = createParser(f, mode, DOC + " ");
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertFalse(p.isExpectedNumberIntToken());
            assertEquals(EXP_I, p.getValueAsInt());
            p.close();

            p = createParser(f, mode, DOC + " ");
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(EXP_I, p.getValueAsInt(0));
            p.close();
        }
    }

    @Test
    void intRange() throws Exception
    {
        // let's test with readers and streams, separate code paths:
        for (int mode : ALL_MODES) {
            String DOC = "[ "+Integer.MAX_VALUE+","+Integer.MIN_VALUE+" ]";
            JsonParser p = createParser(mode, DOC);
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertEquals(Integer.MAX_VALUE, p.getIntValue());

            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertEquals(Integer.MIN_VALUE, p.getIntValue());
            p.close();
        }
    }

    @Test
    void intParsing() throws Exception
    {
        char[] testChars = "123456789".toCharArray();

        assertEquals(3, NumberInput.parseInt(testChars, 2, 1));
        assertEquals(123, NumberInput.parseInt(testChars, 0, 3));
        assertEquals(2345, NumberInput.parseInt(testChars, 1, 4));
        assertEquals(9, NumberInput.parseInt(testChars, 8, 1));
        assertEquals(456789, NumberInput.parseInt(testChars, 3, 6));
        assertEquals(23456, NumberInput.parseInt(testChars, 1, 5));
        assertEquals(123456789, NumberInput.parseInt(testChars, 0, 9));

        testChars = "32".toCharArray();
        assertEquals(32, NumberInput.parseInt(testChars, 0, 2));
        testChars = "189".toCharArray();
        assertEquals(189, NumberInput.parseInt(testChars, 0, 3));

        testChars = "10".toCharArray();
        assertEquals(10, NumberInput.parseInt(testChars, 0, 2));
        assertEquals(0, NumberInput.parseInt(testChars, 1, 1));
    }

    @Test
    void intParsingWithStrings() throws Exception
    {
        assertEquals(3, NumberInput.parseInt("3"));
        assertEquals(3, NumberInput.parseInt("+3"));
        assertEquals(0, NumberInput.parseInt("0"));
        assertEquals(-3, NumberInput.parseInt("-3"));
        assertEquals(27, NumberInput.parseInt("27"));
        assertEquals(-31, NumberInput.parseInt("-31"));
        assertEquals(271, NumberInput.parseInt("271"));
        assertEquals(-131, NumberInput.parseInt("-131"));
        assertEquals(2709, NumberInput.parseInt("2709"));
        assertEquals(-9999, NumberInput.parseInt("-9999"));
        assertEquals(Integer.MIN_VALUE, NumberInput.parseInt(""+Integer.MIN_VALUE));
        assertEquals(Integer.MAX_VALUE, NumberInput.parseInt(""+Integer.MAX_VALUE));
    }

    @Test
    void longParsingWithStrings() throws Exception
    {
        assertEquals(3, NumberInput.parseLong("3"));
        assertEquals(3, NumberInput.parseLong("+3"));
        assertEquals(0, NumberInput.parseLong("0"));
        assertEquals(-3, NumberInput.parseLong("-3"));
        assertEquals(27, NumberInput.parseLong("27"));
        assertEquals(-31, NumberInput.parseLong("-31"));
        assertEquals(271, NumberInput.parseLong("271"));
        assertEquals(-131, NumberInput.parseLong("-131"));
        assertEquals(2709, NumberInput.parseLong("2709"));
        assertEquals(-9999, NumberInput.parseLong("-9999"));
        assertEquals(1234567890123456789L, NumberInput.parseLong("1234567890123456789"));
        assertEquals(-1234567890123456789L, NumberInput.parseLong("-1234567890123456789"));
        assertEquals(Long.MIN_VALUE, NumberInput.parseLong(""+Long.MIN_VALUE));
        assertEquals(Integer.MIN_VALUE-1, NumberInput.parseLong(""+(Integer.MIN_VALUE-1)));
        assertEquals(Long.MAX_VALUE, NumberInput.parseLong(""+Long.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE+1, NumberInput.parseLong(""+(Integer.MAX_VALUE+1)));
    }

    @Test
    void intAndLongOverflow() {
        // Integer.MAX_VALUE + 1, Integer.MIN_VALUE - 1
        for (String value : new String[] { "2147483648", "-2147483649" }) {
            try {
                NumberInput.parseInt(value);
                fail("expected NumberFormatException");
            } catch (NumberFormatException nfe) {
                verifyException(nfe, "For input string: \""+value+"\"");
            }
        }
        // Long.MAX_VALUE + 1, Long.MIN_VALUE - 1
        for (String value : new String[] { "9223372036854775808", "-9223372036854775809" }) {
            try {
                NumberInput.parseLong(value);
                fail("expected NumberFormatException");
            } catch (NumberFormatException nfe) {
                verifyException(nfe, "For input string: \""+value+"\"");
            }
        }
    }

    // Found by oss-fuzzer
    @Test
    void veryLongIntRootValue() throws Exception
    {
        // For some reason running multiple will tend to hide the issue;
        // possibly due to re-use of some buffers
        // (space at end mostly important for DataInput)
        final String DOC = "-2" + "0".repeat(220) + " ";
        try (JsonParser p = createParser(newStreamFactory(), MODE_DATA_INPUT, DOC)) {
            assertToken(p.nextToken(), JsonToken.VALUE_NUMBER_INT);
            assertNotNull(p.getBigIntegerValue());
        }
    }

    /*
    /**********************************************************************
    /* Tests, Long
    /**********************************************************************
     */

    @Test
    void simpleLong() throws Exception
    {
        final long EXP_L = 12345678907L;
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, "[ "+EXP_L+" ]");
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            // beyond int, should be long
            assertEquals(JsonParser.NumberType.LONG, p.getNumberType());
            assertEquals(""+EXP_L, p.getString());

            assertEquals(EXP_L, p.getLongValue());
            // Should get an exception if trying to convert to int
            try {
                p.getIntValue();
                fail("Should get exception for non-int value "+EXP_L);
            } catch (InputCoercionException e) {
                verifyException(e, "out of range");
                assertEquals(JsonToken.VALUE_NUMBER_INT, e.getInputType());
                assertEquals(Integer.TYPE, e.getTargetType());
            }
            assertEquals((double) EXP_L, p.getDoubleValue());
            assertEquals(BigDecimal.valueOf(EXP_L), p.getDecimalValue());
            p.close();
        }
    }

    @Test
    void longRange() throws Exception
    {
        final long belowMinInt = -1L + Integer.MIN_VALUE;
        final long aboveMaxInt = 1L + Integer.MAX_VALUE;
        final long belowMaxLong = -1L + Long.MAX_VALUE;
        final long aboveMinLong = 1L + Long.MIN_VALUE;
        final long[] values = { Long.MAX_VALUE, Long.MIN_VALUE, aboveMaxInt,
                belowMinInt, belowMaxLong, aboveMinLong };
        final String input = "[ "+Long.MAX_VALUE+","+Long.MIN_VALUE+","+aboveMaxInt+", "+belowMinInt+","+belowMaxLong+", "+aboveMinLong+" ]";
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, input);
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            for (long exp : values) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(JsonParser.NumberType.LONG, p.getNumberType());
                assertEquals(exp, p.getLongValue());
            }
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }
    }

    @Test
    void longParsing() throws Exception
    {
        char[] testChars = "123456789012345678".toCharArray();

        assertEquals(123456789012345678L, NumberInput.parseLong(testChars, 0, testChars.length));
    }

    @Test
    void longBoundsChecks() throws Exception
    {
        String minLong = String.valueOf(Long.MIN_VALUE).substring(1);
        String belowMinLong = BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE)
                .toString().substring(1);
        String maxLong = String.valueOf(Long.MAX_VALUE);
        String aboveMaxLong = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE).toString();
        final String VALUE_491 = "1323372036854775807"; // is within range (JACKSON-491)
        final String OVERFLOW =  "9999999999999999999"; // and this one is clearly out

        assertTrue(NumberInput.inLongRange(minLong, true));
        assertTrue(NumberInput.inLongRange(maxLong, false));
        assertTrue(NumberInput.inLongRange(VALUE_491, true));
        assertTrue(NumberInput.inLongRange(VALUE_491, false));

        assertFalse(NumberInput.inLongRange(OVERFLOW, false));
        assertFalse(NumberInput.inLongRange(OVERFLOW, true));
        assertFalse(NumberInput.inLongRange(belowMinLong, true));
        assertFalse(NumberInput.inLongRange(aboveMaxLong, false));

        char[] cbuf = minLong.toCharArray();
        assertTrue(NumberInput.inLongRange(cbuf, 0, cbuf.length, true));
        cbuf = maxLong.toCharArray();
        assertTrue(NumberInput.inLongRange(cbuf, 0, cbuf.length, false));
        cbuf = VALUE_491.toCharArray();
        assertTrue(NumberInput.inLongRange(cbuf, 0, cbuf.length, true));
        assertTrue(NumberInput.inLongRange(cbuf, 0, cbuf.length, false));

        cbuf = OVERFLOW.toCharArray();
        assertFalse(NumberInput.inLongRange(cbuf, 0, cbuf.length, true));
        assertFalse(NumberInput.inLongRange(cbuf, 0, cbuf.length, false));

        cbuf = aboveMaxLong.toCharArray();
        assertFalse(NumberInput.inLongRange(cbuf, 0, cbuf.length, false));
    }

    /*
    /**********************************************************************
    /* Tests, BigXxx
    /**********************************************************************
     */

    @Test
    void bigDecimalRange() throws Exception
    {
        // let's test first values outside of Long range
        final BigInteger small = BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE);
        final BigInteger big = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
        final String input = "[ "+small+"  ,  "+big+"]";
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, input);
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
            assertEquals(small, p.getBigIntegerValue());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
            assertEquals(big, p.getBigIntegerValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            p.close();
        }
    }

    // for [core#78]
    @Test
    void bigNumbers() throws Exception
    {
        final String NUMBER_STR = "1".repeat(520); // input buffer is 512 bytes by default
        BigInteger biggie = new BigInteger(NUMBER_STR);

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, NUMBER_STR + " ")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
                assertEquals(NUMBER_STR, p.getString());
                assertEquals(biggie, p.getBigIntegerValue());
            }
        }
    }

    @Test
    void intsWith19Chars() throws Exception
    {
        for (String value : new String[] { "9223372036854775808", "9999999999999999999" }) {
            BigInteger biggie = new BigInteger(value);
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(mode, value + " ")) {
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
                    assertEquals(biggie, p.getBigIntegerValue());
                    assertEquals(value, p.getString());
                }
            }
        }
    }

    // Related to [core#1135]: JsonParser.isNaN() should not be fooled
    // by possible Double overflow
    @Test
    void biggerThanFloatHandling() throws Exception
    {
        BigDecimal tooBig = BigDecimal.valueOf(Double.MAX_VALUE);
        tooBig = tooBig.add(tooBig);
        // Otherwise becomes an int, need to add fractional part
        tooBig = tooBig.add(BigDecimal.valueOf(0.25));
        String tooBigString = tooBig.toPlainString();

        // sanity check that it is beyond Double range:
        assertTrue(Double.valueOf(tooBigString).isInfinite());

        for (JsonFactory f : FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, tooBigString +" ")) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    // NOTE! We MUST NOT call `p.getNumberType()` as that would make
                    // it `NumberType.DOUBLE`
                    assertFalse(p.isNaN());
                    assertEquals(tooBigString, p.getString());
                    assertEquals(tooBig, p.getDecimalValue());
                    assertFalse(p.isNaN());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Tests, int/long/BigInteger via E-notation (engineering)
    /**********************************************************************
     */

    @Test
    void integralsWithENotation() throws Exception {
        // slightly bigger than Double.MAX_VALUE (we need to avoid parsing as double in this case)
        final BigInteger LARGE = new BigDecimal("2e308").toBigInteger();
        for (JsonFactory f : FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, "1e5 ")) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(100000L, p.getBigIntegerValue().longValue());
                }
                try (JsonParser p = createParser(f, mode, "1e5 ")) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(100000L, p.getLongValue());
                }
                try (JsonParser p = createParser(f, mode, "1e5 ")) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(100000, p.getIntValue());
                }
                try (JsonParser p = createParser(f, mode, "2e308 ")) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(LARGE, p.getBigIntegerValue());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Tests, floating point (basic)
    /**********************************************************************
     */

    @Test
    void simpleDouble() throws Exception
    {
        final String[] INPUTS = new String[] {
            "1234.00", "2.1101567E-16", "1.0e5", "0.0", "1.0", "-1.0",
            "-0.5", "-12.9", "-999.0",
            "2.5e+5", "9e4", "-12e-3", "0.25",
        };
        for (JsonFactory f : FACTORIES) {
            for (int mode : ALL_MODES) {
                for (String STR : INPUTS) {
                    // First in array
                    double EXP_D = Double.parseDouble(STR);
                    JsonParser p = createParser(f, mode, "["+STR+"] ");
                    assertToken(JsonToken.START_ARRAY, p.nextToken());

                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(STR, p.getString());
                    assertEquals(EXP_D, p.getDoubleValue());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                    if (mode != MODE_DATA_INPUT) {
                        assertNull(p.nextToken());
                    }
                    p.close();

                    // then outside
                    p = createParser(f, mode, STR + " ");
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(STR, p.getString());
                    if (mode != MODE_DATA_INPUT) {
                        assertNull(p.nextToken());
                    }
                    p.close();
                }
            }
        }
    }

    // [core#146]: floating-point value split across input buffer boundary
    // 10-Dec-2026, tatu: Only check positions around multiples of 500 (which include
    //   4000-char and 8000-byte input buffer boundaries), not every position from
    //   500 to 9000, for faster test runs
    @Test
    void floatBoundary146() throws Exception
    {
        final char[] chars = new char[9010];
        final byte[] bytes = new byte[9010];
        for (int base = 500; base <= 9000; base += 500) {
            for (int i = base - 8; i < base + 3; ++i) {
                Arrays.fill(chars, 0, i, ' ');
                Arrays.fill(bytes, 0, i, (byte) ' ');
                for (int j = 0; j < 5; ++j) {
                    chars[i + j] = "-1e-1".charAt(j);
                    bytes[i + j] = (byte) "-1e-1".charAt(j);
                }
                try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                        new CharArrayReader(chars, 0, i+5))) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                }
                try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                        new ByteArrayInputStream(bytes, 0, i+5))) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Tests, misc other
    /**********************************************************************
     */

    @Test
    void numbers() throws Exception
    {
        final String DOC = "[ -13, 8100200300, 13.5, 0.00010, -2.033 ]";

        for (JsonFactory f : FACTORIES) {
            for (int mode : ALL_MODES) {
                JsonParser p = createParser(f, mode, DOC);

                assertToken(JsonToken.START_ARRAY, p.nextToken());

                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(-13, p.getIntValue());
                assertEquals(-13L, p.getLongValue());
                assertEquals(-13., p.getDoubleValue());
                assertEquals("-13", p.getString());

                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(8100200300L, p.getLongValue());
                // Should get exception for overflow:
                try {
                    /*int x =*/ p.getIntValue();
                    fail("Expected an exception for overflow");
                } catch (InputCoercionException e) {
                    verifyException(e, "out of range of `int`");
                }
                assertEquals(8100200300.0, p.getDoubleValue());
                assertEquals("8100200300", p.getString());

                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(13, p.getIntValue());
                assertEquals(13L, p.getLongValue());
                assertEquals(13.5, p.getDoubleValue());
                assertEquals("13.5", p.getString());

                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(0, p.getIntValue());
                assertEquals(0L, p.getLongValue());
                assertEquals(0.00010, p.getDoubleValue());
                assertEquals("0.00010", p.getString());

                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(-2, p.getIntValue());
                assertEquals(-2L, p.getLongValue());
                assertEquals(-2.033, p.getDoubleValue());
                assertEquals("-2.033", p.getString());

                assertToken(JsonToken.END_ARRAY, p.nextToken());

                p.close();
            }
        }
    }

    /**
     * Method that tries to test that number parsing works in cases where
     * input is split between buffer boundaries.
     */
    @Test
    void parsingOfLongerSequences() throws Exception
    {
        double[] values = new double[] { 0.01, -10.5, 2.1e9, 4.0e-8 };
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < values.length; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(values[i]);
        }
        String segment = sb.toString();

        int COUNT = 1000;
        sb = new StringBuilder(COUNT * segment.length() + 20);
        sb.append("[");
        for (int i = 0; i < COUNT; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(segment);
            sb.append('\n');
            // let's add somewhat arbitrary number of spaces
            int x = (i & 3);
            if (i > 300) {
                x += i % 5;
            }
            while (--x > 0) {
                sb.append(' ');
            }
        }
        sb.append("]");
        String DOC = sb.toString();

        for (JsonFactory f : FACTORIES) {
            for (int input = 0; input < 2; ++input) {
                JsonParser p;

                if (input == 0) {
                    p = createParserUsingStream(f, DOC, "UTF-8");
                } else {
                    p = f.createParser(ObjectReadContext.empty(), DOC);
                }

                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (int i = 0; i < COUNT; ++i) {
                    for (double d : values) {
                        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                        assertEquals(d, p.getDoubleValue());
                    }
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                p.close();
            }
        }
    }

    // [jackson-core#157]
    // 19-Dec-2022, tatu: Reduce length so as not to hit too-long-number limit
    @Test
    void longNumbers() throws Exception
    {
        final String NUM = "9".repeat(900);
        final String doc = "[ "+NUM+" ]";
        // force use of new factory, just in case (might still recycle same buffers tho?)
        JsonFactory f = new JsonFactory();
        for (boolean useStream : new boolean[] { false, true }) {
            try (JsonParser p = useStream
                    ? f.createParser(ObjectReadContext.empty(), utf8Bytes(doc))
                            : f.createParser(ObjectReadContext.empty(), doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(NUM, p.getString());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    // and alternate take on for #157 (with negative num)
    @Test
    void longNumbers2() throws Exception
    {
        // test this with negative
        final String DOC = "-" + "1".repeat(2100);
        JsonFactory f = JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(10000).build())
                .build();
        for (boolean useStream : new boolean[] { false, true }) {
            try (JsonParser p = useStream
                    ? f.createParser(testObjectReadContext(), utf8Bytes(DOC))
                    : f.createParser(testObjectReadContext(), DOC)) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                BigInteger v = p.getBigIntegerValue();
                assertNull(p.nextToken());
                assertEquals(DOC, v.toString());
            }
        }
    }

    // for [jackson-core#181]
    /**
     * Method that tries to test that number parsing works in cases where
     * input is split between buffer boundaries.
     */
    @Test
    void parsingOfLongerSequencesWithNonNumeric() throws Exception
    {
        for (JsonFactory baseF : FACTORIES) {
            JsonFactory f = baseF.rebuild()
                    .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
                    .build();
            for (int mode : new int[] { MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED,
                    MODE_READER, MODE_DATA_INPUT }) {
                _testParsingOfLongerSequencesWithNonNumeric(f, mode);
            }
        }
    }

    private void _testParsingOfLongerSequencesWithNonNumeric(JsonFactory f, int mode)
    {
        double[] values = new double[] {
                0.01, -10.5, 2.1e9, 4.0e-8,
                Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY
        };
        for (double exp : values) {
            // 10-Dec-2026, tatu: Reduced from 4096 for faster test runs
            final int COUNT = 1024;
            // Don't see the failure with a multiple of 1
            final int VCOUNT = 2 * COUNT;
            final String DOC = " ".repeat(COUNT) + toJsonArray(exp, VCOUNT);
            final boolean expNaN = Double.isNaN(exp) || Double.isInfinite(exp);
            try (JsonParser p = createParser(f, mode, DOC)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (int j = 0; j < VCOUNT; ++j) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    double act = p.getDoubleValue();
                    if (Double.compare(exp, act) != 0) {
                        fail("Expected at #"+j+" value "+exp+", instead got "+act);
                    }
                    assertEquals(expNaN, p.isNaN());
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    /*
    /**********************************************************
    /* Tests for invalid access
    /**********************************************************
     */

    @Test
    void invalidAccess() throws Exception {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[ \"abc\", false ]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                try {
                    p.getBooleanValue();
                    fail("Expected error trying to call getBooleanValue on non-boolean value");
                } catch (InputCoercionException e) {
                    verifyException(e, "not of boolean type");
                }
                try {
                    p.getIntValue();
                    fail("Expected error trying to call getIntValue on non-numeric value");
                } catch (InputCoercionException e) {
                    verifyException(e, "cannot use numeric value accessors");
                }
                assertToken(JsonToken.VALUE_FALSE, p.nextToken());
                try {
                    p.getLongValue();
                    fail("Expected error trying to call getLongValue on non-numeric value");
                } catch (InputCoercionException e) {
                    verifyException(e, "cannot use numeric value accessors");
                }
            }
        }
    }

    // [core#317]
    @Test
    void longerFloatingPoint() throws Exception
    {
        final String DOC = "1".repeat(200) + ".0";

        // test out with both Reader and ByteArrayInputStream
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), new StringReader(DOC))) {
            _testLongerFloat(p, DOC);
        }
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                new ByteArrayInputStream(utf8Bytes(DOC)))) {
            _testLongerFloat(p, DOC);
        }
    }

    private void _testLongerFloat(JsonParser p, String text)
    {
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals(text, p.getString());
        assertNull(p.nextToken());
    }

    @Test
    void invalidNumber() throws Exception {
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, " -foo ");
            try {
                p.nextToken();
                fail("Should not pass");
            } catch (StreamReadException e) {
                verifyException(e, "Unexpected character ('f'");
            }
            p.close();
        }
    }

    @Test
    void negativeMaxNumberLength() {
        try {
            StreamReadConstraints src = StreamReadConstraints.builder().maxNumberLength(-1).build();
            fail("expected IllegalArgumentException; instead built: "+src);
        } catch (IllegalArgumentException iae) {
            verifyException(iae, "Cannot set maxNumberLength to a negative value");
        }
    }

    // https://github.com/FasterXML/jackson-databind/issues/4694
    @Test
    void databind4694() throws Exception {
        final String DOC = " " + ISSUE_4694_VALUE + " ";
        final BigDecimal expected = new BigDecimal(ISSUE_4694_VALUE);
        final Double expectedD = Double.valueOf(ISSUE_4694_VALUE);
        final Float expectedF = Float.valueOf(ISSUE_4694_VALUE);
        for (JsonFactory f : FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, DOC)) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(expected, p.getDecimalValue());
                    assertFalse(p.isNaN());
                }
                try (JsonParser p = createParser(f, mode, DOC)) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(expectedD, p.getDoubleValue());
                    assertFalse(p.isNaN());
                }
                try (JsonParser p = createParser(f, mode, DOC)) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(expectedF, p.getFloatValue());
                    assertFalse(p.isNaN());
                }
            }
        }
    }

    // [jackson-core#1397]
    @Test
    void issue1397() throws Exception
    {
        final String radiusValue = "17976931348623157" + "0".repeat(292);
        final String DOC = """
            { "results": [ { "radius": %s, "type": "center",
              "center": { "x": -11.0, "y": -2.0 } } ] }""".formatted(radiusValue);
        for (int mode : ALL_MODES) {
            // checkFirstNumValues=false reproduces the issue
            for (boolean checkFirstNumValues : new boolean[] { true, false }) {
                try (JsonParser p = createParser(mode, DOC)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("results", p.currentName());
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("radius", p.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
                    assertEquals(radiusValue, p.getNumberValueDeferred());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("type", p.currentName());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals("center", p.getString());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("center", p.currentName());
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("x", p.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    if (checkFirstNumValues) {
                        assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
                        assertEquals(Double.valueOf(-11.0d), p.getNumberValueDeferred());
                    }
                    assertEquals(Double.valueOf(-11.0d), p.getDoubleValue());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("y", p.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
                    assertEquals(Double.valueOf(-2.0d), p.getNumberValueDeferred());
                    assertEquals(Double.valueOf(-2.0d), p.getDoubleValue());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                }
            }
        }
    }

    // [jackson-core#1433]: `getNumberType()` returns `null` for non-numbers
    @Test
    void getNumberTypeForNonNumbers() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p = createParser(mode, " 123 ");
            assertNull(p.getNumberType());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertNull(p.nextToken());
            assertNull(p.getNumberType());
            p.close();
            assertNull(p.getNumberType());

            p = createParser(mode, " -9 false ");
            assertNull(p.getNumberType());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertToken(JsonToken.VALUE_FALSE, p.nextToken());
            assertNull(p.getNumberType());
            assertNull(p.nextToken());
            assertNull(p.getNumberType());
            p.close();
            assertNull(p.getNumberType());

            p = createParser(mode, "[123, true]");
            assertNull(p.getNumberType());
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertNull(p.getNumberType());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertNull(p.getNumberType());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            assertNull(p.getNumberType());
            assertNull(p.nextToken());
            assertNull(p.getNumberType());
            p.close();
            assertNull(p.getNumberType());
        }
    }

    // [jackson-databind#4917]
    @Test
    void bigDecimal4917() throws Exception
    {
        final String DOC = """
                {"decimalHolder":100.00,"number":50}""";
        for (int mode : ALL_MODES) {
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.BIG_INTEGER);
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.INT);
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.LONG);
            _testBigDecimal4917(mode, DOC, false, JsonParser.NumberType.DOUBLE);
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.DOUBLE);
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.FLOAT);
            _testBigDecimal4917(mode, DOC, true, JsonParser.NumberType.BIG_DECIMAL);
        }
    }

    private void _testBigDecimal4917(int mode, String json,
            boolean checkFirstNumValues, JsonParser.NumberType secondNumTypeCheck)
    {
        // checkFirstNumValues=false reproduces the issue in https://github.com/FasterXML/jackson-databind/issues/4917
        // it is useful to check the second number value while requesting different number types
        // but the call adjusts state of the parser, so it is better to redo the test and then test w
        try (JsonParser p = createParser(mode, json)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("decimalHolder", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
            if (checkFirstNumValues) {
                assertEquals(Double.valueOf(100.0), p.getNumberValueDeferred());
                assertEquals(new BigDecimal("100.00"), p.getDecimalValue());
            }
            assertEquals("100.00", p.getString());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("number", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(JsonParser.NumberType.INT, p.getNumberType());
            assertEquals(Integer.valueOf(50), p.getNumberValueDeferred());
            switch (secondNumTypeCheck) {
            case BIG_DECIMAL:
                assertEquals(new BigDecimal("50"), p.getDecimalValue());
                break;
            case BIG_INTEGER:
                assertEquals(new BigInteger("50"), p.getBigIntegerValue());
                break;
            case FLOAT:
                assertEquals(50.0f, p.getFloatValue());
                break;
            case LONG:
                assertEquals(50L, p.getLongValue());
                break;
            case INT:
                assertEquals(50, p.getIntValue());
                break;
            default:
                assertEquals(50.0d, p.getDoubleValue());
            }
            assertEquals(50, p.getIntValue());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private String toJsonArray(double v, int n) {
        StringBuilder sb = new StringBuilder().append('[').append(v);
        for (int i = 1; i < n; ++i) {
            sb.append(',').append(v);
        }
        return sb.append(']').toString();
    }
}

package tools.jackson.core.unittest.base;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.JsonParser.NumberType;
import tools.jackson.core.base.ParserBase;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link tools.jackson.core.base.ParserBase} number conversion methods,
 * particularly testing the internal number representation conversion logic:
 * each value is first accessed as its "natural" type, then converted.
 */
class ParserBaseNumberConversionTest extends JacksonCoreTestBase
{
    /**
     * Minimal parser that exposes a single {@link BigDecimal} or {@code double} value,
     * without providing its text via {@code _floatNumberText()} (as non-JSON backends do).
     */
    static class FPValueParser extends ParserBase
    {
        private final BigDecimal _decimal;
        private final double _double;
        private final String _text;

        FPValueParser(BigDecimal value) {
            this(value, 0.0, value.toString());
        }

        FPValueParser(double value, String text) {
            this(null, value, text);
        }

        private FPValueParser(BigDecimal decimal, double d, String text) {
            super(ObjectReadContext.empty(), testIOContext(), 0);
            _decimal = decimal;
            _double = d;
            _text = text;
        }

        @Override
        public JsonToken nextToken() {
            return _updateToken(JsonToken.VALUE_NUMBER_FLOAT);
        }

        @Override
        protected void _parseNumericValue(int expType) {
            if (_decimal == null) {
                _numberDouble = _double;
                _numTypesValid = NR_DOUBLE;
            } else {
                _numberBigDecimal = _decimal;
                _numTypesValid = NR_BIGDECIMAL;
            }
        }

        @Override
        protected int _parseIntValue() {
            _parseNumericValue(NR_INT);
            convertNumberToInt();
            return _numberInt;
        }

        @Override protected void _closeInput() { }

        @Override public Version version() { return Version.unknownVersion(); }
        @Override public TokenStreamContext streamReadContext() { return null; }
        @Override public Object streamReadInputSource() { return null; }
        @Override public String currentName() { return null; }
        @Override public TokenStreamLocation currentLocation() { return TokenStreamLocation.NA; }
        @Override public TokenStreamLocation currentTokenLocation() { return TokenStreamLocation.NA; }
        @Override public Object currentValue() { return null; }
        @Override public void assignCurrentValue(Object v) { }

        @Override public String getString() { return _text; }
        @Override public char[] getStringCharacters() { return getString().toCharArray(); }
        @Override public int getStringLength() { return getString().length(); }
        @Override public int getStringOffset() { return 0; }
    }

    private final static String BIG_INT = "12345678901234567890123456789";

    // [core#1925]: exact `BigDecimal` to be used over (rounded) `double`
    @Test
    void longFromBigDecimalAfterDouble() throws Exception
    {
        for (boolean doubleFirst : new boolean[] { false, true }) {
            try (JsonParser p = new FPValueParser(new BigDecimal("9223372036854775807.0"))) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                if (doubleFirst) {
                    assertEquals(0x1p63, p.getDoubleValue());
                }
                assertEquals(Long.MAX_VALUE, p.getLongValue());
            }
            try (JsonParser p = new FPValueParser(new BigDecimal("9223372036854775808.0"))) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                if (doubleFirst) {
                    assertEquals(0x1p63, p.getDoubleValue());
                }
                assertThrows(InputCoercionException.class, p::getLongValue);
            }
        }
    }

    @Test
    void numberConversions() throws Exception
    {
        _testNumberConversions(MODE_READER);
        _testNumberConversions(MODE_INPUT_STREAM);
    }

    // Root-level values, to check type detection before any access
    @Test
    void numberTypeDetection() throws Exception
    {
        for (int mode : new int[] { MODE_READER, MODE_INPUT_STREAM }) {
            _verifyRootNumberType(mode, "42", NumberType.INT);
            _verifyRootNumberType(mode, "9876543210", NumberType.LONG);
            _verifyRootNumberType(mode, BIG_INT, NumberType.BIG_INTEGER);
            try (JsonParser p = createParser(mode, "123.456")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                NumberType nt = p.getNumberType();
                assertTrue(nt == NumberType.DOUBLE || nt == NumberType.BIG_DECIMAL);
            }
        }
    }

    // [core#1925]: `double` decoded from text, and text only available via `getString()`
    @Test
    void longFromDoubleWithText() throws Exception
    {
        for (boolean decimalFirst : new boolean[] { false, true }) {
            _verifyLongFromDouble(0x1p63, "9223372036854775807.0", decimalFirst, Long.MAX_VALUE);
            _verifyLongFromDouble(0x1p63, "9223372036854775808.0", decimalFirst, null);
        }
        // Not valid as `BigDecimal`
        _verifyLongFromDouble(0x1p63, "0x1p63", false, null);
    }

    // [core#1925]: native `double` is exact, `BigDecimal` constructed from it may not be
    @Test
    void longFromNativeDouble() throws Exception
    {
        for (boolean decimalFirst : new boolean[] { false, true }) {
            for (double d : new double[] { -0x1p63, 0x1p62, 0x1.fffffffffffffp62 }) {
                _verifyLongFromDouble(d, Double.toString(d), decimalFirst, (long) d);
            }
            _verifyLongFromDouble(0x1p63, Double.toString(0x1p63), decimalFirst, null);
        }
    }

    // [core#1925]: exact check must not change type exposed
    @Test
    void numberTypeAfterLong() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "9223372036854775807.0 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(Long.MAX_VALUE, p.getLongValue());
                assertEquals(NumberType.DOUBLE, p.getNumberType());
                assertEquals(0x1p63, p.getNumberValue());
            }
            try (JsonParser p = createParser(mode, "9223372036854775808.0 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertThrows(InputCoercionException.class, p::getLongValue);
                assertEquals(NumberType.DOUBLE, p.getNumberType());
                assertEquals(0x1p63, p.getNumberValue());
            }
        }
    }

    // @param exp Expected value; {@code null} if overflow expected
    private void _verifyLongFromDouble(double value, String text, boolean decimalFirst, Long exp)
    {
        try (JsonParser p = new FPValueParser(value, text)) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            if (decimalFirst) {
                assertEquals(new BigDecimal(text), p.getDecimalValue());
            }
            if (exp == null) {
                assertThrows(InputCoercionException.class, p::getLongValue);
            } else {
                assertEquals(exp.longValue(), p.getLongValue());
            }
        }
    }

    private void _testNumberConversions(int mode) throws Exception
    {
        final String json = "{\"int\": 42, \"long\": 9876543210, \"bigInt\": "+BIG_INT
                +", \"double\": 123.456, \"bigDec\": 123.456789012345"
                +", \"zero\": 0, \"negZero\": -0, \"one\": 1, \"negOne\": -1"
                +", \"neg\": [-42, -123.456, -9876543210]}";
        try (JsonParser p = createParser(mode, json)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());

            // int to other types
            _nextValue(p, "int", JsonToken.VALUE_NUMBER_INT);
            assertEquals(42, p.getIntValue());
            assertEquals(42L, p.getLongValue());
            assertEquals(BigInteger.valueOf(42), p.getBigIntegerValue());
            assertEquals(42.0f, p.getFloatValue());
            assertEquals(42.0, p.getDoubleValue());
            assertEquals(new BigDecimal("42"), p.getDecimalValue());

            // long (larger than int max) to other types
            _nextValue(p, "long", JsonToken.VALUE_NUMBER_INT);
            assertEquals(9876543210L, p.getLongValue());
            assertEquals(BigInteger.valueOf(9876543210L), p.getBigIntegerValue());
            assertEquals(9876543210.0, p.getDoubleValue());
            assertEquals(new BigDecimal("9876543210"), p.getDecimalValue());

            // BigInteger (exceeds long) to other types
            _nextValue(p, "bigInt", JsonToken.VALUE_NUMBER_INT);
            assertEquals(new BigInteger(BIG_INT), p.getBigIntegerValue());
            assertEquals(new BigDecimal(BIG_INT), p.getDecimalValue());
            assertTrue(p.getDoubleValue() > 1.0e28);

            // double to other types
            _nextValue(p, "double", JsonToken.VALUE_NUMBER_FLOAT);
            assertEquals(123.456, p.getDoubleValue(), 0.001);
            assertEquals(123.456f, p.getFloatValue(), 0.001);
            BigDecimal bd = p.getDecimalValue();
            assertTrue(bd.doubleValue() > 123.4 && bd.doubleValue() < 123.5);

            // BigDecimal to other types
            _nextValue(p, "bigDec", JsonToken.VALUE_NUMBER_FLOAT);
            assertTrue(p.getDecimalValue().toString().startsWith("123.456789"));
            assertEquals(123.456789012345, p.getDoubleValue(), 0.000001);
            assertEquals(123.456789f, p.getFloatValue(), 0.01f);

            // edge cases
            _nextValue(p, "zero", JsonToken.VALUE_NUMBER_INT);
            assertEquals(0, p.getIntValue());
            assertEquals(0L, p.getLongValue());
            assertEquals(0.0, p.getDoubleValue());
            assertEquals(BigInteger.ZERO, p.getBigIntegerValue());
            _nextValue(p, "negZero", JsonToken.VALUE_NUMBER_INT);
            assertEquals(0, p.getIntValue());
            _nextValue(p, "one", JsonToken.VALUE_NUMBER_INT);
            assertEquals(1, p.getIntValue());
            _nextValue(p, "negOne", JsonToken.VALUE_NUMBER_INT);
            assertEquals(-1, p.getIntValue());

            // negative numbers
            _nextValue(p, "neg", JsonToken.START_ARRAY);
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(-42, p.getIntValue());
            assertEquals(-42L, p.getLongValue());
            assertEquals(-42.0, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(-123.456, p.getDoubleValue(), 0.001);
            assertEquals(-123.456f, p.getFloatValue(), 0.001);
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(-9876543210L, p.getLongValue());
            assertEquals(-9876543210.0, p.getDoubleValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());

            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    private void _nextValue(JsonParser p, String expName, JsonToken expToken)
    {
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(expName, p.currentName());
        assertToken(expToken, p.nextToken());
    }

    private void _verifyRootNumberType(int mode, String doc, NumberType expType)
    {
        try (JsonParser p = createParser(mode, doc)) {
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(expType, p.getNumberType());
        }
    }
}

package tools.jackson.core.unittest.json.async;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.JsonParser.NumberType;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncScalarArrayTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    // {padding, bytesPerRead}
    private final static int[][] READ_MODES = {
            { 0, 100 }, { 0, 3 }, { 0, 1 }, { 1, 100 }, { 1, 3 }, { 1, 1 }
    };

    /*
    /**********************************************************************
    /* Simple token (true, false, null) tests
    /**********************************************************************
     */

    @Test
    void tokens() throws IOException
    {
        byte[] data = _jsonDoc("  [ true, false  ,true   , null,false , null]");
        _forReadModes(data, new int[][] { { 0, 5 }, { 0, 2 } }, r -> {
            assertToken(JsonToken.VALUE_TRUE, r.nextToken());
            assertToken(JsonToken.VALUE_FALSE, r.nextToken());
            assertEquals("false", r.currentText());
            assertEquals("false", r.currentTextViaCharacters());
            assertToken(JsonToken.VALUE_TRUE, r.nextToken());
            assertToken(JsonToken.VALUE_NULL, r.nextToken());
            assertEquals("null", r.currentText());
            assertEquals("null", r.currentTextViaCharacters());
            assertToken(JsonToken.VALUE_FALSE, r.nextToken());
            assertToken(JsonToken.VALUE_NULL, r.nextToken());
        });
    }

    /*
    /**********************************************************************
    /* Int / long tests
    /**********************************************************************
     */

    @Test
    void ints() throws IOException
    {
        final int[] input = new int[] { 1, -1, 16, -17, 0, 131, -0, -155, 1000, -3000, 0xFFFF, -99999,
                Integer.MAX_VALUE, 0, Integer.MIN_VALUE };
        byte[] data = _arrayDoc(g -> {
            for (int value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[0][], r -> {
            for (int value : input) {
                assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
                assertEquals(value, r.getIntValue());
                assertEquals(NumberType.INT, r.getNumberType());

                // and then couple of special modes, just to get better test coverage
                String asStr = String.valueOf(value);
                assertEquals(asStr, r.currentText());
                StringWriter sw = new StringWriter();
                assertEquals(asStr.length(), r.parser().getString(sw));
                assertEquals(asStr, sw.toString());
            }
        });
    }

    @Test
    void testLong() throws IOException
    {
        // JsonParser will determine minimum size needed, so can't use int-range values
        final long[] input = new long[] {
                -1L + Integer.MIN_VALUE, 1L + Integer.MAX_VALUE,
                19L * Integer.MIN_VALUE, 27L * Integer.MAX_VALUE,
                Long.MIN_VALUE, Long.MAX_VALUE };
        byte[] data = _arrayDoc(g -> {
            for (long value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[0][], r -> {
            for (long value : input) {
                assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
                assertEquals(value, r.getLongValue());
                assertEquals(NumberType.LONG, r.getNumberType());
            }
        });
    }

    /*
    /**********************************************************************
    /* Floating point
    /**********************************************************************
     */

    @Test
    void floats() throws IOException
    {
        final float[] input = new float[] { 0.0f, 0.25f, -0.5f, 10000.125f, - 99999.075f };
        byte[] data = _arrayDoc(g -> {
            for (float value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[0][], r -> {
            for (float value : input) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, r.nextToken());
                assertEquals(value, r.getFloatValue());
                // json can't distinguish floats from doubles so
                assertEquals(NumberType.FLOAT, r.getNumberType());
            }
        });
    }

    @Test
    void doubles() throws IOException
    {
        final double[] input = new double[] { 0.0, 0.25, -0.5, 10000.125, -99999.075 };
        byte[] data = _arrayDoc(g -> {
            for (double value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[0][], r -> {
            for (int i = 0; i < input.length; ++i) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, r.nextToken());
                assertEquals(input[i], r.getDoubleValue(), String.format("Entry #%d: %s (textual '%s')",
                        i, input[i], r.currentText()));
                assertEquals(NumberType.DOUBLE, r.getNumberType());
            }
        });
    }

    /*
    /**********************************************************************
    /* BigInteger, BigDecimal
    /**********************************************************************
     */

    // Since JSON doesn't denote "real" type, just deduces from magnitude,
    // let's not test any values within int/long range (or integral BigDecimals)

    @Test
    void bigIntegers() throws IOException
    {
        BigInteger bigBase = BigInteger.valueOf(Long.MAX_VALUE);
        final BigInteger[] input = new BigInteger[] {
                bigBase.shiftLeft(100).add(BigInteger.valueOf(123456789L)),
                bigBase.add(bigBase),
                bigBase.multiply(BigInteger.valueOf(17)),
                bigBase.negate().subtract(BigInteger.TEN)
        };
        byte[] data = _arrayDoc(g -> {
            for (BigInteger value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[][] { { 2, 3 }, { 3, 1 } }, r -> {
            for (BigInteger value : input) {
                assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
                assertEquals(value, r.getBigIntegerValue());
                assertEquals(NumberType.BIG_INTEGER, r.getNumberType());
            }
        });
    }

    @Test
    void bigDecimals() throws IOException
    {
        BigDecimal bigBase = new BigDecimal("1234567890344656736.125");
        final BigDecimal[] input = new BigDecimal[] {
                BigDecimal.valueOf(-999.25),
                bigBase,
                bigBase.divide(new BigDecimal("5")),
                bigBase.add(bigBase),
                bigBase.multiply(new BigDecimal("1.23")),
                bigBase.negate()
        };
        byte[] data = _arrayDoc(g -> {
            for (BigDecimal value : input) {
                g.writeNumber(value);
            }
        });
        _forReadModes(data, new int[][] { { 2, 3 }, { 3, 1 } }, r -> {
            for (BigDecimal value : input) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, r.nextToken());
                assertEquals(value, r.getDecimalValue());
                assertEquals(NumberType.BIG_DECIMAL, r.getNumberType());
            }
        });
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private static byte[] _arrayDoc(Consumer<JsonGenerator> elems)
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(100);
        try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), bytes)) {
            g.writeStartArray();
            elems.accept(g);
            g.writeEndArray();
        }
        return bytes.toByteArray();
    }

    // Reads Array with all default read modes plus given extra ones,
    // verifying contents with given checker
    private void _forReadModes(byte[] data, int[][] extraModes, Consumer<AsyncReaderWrapper> contents)
    {
        for (int[][] modes : new int[][][] { READ_MODES, extraModes }) {
            for (int[] mode : modes) {
                AsyncReaderWrapper r = asyncForBytes(JSON_F, mode[1], data, mode[0]);
                // start with "no token"
                assertNull(r.currentToken());
                assertToken(JsonToken.START_ARRAY, r.nextToken());
                contents.accept(r);
                assertToken(JsonToken.END_ARRAY, r.nextToken());
                // and end up with "no token" as well
                assertNull(r.nextToken());
                assertTrue(r.isClosed());
            }
        }
    }
}

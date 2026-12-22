package tools.jackson.core.unittest.read;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonParser.NumberType;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

// [core#1814]: number accessor results must not depend on order of access
class NumberDeferredAccess1814Test extends JacksonCoreTestBase
{
    private final static String BIG_INT_STR = "123456789012345678901234567890";
    private final static BigInteger BIG_INT = new BigInteger(BIG_INT_STR);

    private final static String[] VALUES = {
            "1.5", "-2.5e2", "0.25", "7", "-3000000000", BIG_INT_STR,
            // values not exactly representable as float and/or double
            "0.1", "-0.0", "123456789.0", "2147483647.0", "2147483647.5",
            "1.00000017881393432617187499", "12345678901234567.25",
            "1e20", "3.4e39", "2.5e-50", "1e400"
    };

    private final static String[] OPS = {
            "type", "int", "long", "bigInteger", "float", "double", "bigDecimal"
    };

    private final static JsonFactory F = JSON_FACTORY;

    @FunctionalInterface
    interface NumberSource {
        // Parser positioned at the number token
        JsonParser open();
    }

    @Test
    void bigIntegerAfterDouble() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(F, mode, BIG_INT_STR+" ")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(NumberType.BIG_INTEGER, p.getNumberType());
                assertEquals(BIG_INT.doubleValue(), p.getDoubleValue());
                assertEquals(BIG_INT, p.getBigIntegerValue());
            }
            try (JsonParser p = createParser(F, mode, BIG_INT_STR+" ")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(NumberType.BIG_INTEGER, p.getNumberType());
                assertEquals(BIG_INT.floatValue(), p.getFloatValue());
                assertEquals(BIG_INT, p.getBigIntegerValue());
            }
        }
    }

    @Test
    void doubleAfterBigInteger() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(F, mode, "1.5 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(NumberType.DOUBLE, p.getNumberType());
                assertEquals(BigInteger.ONE, p.getBigIntegerValue());
                assertEquals(1.5, p.getDoubleValue());
            }
        }
    }

    @Test
    void floatAfterIntConversion() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(F, mode, "1.5 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(1.5, p.getDoubleValue());
                assertEquals(1, p.getIntValue());
                assertEquals(1.5f, p.getFloatValue());
            }
            // conversions from (non-deferred) float
            try (JsonParser p = createParser(F, mode, "1.5 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(1.5f, p.getFloatValue());
                assertEquals(1, p.getIntValue());
                assertEquals(1L, p.getLongValue());
                assertEquals(BigInteger.ONE, p.getBigIntegerValue());
                assertEquals(new BigDecimal("1.5"), p.getDecimalValue());
                assertEquals(1.5, p.getDoubleValue());
            }
            // conversions from cached float must not lose precision
            try (JsonParser p = createParser(F, mode, "123456789.0 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(123456789.0f, p.getFloatValue());
                assertEquals(123456789L, p.getLongValue());
                assertEquals(123456789, p.getIntValue());
                assertEquals(BigInteger.valueOf(123456789L), p.getBigIntegerValue());
            }
            try (JsonParser p = createParser(F, mode, "0.1 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(0.1f, p.getFloatValue());
                assertEquals(0.1, p.getDoubleValue());
            }
            // and from cached double (no double rounding)
            try (JsonParser p = createParser(F, mode, "1.00000017881393432617187499 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(1.0000001788139343, p.getDoubleValue());
                assertEquals(1.0000001f, p.getFloatValue());
            }
        }
    }

    // Every accessor sequence of length 3 must give same results as a fresh parser
    // 10-Dec-2026, tatu: Full sequences only verified for non-throttled modes (one per
    //   parser implementation) for faster test runs; throttled modes only verify that
    //   results from fresh parsers are same as with other modes
    @Test
    void accessOrderIndependence() throws Exception
    {
        for (String value : VALUES) {
            Map<String, Object> firstExpected = null;
            for (int mode : ALL_MODES) {
                NumberSource src = () -> {
                    JsonParser p = createParser(F, mode, value+" ");
                    p.nextToken();
                    return p;
                };
                Map<String, Object> expected = _expectedResults(src);
                if (firstExpected == null) {
                    firstExpected = expected;
                } else {
                    assertEquals(firstExpected, expected, "Value '"+value+"', mode "+mode);
                }
                if ((mode != MODE_INPUT_STREAM_THROTTLED) && (mode != MODE_READER_THROTTLED)) {
                    _verifyAccessOrder(value, src, expected);
                }
            }
        }
    }

    @Test
    void accessOrderIndependenceAsync() throws Exception
    {
        for (String value : VALUES) {
            final byte[] doc = utf8Bytes("["+value+"]");
            NumberSource src = () -> {
                AsyncReaderWrapper w = AsyncTestBase.asyncForBytes(F, 1, doc, 0);
                w.nextToken();
                w.nextToken();
                return w.parser();
            };
            _verifyAccessOrder(value, src, _expectedResults(src));
            src = () -> {
                AsyncReaderWrapper w = AsyncTestBase.asyncForByteBuffer(F, 1, doc, 0);
                w.nextToken();
                w.nextToken();
                return w.parser();
            };
            _verifyAccessOrder(value, src, _expectedResults(src));
        }
    }

    private Map<String, Object> _expectedResults(NumberSource src)
    {
        Map<String, Object> expected = new HashMap<>();
        for (String op : OPS) {
            try (JsonParser p = src.open()) {
                expected.put(op, _access(p, op));
            }
        }
        return expected;
    }

    private void _verifyAccessOrder(String value, NumberSource src, Map<String, Object> expected)
    {
        for (String op1 : OPS) {
            for (String op2 : OPS) {
                for (String op3 : OPS) {
                    final List<String> seq = Arrays.asList(op1, op2, op3);
                    try (JsonParser p = src.open()) {
                        for (String op : seq) {
                            // type may legitimately change (BigDecimal accessed)
                            if ("type".equals(op)) {
                                p.getNumberType();
                                continue;
                            }
                            assertEquals(expected.get(op), _access(p, op),
                                    () -> "Value '"+value+"', accessors "+seq+": wrong result for '"+op+"'");
                        }
                    }
                }
            }
        }
    }

    private Object _access(JsonParser p, String op) {
        try {
            switch (op) {
            case "type":
                return p.getNumberType();
            case "int":
                return p.getIntValue();
            case "long":
                return p.getLongValue();
            case "bigInteger":
                return p.getBigIntegerValue();
            case "float":
                return p.getFloatValue();
            case "double":
                return p.getDoubleValue();
            case "bigDecimal":
                return p.getDecimalValue();
            }
        } catch (Exception e) {
            return e.getClass();
        }
        throw new IllegalArgumentException(op);
    }
}

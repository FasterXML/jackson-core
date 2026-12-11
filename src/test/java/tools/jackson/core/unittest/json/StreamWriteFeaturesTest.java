package tools.jackson.core.unittest.json;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonGeneratorBase;
import tools.jackson.core.json.JsonWriteFeature;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the basic generator
 * functionality works as expected.
 */
class StreamWriteFeaturesTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    private final static boolean[] BOOLEANS = new boolean[] { false, true };

    @Test
    void configDefaults() throws IOException
    {
        JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new StringWriter());
        assertFalse(((JsonGeneratorBase) g).isEnabled(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS));
        assertFalse(g.isEnabled(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN));

        assertTrue(g.canOmitProperties());
        assertFalse(g.canWriteObjectId());
        assertFalse(g.canWriteTypeId());

        g.close();
    }

    // for [core#246]
    @Test
    void fieldNameQuoting() throws IOException
    {
        final String QUOTED = "{\"foo\":1}";
        final String UNQUOTED = "{foo:1}";
        final Consumer<JsonGenerator> writes = g -> {
            g.writeStartObject();
            g.writeName("foo");
            g.writeNumber(1);
            g.writeEndObject();
        };

        // by default, quoting should be enabled
        for (boolean useBytes : BOOLEANS) {
            assertEquals(QUOTED, _generate(JSON_FACTORY, useBytes, writes));
        }

        // Then with default and alternatively configured factory, enable/disable quoting
        JsonFactory f2 = JsonFactory.builder()
                .disable(JsonWriteFeature.QUOTE_PROPERTY_NAMES)
                .build();
        for (JsonFactory base : new JsonFactory[] { JSON_FACTORY, f2 }) {
            for (boolean useQuotes : BOOLEANS) {
                JsonFactory f = base.rebuild()
                        .configure(JsonWriteFeature.QUOTE_PROPERTY_NAMES, useQuotes)
                        .build();
                for (boolean useBytes : BOOLEANS) {
                    assertEquals(useQuotes ? QUOTED : UNQUOTED, _generate(f, useBytes, writes));
                }
            }
        }
    }

    @Test
    void nonNumericQuoting() throws IOException
    {
        final Consumer<JsonGenerator> writes = g -> {
            g.writeStartObject();
            g.writeName("double");
            g.writeNumber(Double.NaN);
            g.writeName("float");
            g.writeNumber(Float.NaN);
            g.writeName("inf");
            g.writeNumber(Double.POSITIVE_INFINITY);
            g.writeName("negInf");
            g.writeNumber(Double.NEGATIVE_INFINITY);
            g.writeEndObject();
            g.writeStartObject();
            g.writeName("float");
            g.writeNumber(Float.NaN);
            g.writeEndObject();
        };
        for (boolean fastWriter : BOOLEANS) {
            JsonFactory f = JsonFactory.builder()
                    .configure(StreamWriteFeature.USE_FAST_DOUBLE_WRITER, fastWriter)
                    .build();
            // by default, quoting should be enabled
            assertTrue(f.isEnabled(JsonWriteFeature.WRITE_NAN_AS_STRINGS));
            for (boolean useBytes : BOOLEANS) {
                assertEquals("{\"double\":\"NaN\",\"float\":\"NaN\",\"inf\":\"Infinity\",\"negInf\":\"-Infinity\"}"
                        +" {\"float\":\"NaN\"}",
                        _generate(f, useBytes, writes));
            }
            // can disable it
            f = f.rebuild().disable(JsonWriteFeature.WRITE_NAN_AS_STRINGS)
                    .build();
            for (boolean useBytes : BOOLEANS) {
                assertEquals("{\"double\":NaN,\"float\":NaN,\"inf\":Infinity,\"negInf\":-Infinity}"
                        +" {\"float\":NaN}",
                        _generate(f, useBytes, writes));
            }
        }
    }

    /**
     * Testing for [JACKSON-176], ability to force serializing numbers
     * as JSON Strings.
     */
    @Test
    void numbersAsJSONStrings() throws IOException
    {
        // but if overridden, quotes as Strings
        final JsonFactory f = JSON_FACTORY.rebuild()
                .configure(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS, true)
                .build();
        final Consumer<JsonGenerator> writes = g -> {
            g.writeStartArray();
            g.writeNumber(1);
            g.writeNumber(2L);
            g.writeNumber((short) 3);
            g.writeNumber(1.25);
            g.writeNumber(2.25f);
            g.writeNumber(BigInteger.valueOf(3001));
            g.writeNumber(BigDecimal.valueOf(0.5));
            g.writeNumber("-1");
            g.writeNumber(new char[]{'1', '2', '.', '3', '-'}, 0, 4);
            g.writeNumber((String) null);
            g.writeNumber((BigDecimal) null);
            g.writeNumber((BigInteger) null);
            g.writeEndArray();
        };
        for (boolean useBytes : BOOLEANS) {
            // by default should output numbers as-is:
            assertEquals("[1,2,3,1.25,2.25,3001,0.5,-1,12.3,null,null,null]",
                    _generate(JSON_FACTORY, useBytes, writes));
            assertEquals("[\"1\",\"2\",\"3\",\"1.25\",\"2.25\",\"3001\",\"0.5\",\"-1\",\"12.3\",null,null,null]",
                    _generate(f, useBytes, writes));
        }
    }

    @Test
    void bigDecimalAsPlain() throws IOException
    {
        final BigDecimal ENG = new BigDecimal("1E+2");
        final Consumer<JsonGenerator> writes = g -> g.writeNumber(ENG);
        final JsonFactory plainF = JSON_FACTORY.rebuild()
                .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
                .build();
        final JsonFactory plainStringF = plainF.rebuild()
                .enable(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS)
                .build();

        for (boolean useBytes : BOOLEANS) {
            assertEquals("1E+2", _generate(JSON_FACTORY, useBytes, writes));
            assertEquals("100", _generate(plainF, useBytes, writes));
            assertEquals(q("100"), _generate(plainStringF, useBytes, writes));
        }
    }

    // [core#315]
    @Test
    void tooBigBigDecimal() throws Exception
    {
        // 24-Aug-2016, tatu: Initial check limits scale to [-9999,+9999]
        BigDecimal BIG = new BigDecimal("1E+9999");
        BigDecimal TOO_BIG = new BigDecimal("1E+10000");
        BigDecimal SMALL = new BigDecimal("1E-9999");
        BigDecimal TOO_SMALL = new BigDecimal("1E-10000");

        for (boolean asString : BOOLEANS) {
            JsonFactory f = JsonFactory.builder()
                    .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
                    .configure(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS, asString)
                    .build();
            for (boolean useBytes : BOOLEANS) {
                // first, ok cases:
                _generate(f, useBytes, g -> {
                    g.writeStartArray();
                    g.writeNumber(BIG);
                    g.writeNumber(SMALL);
                    g.writeEndArray();
                });

                // then invalid
                for (BigDecimal input : new BigDecimal[] { TOO_BIG, TOO_SMALL }) {
                    try {
                        _generate(f, useBytes, g -> g.writeNumber(input));
                        fail("Should not have written without exception: "+input);
                    } catch (StreamWriteException e) {
                        verifyException(e, "Attempt to write plain `java.math.BigDecimal`");
                        verifyException(e, "illegal scale");
                    }
                }
            }
        }
    }

    // [core#717]: configurable hex digits; upper-case is the default
    @Test
    void hexCase() throws Exception
    {
        for (boolean upperCase : BOOLEANS) {
            JsonFactory f = JsonFactory.builder()
                    .configure(JsonWriteFeature.WRITE_HEX_UPPER_CASE, upperCase)
                    .build();
            for (boolean useBytes : BOOLEANS) {
                assertEquals(upperCase ? q("\\u001B") : q("\\u001b"),
                        _generate(f, useBytes, g -> g.writeString("\u001b")));
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private String _generate(JsonFactory f, boolean useBytes, Consumer<JsonGenerator> writes)
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = useBytes
                ? f.createGenerator(ObjectWriteContext.empty(), bytes)
                : f.createGenerator(ObjectWriteContext.empty(), sw)) {
            writes.accept(g);
        }
        return useBytes ? utf8String(bytes) : sw.toString();
    }
}

package tools.jackson.core.unittest.write;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the Object write methods
 * of {@link JsonGenerator} work as expected.
 */
class ObjectWriteTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory FAST_DOUBLE_F = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .build();

    @Test
    void testEmptyObjectWrite()
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);

        TokenStreamContext ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inRoot());
        assertFalse(ctxt.inArray());
        assertFalse(ctxt.inObject());
        assertEquals(0, ctxt.getEntryCount());
        assertEquals(0, ctxt.getCurrentIndex());

        gen.writeStartObject();

        ctxt = gen.streamWriteContext();
        assertFalse(ctxt.inRoot());
        assertFalse(ctxt.inArray());
        assertTrue(ctxt.inObject());
        assertEquals(0, ctxt.getEntryCount());
        assertEquals(0, ctxt.getCurrentIndex());

        gen.writeEndObject();

        ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inRoot());
        assertFalse(ctxt.inArray());
        assertFalse(ctxt.inObject());
        assertEquals(1, ctxt.getEntryCount());
        // Index won't yet move
        assertEquals(0, ctxt.getCurrentIndex());

        gen.close();

        String docStr = sw.toString();
        JsonParser p = createParserUsingReader(JSON_FACTORY, docStr);
        assertEquals(JsonToken.START_OBJECT, p.nextToken());
        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(null, p.nextToken());
        p.close();
    }

    @Test
    void testInvalidObjectWrite()
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        gen.writeStartObject();
        // Mismatch:
        try {
            gen.writeEndArray();
            fail("Expected an exception for mismatched array/object write");
        } catch (StreamWriteException e) {
            verifyException(e, "Current context not Array");
        }
        gen.close();
    }

    @Test
    void testSimpleObjectWrite()
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        gen.writeStartObject();
        gen.writeName("first");
        gen.writeNumber(-901);
        gen.writeName("sec");
        gen.writeBoolean(false);
        gen.writeName("3rd!"); // JSON field names are just strings, not ids with restrictions
        gen.writeString("yee-haw");
        gen.writeEndObject();
        gen.close();
        String docStr = sw.toString();
        JsonParser p = createParserUsingReader(JSON_FACTORY, docStr);
        assertEquals(JsonToken.START_OBJECT, p.nextToken());
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("first", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(-901, p.getIntValue());
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("sec", p.getString());
        assertEquals(JsonToken.VALUE_FALSE, p.nextToken());
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("3rd!", p.getString());
        assertEquals(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("yee-haw", p.getString());
        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(null, p.nextToken());
        p.close();
    }

    // Both with default and fast double writer
    @Test
    void testConvenienceMethods()
    {
        _testConvenienceMethods(JSON_FACTORY);
        _testConvenienceMethods(FAST_DOUBLE_F);
    }

    private void _testConvenienceMethods(JsonFactory f)
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = f.createGenerator(ObjectWriteContext.empty(), sw);
        gen.writeStartObject();

        final String TEXT = "\"some\nString!\"";

        gen.writeNullProperty("null");
        gen.writeBooleanProperty("bt", true);
        gen.writeBooleanProperty("bf", false);
        gen.writeNumberProperty("short", (short) -12345);
        gen.writeNumberProperty("int", Integer.MIN_VALUE + 1707);
        gen.writeNumberProperty("long", Integer.MIN_VALUE - 1707L);
        gen.writeNumberProperty("big", BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.valueOf(1707)));
        gen.writeNumberProperty("float", 17.07F);
        gen.writeNumberProperty("double", 17.07);
        gen.writeNumberProperty("dec", new BigDecimal("0.1"));

        gen.writeObjectPropertyStart("ob");
        gen.writeStringProperty("str", TEXT);
        gen.writeEndObject();

        gen.writeArrayPropertyStart("arr");
        gen.writeEndArray();

        gen.writeEndObject();
        gen.close();

        String docStr = sw.toString();
        JsonParser p = createParserUsingReader(JSON_FACTORY, docStr);
        assertEquals(JsonToken.START_OBJECT, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("null", p.getString());
        assertEquals(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("bt", p.getString());
        assertEquals(JsonToken.VALUE_TRUE, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("bf", p.getString());
        assertEquals(JsonToken.VALUE_FALSE, p.nextToken());

        //Short parsed as int
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("short", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonParser.NumberType.INT, p.getNumberType());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("int", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonParser.NumberType.INT, p.getNumberType());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("long", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonParser.NumberType.LONG, p.getNumberType());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("big", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());

        //All floating point types parsed as double
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("float", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
        assertEquals("17.07", p.getString());

        //All floating point types parsed as double
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("double", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());
        assertEquals("17.07", p.getString());

        //All floating point types parsed as double
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("dec", p.getString());
        assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals(JsonParser.NumberType.DOUBLE, p.getNumberType());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("ob", p.getString());
        assertEquals(JsonToken.START_OBJECT, p.nextToken());
        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());

        assertEquals("str", p.getString());
        assertEquals(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(TEXT, getAndVerifyText(p));
        assertEquals(JsonToken.END_OBJECT, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("arr", p.getString());
        assertEquals(JsonToken.START_ARRAY, p.nextToken());
        assertEquals(JsonToken.END_ARRAY, p.nextToken());

        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(null, p.nextToken());
        p.close();
    }

    @Test
    void testConvenienceMethodsWithNulls()
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        gen.writeStartObject();

        gen.writeStringProperty("str", null);
        gen.writeNumberProperty("big", (BigInteger) null);
        gen.writeNumberProperty("dec", (BigDecimal) null);
        gen.writePOJOProperty("obj", null);
        gen.writeBinaryProperty("bin", new byte[] { 1, 2 });

        gen.writeEndObject();
        gen.close();

        String docStr = sw.toString();
        JsonParser p = createParserUsingReader(JSON_FACTORY, docStr);
        assertEquals(JsonToken.START_OBJECT, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("str", p.currentName());
        assertEquals(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("big", p.currentName());
        assertEquals(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("dec", p.currentName());
        assertEquals(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("obj", p.currentName());
        assertEquals(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("bin", p.currentName());
        // no native binary indicator in JSON, so:
        assertEquals(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("AQI=", p.getString());

        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        p.close();
    }
}

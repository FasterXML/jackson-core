package tools.jackson.core.unittest.util;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.JsonTokenId;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.SerializableString;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.StreamWriteCapability;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.JsonParser.NumberType;
import tools.jackson.core.JsonParser.NumberTypeFP;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.JsonGeneratorDelegate;
import tools.jackson.core.util.JsonpCharacterEscapes;
import tools.jackson.core.util.JsonParserDelegate;

import static org.junit.jupiter.api.Assertions.*;

class DelegatesTest extends JacksonCoreTestBase
{
    /**
     * Test default, non-overridden parser delegate.
     */
    @Test
    void parserDelegate() throws IOException
    {
        final int MAX_NUMBER_LEN = 200;
        StreamReadConstraints CUSTOM_CONSTRAINTS = StreamReadConstraints.builder()
                .maxNumberLength(MAX_NUMBER_LEN)
                .build();
        JsonFactory jsonF = JsonFactory.builder()
                .streamReadConstraints(CUSTOM_CONSTRAINTS)
                .build();
        JsonParser parser = jsonF.createParser(ObjectReadContext.empty(),
                "[ 1, true, null, { \"a\": \"foo\" }, \"AQI=\" ]");
        JsonParserDelegate del = new JsonParserDelegate(parser);

        final String TOKEN = "foo";

        // Basic capabilities for parser:
        assertFalse(del.canParseAsync());
        assertFalse(del.canReadObjectId());
        assertFalse(del.canReadTypeId());
        assertEquals(parser.version(), del.version());
        assertSame(parser.streamReadConstraints(), del.streamReadConstraints());
        assertEquals(MAX_NUMBER_LEN, parser.streamReadConstraints().getMaxNumberLength());
        assertSame(parser.streamReadCapabilities(), del.streamReadCapabilities());

        assertEquals(parser.willInternPropertyNames(), del.willInternPropertyNames());

        // configuration
        assertFalse(del.isEnabled(StreamReadFeature.IGNORE_UNDEFINED));
        assertSame(parser, del.delegate());
        assertNull(del.getSchema());

        // initial state
        assertNull(del.currentToken());
        assertFalse(del.hasCurrentToken());
        assertFalse(del.hasStringCharacters());
        assertNull(del.currentValue());
        assertNull(del.currentName());
        assertNull(del.getLastClearedToken());

        assertToken(JsonToken.START_ARRAY, del.nextToken());
        assertEquals(JsonTokenId.ID_START_ARRAY, del.currentTokenId());
        assertTrue(del.hasToken(JsonToken.START_ARRAY));
        assertFalse(del.hasToken(JsonToken.START_OBJECT));
        assertTrue(del.hasTokenId(JsonTokenId.ID_START_ARRAY));
        assertFalse(del.hasTokenId(JsonTokenId.ID_START_OBJECT));
        assertTrue(del.isExpectedStartArrayToken());
        assertFalse(del.isExpectedStartObjectToken());
        assertFalse(del.isExpectedNumberIntToken());
        assertEquals("[", del.getString());
        assertNotNull(del.streamReadContext());
        assertSame(parser.streamReadContext(), del.streamReadContext());

        assertToken(JsonToken.VALUE_NUMBER_INT, del.nextToken());
        assertEquals(1, del.getIntValue());
        assertEquals(1, del.getValueAsInt());
        assertEquals(1, del.getValueAsInt(3));
        assertEquals(1L, del.getValueAsLong());
        assertEquals(1L, del.getValueAsLong(3L));
        assertEquals(1L, del.getLongValue());
        assertEquals(1d, del.getValueAsDouble());
        assertEquals(1d, del.getValueAsDouble(0.25));
        assertEquals(1d, del.getDoubleValue());
        assertTrue(del.getValueAsBoolean());
        assertTrue(del.getValueAsBoolean(false));
        assertEquals((byte)1, del.getByteValue());
        assertEquals((short)1, del.getShortValue());
        assertEquals(1f, del.getFloatValue());
        assertFalse(del.isNaN());
        assertTrue(del.isExpectedNumberIntToken());
        assertEquals(NumberType.INT, del.getNumberType());
        assertEquals(NumberTypeFP.UNKNOWN, del.getNumberTypeFP());
        assertEquals(Integer.valueOf(1), del.getNumberValue());
        assertNull(del.getEmbeddedObject());

        assertToken(JsonToken.VALUE_TRUE, del.nextToken());
        assertTrue(del.getBooleanValue());
        assertEquals(parser.currentLocation(), del.currentLocation());
        assertNull(del.getTypeId());
        assertNull(del.getObjectId());

        assertToken(JsonToken.VALUE_NULL, del.nextToken());
        assertNull(del.currentValue());
        del.assignCurrentValue(TOKEN);

        assertToken(JsonToken.START_OBJECT, del.nextToken());
        assertNull(del.currentValue());

        assertToken(JsonToken.PROPERTY_NAME, del.nextToken());
        assertEquals("a", del.currentName());

        assertToken(JsonToken.VALUE_STRING, del.nextToken());
        del.finishToken();
        assertTrue(del.hasStringCharacters());
        assertEquals("foo", del.getString());
        assertEquals(3, del.getStringLength());

        assertToken(JsonToken.END_OBJECT, del.nextToken());
        assertEquals(TOKEN, del.currentValue());

        assertToken(JsonToken.VALUE_STRING, del.nextToken());
        assertArrayEquals(new byte[] { 1, 2 }, del.getBinaryValue());

        assertToken(JsonToken.END_ARRAY, del.nextToken());

        del.close();
        assertTrue(del.isClosed());
        assertTrue(parser.isClosed());

        parser.close();
    }

    // [core#1869]: releaseBuffered() must be delegated
    @Test
    void parserDelegateReleaseBuffered() throws IOException
    {
        final String DOC = "[1]  {\"a\":2}";
        final String TRAILING = "  {\"a\":2}";

        for (boolean filtering : new boolean[] { false, true }) {
            // byte-based input
            try (JsonParser p = _wrapParser(JSON_FACTORY.createParser(ObjectReadContext.empty(),
                    new ByteArrayInputStream(utf8Bytes(DOC))), filtering)) {
                _readOneElementArray(p);
                assertEquals(-1, p.releaseBuffered(new StringWriter()));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                assertEquals(TRAILING.length(), p.releaseBuffered(bytes));
                assertEquals(TRAILING, bytes.toString(StandardCharsets.UTF_8));
            }
            // char-based input
            try (JsonParser p = _wrapParser(JSON_FACTORY.createParser(ObjectReadContext.empty(),
                    new StringReader(DOC)), filtering)) {
                _readOneElementArray(p);
                assertEquals(-1, p.releaseBuffered(new ByteArrayOutputStream()));
                StringWriter sw = new StringWriter();
                assertEquals(TRAILING.length(), p.releaseBuffered(sw));
                assertEquals(TRAILING, sw.toString());
            }
        }
    }

    private JsonParser _wrapParser(JsonParser p, boolean filtering) {
        if (filtering) {
            return new FilteringParserDelegate(p, TokenFilter.INCLUDE_ALL,
                    TokenFilter.Inclusion.INCLUDE_ALL_AND_PATH, false);
        }
        return new JsonParserDelegate(p);
    }

    private void _readOneElementArray(JsonParser p) {
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
    }

    /**
     * Test default, non-overridden generator delegate.
     */
    @Test
    void generatorDelegate() throws IOException
    {
        final String TOKEN ="foo";

        StringWriter sw = new StringWriter();
        JsonGenerator g0 = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        JsonGeneratorDelegate del = new JsonGeneratorDelegate(g0);

        // Basic capabilities for parser:
        assertTrue(del.canOmitProperties());
        assertFalse(del.canWriteObjectId());
        assertFalse(del.canWriteTypeId());
        assertFalse(del.canWriteComments());
        assertEquals(g0.version(), del.version());
        assertSame(g0.streamWriteCapabilities(), del.streamWriteCapabilities());
        for (StreamWriteCapability cap : StreamWriteCapability.values()) {
            assertEquals(g0.has(cap), del.has(cap), "Capability " + cap + " should match");
        }

        // configuration
        assertFalse(del.isEnabled(StreamWriteFeature.IGNORE_UNKNOWN));
        assertSame(g0, del.delegate());
        assertEquals(g0.getHighestNonEscapedChar(), del.getHighestNonEscapedChar());
        assertEquals(g0.getCharacterEscapes(), del.getCharacterEscapes());
        assertEquals(g0.getPrettyPrinter(), del.getPrettyPrinter());
        assertEquals(g0.streamWriteFeatures(), del.streamWriteFeatures());
        assertSame(g0.objectWriteContext(), del.objectWriteContext());
        assertSame(g0.streamWriteOutputTarget(), del.streamWriteOutputTarget());

        assertFalse(del.isEnabled(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN));
        assertSame(del, del.configure(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN, true),
                "configure() should return the delegate, not the underlying generator");
        assertTrue(del.isEnabled(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN));
        assertTrue(g0.isEnabled(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN));
        del.configure(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN, false);

        // initial state
        assertNull(del.getSchema());
        assertSame(g0.streamWriteContext(), del.streamWriteContext());

        del.writeStartArray();

        assertEquals(1, del.streamWriteOutputBuffered());
        assertSame(g0.streamWriteContext(), del.streamWriteContext());

        del.writeNumber(13);
        assertEquals(g0.streamWriteOutputBuffered(), del.streamWriteOutputBuffered());
        del.writeNumber(BigInteger.ONE);
        del.writeNumber(new BigDecimal(0.5));
        del.writeNumber("137");
        del.writeNull();
        del.writeBoolean(false);
        del.writeString("foo");

        // verify that we can actually set/get "current value" as expected, even with delegates
        assertNull(del.currentValue());
        del.assignCurrentValue(TOKEN);

        del.writeStartObject(null, 0);
        assertNull(del.currentValue());
        del.writeEndObject();
        assertEquals(TOKEN, del.currentValue());

        del.writeStartArray(0);
        del.writeEndArray();

        del.flush();
        assertFalse(del.isClosed());
        assertFalse(g0.isClosed());
        // Should be flushed to output
        assertTrue(sw.toString().startsWith("[13,"));

        del.writeEndArray();

        del.close();
        assertTrue(del.isClosed());
        assertTrue(g0.isClosed());
        assertEquals("[13,1,0.5,137,null,false,\"foo\",{},[]]", sw.toString());

        g0.close();
    }

    // Verify that all write methods return the delegate (this), not the underlying generator
    @Test
    void generatorDelegateReturnValues() throws IOException
    {
        assertEquals("[1,\"test\",true,null] {\"field\":2}", _write(true, del -> {
            assertSame(del, del.writeStartArray());
            assertSame(del, del.writeNumber(1));
            assertSame(del, del.writeString("test"));
            assertSame(del, del.writeBoolean(true));
            assertSame(del, del.writeNull());
            assertSame(del, del.writeEndArray());

            assertSame(del, del.writeStartObject());
            assertSame(del, del.writeName("field"));
            assertSame(del, del.writeNumber(2));
            assertSame(del, del.writeEndObject());
        }));
    }

    @Test
    void generatorDelegateWriteMethods() throws IOException
    {
        final Object MARKER = new Object();
        assertEquals("[[1,2,3],[123456],[0.25,0.5],[\"Bb\",\"Cc\"]]", _write(true, del -> {
            del.writeStartArray(MARKER);
            assertSame(MARKER, del.currentValue());

            del.writeArray(new int[] { 1, 2, 3 }, 0, 3);
            del.writeArray(new long[] { 1, 123456, 2 }, 1, 1);
            del.writeArray(new double[] { 0.25, 0.5, 0.75 }, 0, 2);
            del.writeArray(new String[] { "Aa", "Bb", "Cc" }, 1, 2);
        }));

        assertEquals("[1,12,0.25,0.5,/*foo*/  ]", _write(true, del -> {
            del.writeStartArray(MARKER, 5);
            assertSame(MARKER, del.currentValue());

            del.writeNumber((short) 1);
            del.writeNumber(12L);
            del.writeNumber(0.25);
            del.writeNumber(0.5f);

            del.writeRawValue("/*foo*/");
            del.writeRaw("  ");
        }));

        assertEquals("[1,2,3,4,5.0,6.0,7.5,8,123]", _write(true, del -> {
            del.writeStartArray();
            del.writeNumber((short) 1);
            del.writeNumber(2);
            del.writeNumber(3L);
            del.writeNumber(BigInteger.valueOf(4));
            del.writeNumber(5.0);
            del.writeNumber(6.0f);
            del.writeNumber(new BigDecimal("7.5"));
            del.writeNumber("8");
            del.writeNumber("123".toCharArray(), 0, 3);
            del.writeEndArray();
        }));

        assertEquals("[\"test\",\"hello\",\"serialized\",\"AgME\"]", _write(true, del -> {
            del.writeStartArray();
            del.writeString("test");
            del.writeString("hello world".toCharArray(), 0, 5);
            del.writeString(new SerializedString("serialized"));
            del.writeBinary(new byte[] { 1, 2, 3, 4, 5 }, 1, 3);
            del.writeEndArray();
        }));

        assertEquals("[123,456,abc]", _write(true, del -> {
            del.writeStartArray();
            del.writeRaw("123");
            del.writeRaw(',');
            del.writeRaw("456789", 0, 3);
            del.writeRaw(',');
            del.writeRaw("abc".toCharArray(), 0, 3);
            del.writeEndArray();
        }));

        // Omitted property should not appear in output
        assertEquals("{\"field1\":1,\"field2\":\"value\"}", _write(true, del -> {
            del.writeStartObject();
            del.writeName("field1");
            del.writeNumber(1);
            assertSame(del, del.writeOmittedProperty("omitted"));
            del.writeName(new SerializedString("field2"));
            del.writeString("value");
            del.writeEndObject();
        }));

        // null POJO, tree should write null
        assertEquals("[null,null]", _write(true, del -> {
            del.writeStartArray();
            del.writePOJO(null);
            del.writeTree(null);
            del.writeEndArray();
        }));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        JsonGenerator g0 = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), out);
        try (JsonGeneratorDelegate del = new JsonGeneratorDelegate(g0)) {
            del.writeStartArray();
            byte[] utf8 = utf8Bytes("hello");
            del.writeUTF8String(utf8, 0, utf8.length);
            del.writeEndArray();
        }
        assertEquals("[\"hello\"]", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void generatorDelegateSetCharacterEscapes() throws IOException
    {
        // Built at runtime since javac decodes "\\u" escapes before lexing
        final String value = "a" + ((char) 0x2028) + "b";

        assertEquals("[\"a\\u2028b\"]", _write(true, del -> {
            assertSame(del, del.setCharacterEscapes(JsonpCharacterEscapes.instance()));
            assertSame(JsonpCharacterEscapes.instance(), del.getCharacterEscapes());

            del.writeStartArray();
            del.writeString(value);
            del.writeEndArray();
        }));
    }

    @Test
    void generatorDelegateStreamWriteConstraints() throws IOException
    {
        JsonFactory f = JsonFactory.builder()
                .streamWriteConstraints(StreamWriteConstraints.builder()
                        .maxNestingDepth(7).build())
                .build();
        try (JsonGeneratorDelegate del = new JsonGeneratorDelegate(
                f.createGenerator(ObjectWriteContext.empty(), new StringWriter()))) {
            assertEquals(7, del.streamWriteConstraints().getMaxNestingDepth());
        }
    }

    @Test
    void delegateCopyMethods() throws IOException
    {
        JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), "[123,[true,false]]");
        StringWriter sw = new StringWriter();
        JsonGenerator g0 = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        JsonGeneratorDelegate del = new JsonGeneratorDelegate(g0);

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        del.copyCurrentEvent(p);
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        del.copyCurrentStructure(p);
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_TRUE, p.nextToken());
        assertToken(JsonToken.VALUE_FALSE, p.nextToken());
        del.copyCurrentEvent(p);
        g0.writeEndArray();

        del.close();
        g0.close();
        p.close();
        assertEquals("[123,false]", sw.toString());
    }

    @Test
    void notDelegateCopyMethods() throws IOException
    {
        JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), "[{\"a\":[1,2,{\"b\":3}],\"c\":\"d\"},{\"e\":false},null]");
        StringWriter sw = new StringWriter();
        JsonGenerator g = new JsonGeneratorDelegate(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw), false) {
            @Override
            public JsonGenerator writeName(String name) {
                super.writeName(name+"-test");
                super.writeBoolean(true);
                super.writeName(name);
                return this;
            }
        };
        p.nextToken();
        g.copyCurrentStructure(p);
        g.flush();
        assertEquals("[{\"a-test\":true,\"a\":[1,2,{\"b-test\":true,\"b\":3}],\"c-test\":true,\"c\":\"d\"},{\"e-test\":true,\"e\":false},null]", sw.toString());
        p.close();
        g.close();
    }

    // [core#1867]: methods with default implementations in JsonGenerator must
    // reach overrides of the wrapped generator; with "delegateCopyMethods"
    // disabled, copy methods are handled locally, the rest still delegated
    @Test
    void delegateMethodsWithDefaultImpls1867() throws Exception
    {
        final List<String> nonCopyCalls = List.of(
                "writeRawValue(SerializableString)",
                "writeBinary(byte[])",
                "writeBinary(byte[],int,int)",
                "writeBinary(InputStream,int)");
        for (boolean delegateCopy : new boolean[] { true, false }) {
            List<String> calls = new ArrayList<>();
            assertEquals(a2q("[true,'AQID','Ag==','AQID',1.25,{'a':2.50}]"),
                    _write(delegateCopy, g -> new RecordingGenerator(g, calls), del -> {
                final byte[] bytes = new byte[] { 1, 2, 3 };
                del.writeStartArray();
                del.writeRawValue(new SerializedString("true"));
                del.writeBinary(bytes);
                del.writeBinary(bytes, 1, 1);
                del.writeBinary(new ByteArrayInputStream(bytes), bytes.length);

                try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                        "[1.25,{\"a\":2.50}]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    del.copyCurrentEventExact(p);
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    del.copyCurrentStructureExact(p);
                }
                del.writeEndArray();
            }));
            List<String> exp = new ArrayList<>(nonCopyCalls);
            if (delegateCopy) {
                exp.add("copyCurrentEventExact");
                exp.add("copyCurrentStructureExact");
            }
            assertEquals(exp, calls, "delegateCopyMethods=" + delegateCopy);
        }
    }

    // Wrapped generator that records calls to methods of interest
    static class RecordingGenerator extends JsonGeneratorDelegate
    {
        final List<String> calls;

        RecordingGenerator(JsonGenerator g, List<String> calls) {
            super(g);
            this.calls = calls;
        }

        @Override
        public JsonGenerator writeRawValue(SerializableString text) {
            calls.add("writeRawValue(SerializableString)");
            return super.writeRawValue(text);
        }

        @Override
        public JsonGenerator writeBinary(byte[] data, int offset, int len) {
            calls.add("writeBinary(byte[],int,int)");
            return super.writeBinary(data, offset, len);
        }

        @Override
        public JsonGenerator writeBinary(byte[] data) {
            calls.add("writeBinary(byte[])");
            return super.writeBinary(data);
        }

        @Override
        public int writeBinary(InputStream data, int dataLength) {
            calls.add("writeBinary(InputStream,int)");
            return super.writeBinary(data, dataLength);
        }

        @Override
        public void copyCurrentEventExact(JsonParser p) {
            calls.add("copyCurrentEventExact");
            super.copyCurrentEventExact(p);
        }

        @Override
        public void copyCurrentStructureExact(JsonParser p) {
            calls.add("copyCurrentStructureExact");
            super.copyCurrentStructureExact(p);
        }
    }

    private String _write(boolean delegateCopyMethods,
            ThrowingConsumer<JsonGeneratorDelegate> body) throws IOException
    {
        return _write(delegateCopyMethods, g -> g, body);
    }

    // Writes using a delegate over a String-backed generator (optionally wrapped
    // first), checks that closing the delegate closes the generator
    private String _write(boolean delegateCopyMethods, UnaryOperator<JsonGenerator> wrapper,
            ThrowingConsumer<JsonGeneratorDelegate> body) throws IOException
    {
        StringWriter sw = new StringWriter();
        JsonGenerator g0 = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        JsonGeneratorDelegate del = new JsonGeneratorDelegate(wrapper.apply(g0), delegateCopyMethods);
        body.accept(del);
        del.close();
        assertTrue(del.isClosed());
        assertTrue(g0.isClosed());
        return sw.toString();
    }
}

package tools.jackson.core.unittest.json;

import java.io.*;
import java.nio.file.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.core.*;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.*;
import tools.jackson.core.json.async.NonBlockingByteArrayJsonParser;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

public class JsonFactoryTest
    extends JacksonCoreTestBase
{
    static class BogusSchema implements FormatSchema
    {
        @Override
        public String getSchemaType() {
            return "test";
        }
    }

    /*
    /**********************************************************************
    /* Test methods
    /**********************************************************************
     */

    @TempDir
    Path tempDir;

    @Test
    public void testFeatures() throws Exception
    {
        JsonFactory f = JsonFactory.builder()
                .enable(StreamWriteFeature.IGNORE_UNKNOWN)
                .enable(JsonWriteFeature.QUOTE_PROPERTY_NAMES)
                .enable(TokenStreamFactory.Feature.INTERN_PROPERTY_NAMES)
                .build();
        assertTrue(f.isEnabled(StreamWriteFeature.IGNORE_UNKNOWN));
        assertTrue(f.isEnabled(JsonWriteFeature.QUOTE_PROPERTY_NAMES));
        assertTrue(f.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));

        f = f.rebuild()
                .configure(StreamWriteFeature.IGNORE_UNKNOWN, false)
                .configure(JsonWriteFeature.QUOTE_PROPERTY_NAMES, false)
                .disable(JsonFactory.Feature.INTERN_PROPERTY_NAMES)
                .build();
        assertFalse(f.isEnabled(StreamWriteFeature.IGNORE_UNKNOWN));
        assertFalse(f.isEnabled(JsonWriteFeature.QUOTE_PROPERTY_NAMES));
        assertFalse(f.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));

        assertFalse(f.canHandleBinaryNatively());
    }

    @Test
    public void testFactoryMisc() throws Exception
    {
        assertNull(JSON_FACTORY.getInputDecorator());
        assertNull(JSON_FACTORY.getOutputDecorator());

        assertFalse(JSON_FACTORY.canUseSchema(null));
        assertFalse(JSON_FACTORY.canUseSchema(new BogusSchema()));

        assertEquals(JsonReadFeature.class, JSON_FACTORY.getFormatReadFeatureType());
        assertEquals(JsonWriteFeature.class, JSON_FACTORY.getFormatWriteFeatureType());
    }

    @Test
    public void testCopy() throws Exception
    {
        JsonFactory f = new JsonFactory();
        // first, verify defaults

        // since 3.0:
        assertFalse(f.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));
        assertFalse(f.isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS));
        assertFalse(f.isEnabled(JsonWriteFeature.ESCAPE_NON_ASCII));

        f = f.rebuild()
                .enable(JsonFactory.Feature.INTERN_PROPERTY_NAMES)
                .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
                .enable(JsonWriteFeature.ESCAPE_NON_ASCII)
                .build();
        // then change, verify that changes "stick"
        assertTrue(f.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));
        assertTrue(f.isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS));
        assertTrue(f.isEnabled(JsonWriteFeature.ESCAPE_NON_ASCII));

        JsonFactory jf2 = f.copy();
        assertTrue(jf2.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));
        assertTrue(jf2.isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS));
        assertTrue(jf2.isEnabled(JsonWriteFeature.ESCAPE_NON_ASCII));
    }

    @Test
    public void testRootValues() throws Exception
    {
        assertEquals(" ", JSON_FACTORY.getRootValueSeparator());
        JsonFactoryBuilder b = JsonFactory.builder()
                .rootValueSeparator("/");
        assertEquals(new SerializedString("/"), b.rootValueSeparator());
        JsonFactory f = b.build();
        assertEquals("/", f.getRootValueSeparator());

        // but also test it is used
        assertEquals("1/2/3", _writeRootNumbers(f));

        b = JsonFactory.builder()
                .rootValueSeparator((String)null);
        assertNull(b.rootValueSeparator());

        f = b.build();
        assertNull(f.getRootValueSeparator());
        assertEquals("123", _writeRootNumbers(f));
    }

    private String _writeRootNumbers(JsonFactory f) throws Exception
    {
        StringWriter w = new StringWriter();
        try (JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), w)) {
            g.writeNumber(1);
            g.writeNumber(2);
            g.writeNumber(3);
        }
        return w.toString();
    }

    // Generators for caller-provided targets: must not close them
    @Test
    public void testCreateGeneratorForStreams() throws Exception
    {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        _writeValue(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), outputStream));
        assertEquals("\"value\"", utf8String(outputStream));
        // the stream has not been closed by close
        outputStream.write(1);

        Writer writer = new StringWriter();
        _writeValue(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), writer));
        assertEquals("\"value\"", writer.toString());
        // the writer has not been closed by close
        writer.append('1');

        outputStream = new ByteArrayOutputStream();
        DataOutput dataOutput = new DataOutputStream(outputStream);
        _writeValue(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), dataOutput));
        assertEquals("\"value\"", utf8String(outputStream));
        // the data output has not been closed by close
        dataOutput.write(1);
    }

    @Test
    public void testCreateParserForInputs() throws Exception
    {
        final String DOC = q("value");
        final byte[] bytes = utf8Bytes(DOC);
        final ObjectReadContext ctxt = ObjectReadContext.empty();
        for (JsonParser p : new JsonParser[] {
                JSON_FACTORY.createParser(ctxt, new ByteArrayInputStream(bytes)),
                JSON_FACTORY.createParser(ctxt, new StringReader(DOC)),
                JSON_FACTORY.createParser(ctxt, bytes),
                JSON_FACTORY.createParser(ctxt, DOC),
                JSON_FACTORY.createParser(ctxt, DOC.toCharArray()),
                JSON_FACTORY.createParser(ctxt, (DataInput) new DataInputStream(new ByteArrayInputStream(bytes)))
        }) {
            try (p) {
                assertEquals("value", p.nextStringValue());
            }
        }
    }

    // Generators and parsers for File and Path: Jackson opens (and must close) streams
    @Test
    public void testCreateForFileAndPath() throws Exception
    {
        final File file = tempDir.resolve("file.json").toFile();
        _writeValue(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), file, JsonEncoding.UTF8));
        assertEquals("\"value\"", Files.readString(file.toPath()));
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), file)) {
            assertEquals("value", p.nextStringValue());
        }

        final Path path = tempDir.resolve("path.json");
        _writeValue(JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), path, JsonEncoding.UTF8));
        assertEquals("\"value\"", Files.readString(path));
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), path)) {
            assertEquals("value", p.nextStringValue());
        }

        // and then with an odd encoding
        final File file16 = tempDir.resolve("utf16.json").toFile();
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(),
                file16, JsonEncoding.UTF16_LE)) {
            g.writeStartObject();
            g.writeRaw("   ");
            g.writeEndObject();
        }
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), file16)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
            assertNull(p.nextToken());
        }
    }

    private void _writeValue(JsonGenerator g) throws Exception
    {
        g.writeString("value");
        g.close();
    }

    @Test
    public void testCanonicalization() throws Exception {
        doCanonicalizationTest(true);
        doCanonicalizationTest(false);
    }

    @Test
    public void testBuilderWithJackson2Defaults() {
        JsonFactory factory = JsonFactory.builderWithJackson2Defaults().build();
        assertFalse(factory.isEnabled(StreamReadFeature.USE_FAST_DOUBLE_PARSER));
        assertFalse(factory.isEnabled(StreamReadFeature.USE_FAST_BIG_NUMBER_PARSER));
        assertFalse(factory.isEnabled(JsonWriteFeature.ESCAPE_FORWARD_SLASHES));
        assertFalse(factory.isEnabled(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8));
    }

    // Configure the JsonFactory as expected, and verify across common shapes of input
    // to cover common JsonParser implementations.
    private void doCanonicalizationTest(boolean canonicalize) throws Exception {
        String contents = "{\"a\":true,\"a\":true}";
        byte[] data = utf8Bytes(contents);
        JsonFactory factory = JsonFactory.builder()
                .configure(JsonFactory.Feature.CANONICALIZE_PROPERTY_NAMES, canonicalize)
                .build();
        final ObjectReadContext ctxt = ObjectReadContext.empty();
        for (JsonParser p : new JsonParser[] {
                factory.createParser(ctxt, contents),
                factory.createParser(ctxt, data),
                factory.createParser(ctxt, new ByteArrayInputStream(data)),
                factory.createParser(ctxt, new StringReader(contents)),
                factory.createParser(ctxt, (DataInput) new DataInputStream(new ByteArrayInputStream(data)))
        }) {
            try (p) {
                verifyCanonicalizationTestResult(p, canonicalize);
            }
        }
        try (NonBlockingByteArrayJsonParser parser = (NonBlockingByteArrayJsonParser) factory.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            parser.feedInput(data, 0, data.length);
            parser.endOfInput();
            verifyCanonicalizationTestResult(parser, canonicalize);
        }
    }

    private void verifyCanonicalizationTestResult(JsonParser parser, boolean canonicalize) throws Exception {
        assertToken(JsonToken.START_OBJECT, parser.nextToken());
        String field1 = parser.nextName();
        assertEquals("a", field1);
        assertToken(JsonToken.VALUE_TRUE, parser.nextToken());
        String field2 = parser.nextName();
        assertEquals("a", field2);
        if (canonicalize) {
            assertSame(field1, field2);
        } else {
            // n.b. It's possible that this may flake if a garbage collector with string deduplication
            // enabled is used. Such a failure is unlikely because younger GC generations are typically
            // not considered for deduplication due to high churn, but under heavy memory pressure it
            // may be possible. I've left this comment in an attempt to simplify investigation in the
            // off-chance that such flakes eventually occur.
            assertNotSame(field1, field2);
        }
        assertToken(JsonToken.VALUE_TRUE, parser.nextToken());
        assertToken(JsonToken.END_OBJECT, parser.nextToken());
    }
}

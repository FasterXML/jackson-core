package tools.jackson.core.unittest.base64;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.Base64Variant;
import tools.jackson.core.Base64Variants;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

class Base64BinaryParsingTest
    extends JacksonCoreTestBase
{
    // all modes except throttled Reader
    private final static int[] TEXT_TEST_MODES = {
        MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED, MODE_DATA_INPUT, MODE_READER
    };

    @Test
    void base64Text() throws Exception
    {
        final int[] LENS = { 1, 2, 3, 4, 7, 9, 32, 33, 34, 35 };
        final Base64Variant[] VARIANTS = {
                Base64Variants.MIME,
                Base64Variants.MIME_NO_LINEFEEDS,
                Base64Variants.MODIFIED_FOR_URL,
                Base64Variants.PEM
        };
        for (int mode : TEXT_TEST_MODES) {
            for (int len : LENS) {
                byte[] input = new byte[len];
                for (int i = 0; i < input.length; ++i) {
                    input[i] = (byte) i;
                }
                for (Base64Variant variant : VARIANTS) {
                    try (JsonParser p = _writeAndParse(mode,
                            g -> g.writeBinary(variant, input, 0, input.length))) {
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        // minor twist: for even-length values, force access as String first:
                        if ((len & 1) == 0) {
                            assertNotNull(p.getString());
                        }
                        byte[] data;
                        try {
                            data = p.getBinaryValue(variant);
                        } catch (Exception e) {
                            throw new RuntimeException("Failed (variant "+variant+", data length "+len+"): "+e.getMessage(), e);
                        }
                        assertArrayEquals(input, data);
                        _verifyEnd(p, mode);
                    }
                }
            }
        }
    }

    @Test
    void streaming() throws IOException
    {
        final int[] SIZES = new int[] {
            1, 2, 3, 4, 5, 6,
            7, 8, 12,
            100, 350, 1900, 6000, 19000, 65000,
            139000
        };
        for (int mode : TEXT_TEST_MODES) {
            for (int size : SIZES) {
                byte[] data = new byte[size];
                for (int i = 0; i < size; ++i) {
                    data[i] = (byte) (i % 255);
                }
                try (JsonParser p = _writeAndParse(mode, g -> {
                    g.writeStartObject();
                    g.writeName("b");
                    g.writeBinary(data);
                    g.writeEndObject();
                })) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("b", p.currentName());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    ByteArrayOutputStream result = new ByteArrayOutputStream(size);
                    assertEquals(size, p.readBinaryValue(result));
                    assertArrayEquals(data, result.toByteArray());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    _verifyEnd(p, mode);
                }
            }
        }
    }

    @Test
    void simple() throws IOException
    {
        final byte[] exp = Base64GenerationTest.WIKIPEDIA_BASE64_AS_BYTES;
        final String encoded = Base64GenerationTest.WIKIPEDIA_BASE64_ENCODED;
        for (int mode : ALL_MODES) {
            // [core#414]: Allow leading/trailing white-space, ensure it is accepted
            for (String doc : new String[] { encoded, "   "+encoded, encoded+"   ", "   "+encoded+"   " }) {
                try (JsonParser p = createParser(mode, q(doc))) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(exp, p.getBinaryValue());
                }
            }
        }
    }

    @Test
    void inArray() throws IOException
    {
        final int entryCount = 7;

        StringWriter sw = new StringWriter();
        byte[][] entries = new byte[entryCount][];
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw)) {
            g.writeStartArray();
            for (int i = 0; i < entryCount; ++i) {
                byte[] b = new byte[200 + i * 100];
                for (int x = 0; x < b.length; ++x) {
                    b[x] = (byte) (i + x);
                }
                entries[i] = b;
                g.writeBinary(b);
            }
            g.writeEndArray();
        }

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, sw.toString())) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (int i = 0; i < entryCount; ++i) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(entries[i], p.getBinaryValue());
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    @Test
    void withEscaped() throws IOException
    {
        for (int mode : ALL_MODES) {
            // Input: "Test!" -> "VGVzdCE="; first with embedded linefeed half-way through
            _verifyEscaped(mode, q("VGVz\\ndCE="), "Test!");
            // and then with escaped chars
            _verifyEscaped(mode, q("V\\u0047V\\u007AdCE="), "Test!");
            // 06-Sep-2018, tatu: actually one more, test escaping of padding
            _verifyEscaped(mode, q("VGVzdCE\\u003d"), "Test!");
            // and then different padding; "X" -> "WA=="
            _verifyEscaped(mode, q("WA\\u003D\\u003D"), "X");
        }
    }

    @Test
    void invalidBase64() throws IOException
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "[ ]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                StreamReadException e = assertThrows(StreamReadException.class,
                        () -> p.getBinaryValue());
                verifyException(e, "current token");
                verifyException(e, "cannot access as binary");
            }
            // illegal padding
            _verifyInvalid(mode, q("a==="), Base64Variants.MIME, false, "padding only legal");
            // invalid space within
            _verifyInvalid(mode, q("ab de"), Base64Variants.MIME, false, "illegal white space");
            // something else
            _verifyInvalid(mode, q("ab#?"), Base64Variants.MIME, false, "illegal character '#'");

            // Missing padding: check both without and with accessing String first
            final String MISSING_PADDING = "Unexpected end of base64-encoded String: base64 variant 'MIME' expects padding";
            for (boolean textFirst : new boolean[] { false, true }) {
                _verifyInvalid(mode, q("fQ"), Base64Variants.MIME, textFirst, MISSING_PADDING); // 1 byte
                _verifyInvalid(mode, q("A/A"), Base64Variants.MIME, textFirst, MISSING_PADDING); // 2 bytes
            }
        }
    }

    @Test
    void okMissingPadding() throws IOException
    {
        final Base64Variant b64 = Base64Variants.MODIFIED_FOR_URL;
        for (byte[] input : new byte[][] { { (byte) 0xAD }, { (byte) 0xAC, (byte) 0xDC } }) {
            final String encoded = b64.encode(input, false);
            // 1 byte -> 2 encoded chars; 2 bytes -> 3 encoded chars
            assertEquals(input.length+1, encoded.length());
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(mode, q(encoded))) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(input, p.getBinaryValue(b64));
                }
            }
        }
    }

    /*
    /**********************************************************
    /* Test helper methods
    /**********************************************************
     */

    // Writes content (as chars for Reader, bytes otherwise), returns parser for it
    private JsonParser _writeAndParse(int mode, Consumer<JsonGenerator> writer)
    {
        if (mode == MODE_READER) {
            StringWriter chars = new StringWriter();
            try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), chars)) {
                writer.accept(g);
            }
            return JSON_FACTORY.createParser(ObjectReadContext.empty(), chars.toString());
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(),
                bytes, JsonEncoding.UTF8)) {
            writer.accept(g);
        }
        return createParser(mode, bytes.toByteArray());
    }

    // Decodes using both access methods
    private void _verifyEscaped(int mode, String doc, String exp)
    {
        try (JsonParser p = createParser(mode, doc)) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals(exp, new String(p.getBinaryValue(), StandardCharsets.US_ASCII));
            _verifyEnd(p, mode);
        }
        try (JsonParser p = createParser(mode, doc)) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            p.readBinaryValue(bytes);
            assertEquals(exp, bytes.toString(StandardCharsets.US_ASCII));
            _verifyEnd(p, mode);
        }
    }

    private void _verifyInvalid(int mode, String doc, Base64Variant b64, boolean textFirst,
            String expMsg)
    {
        try (JsonParser p = createParser(mode, doc)) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            if (textFirst) {
                p.getString();
            }
            StreamReadException e = assertThrows(StreamReadException.class,
                    () -> p.getBinaryValue(b64));
            verifyException(e, expMsg);
        }
    }

    private void _verifyEnd(JsonParser p, int mode)
    {
        if (mode != MODE_DATA_INPUT) { // no look-ahead for DataInput
            assertNull(p.nextToken());
        }
    }
}

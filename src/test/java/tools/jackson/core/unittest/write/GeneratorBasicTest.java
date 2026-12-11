package tools.jackson.core.unittest.write;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that the basic generator
 * functionality works as expected.
 */
public class GeneratorBasicTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory JSON_F = sharedStreamFactory();

    private final static JsonFactory JSON_MAX_NESTING_1 = JsonFactory.builder()
            .streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(1).build())
            .build();

    private final static boolean[] BOOLEANS = { false, true };

    // // // First, tests for primitive (non-structured) values

    @Test
    void stringWrite() throws Exception
    {
        String[] inputStrings = new String[] { "", "X", "1234567890" };
        for (boolean useWriter : BOOLEANS) {
            for (boolean writeString : BOOLEANS) {
                for (int strIx = 0; strIx < inputStrings.length; ++strIx) {
                    String input = inputStrings[strIx];
                    JsonGenerator gen;
                    ByteArrayOutputStream bout = new ByteArrayOutputStream();
                    if (useWriter) {
                        gen = JSON_F.createGenerator(ObjectWriteContext.empty(),
                                new OutputStreamWriter(bout, "UTF-8"));
                    } else {
                        gen = JSON_F.createGenerator(ObjectWriteContext.empty(),
                                bout, JsonEncoding.UTF8);
                    }
                    if (writeString) {
                        gen.writeString(input);
                    } else {
                        int len = input.length();
                        char[] buffer = new char[len + 20];
                        // Let's use non-zero base offset too...
                        input.getChars(0, len, buffer, strIx);
                        gen.writeString(buffer, strIx, len);
                    }
                    gen.flush();
                    gen.close();
                    try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(),
                            new ByteArrayInputStream(bout.toByteArray()))) {
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        assertEquals(input, p.getString());
                        assertNull(p.nextToken());
                    }
                }
            }
        }
    }

    @Test
    void intValueWrite() throws Exception
    {
        final int[] VALUES = new int[] {
            0, 1, -9, 32, -32, 57, 189, 2017, -9999, 13240, 123456,
            1111111, 22222222, 123456789,
            7300999, -7300999,
            99300999, -99300999,
            999300999, -999300999,
            1000300999, 2000500126, -1000300999, -2000500126,
            Integer.MIN_VALUE, Integer.MAX_VALUE
        };
        for (int value : VALUES) {
            _verifyRootScalar(g -> g.writeNumber(value), JsonToken.VALUE_NUMBER_INT,
                    String.valueOf(value), p -> assertEquals(value, p.getIntValue()));
        }
    }

    @Test
    void longValueWrite() throws Exception
    {
        final long[] VALUES = new long[] {
            0L, 1L, -1L, 2000100345, -12005002294L,
            5111222333L, -5111222333L,
            65111222333L, -65111222333L,
            123456789012L, -123456789012L,
            123456789012345L, -123456789012345L,
            123456789012345789L, -123456789012345789L,
            Long.MIN_VALUE, Long.MAX_VALUE
        };
        for (long value : VALUES) {
            _verifyRootScalar(g -> g.writeNumber(value), JsonToken.VALUE_NUMBER_INT,
                    String.valueOf(value), p -> assertEquals(value, p.getLongValue()));
        }
    }

    @Test
    void booleanAndNullWrite() throws Exception
    {
        _verifyRootScalar(g -> g.writeBoolean(true), JsonToken.VALUE_TRUE, "true", p -> { });
        _verifyRootScalar(g -> g.writeBoolean(false), JsonToken.VALUE_FALSE, "false", p -> { });
        _verifyRootScalar(g -> g.writeNull(), JsonToken.VALUE_NULL, "null", p -> { });
    }

    // Writes a root-level scalar (with and without trailing padding) with both
    // Writer- and OutputStream-backed generators, verifies by parsing
    private void _verifyRootScalar(Consumer<JsonGenerator> writer, JsonToken expToken,
            String expText, Consumer<JsonParser> valueCheck) throws Exception
    {
        for (boolean pad : BOOLEANS) {
            for (boolean useBytes : BOOLEANS) {
                String doc = WriteTestHelper.write(JSON_F, useBytes, g -> {
                    writer.accept(g);
                    if (pad) {
                        g.writeRaw(" ");
                    }
                });
                try (JsonParser p = useBytes
                        ? JSON_F.createParser(ObjectReadContext.empty(), doc.getBytes(StandardCharsets.UTF_8))
                        : JSON_F.createParser(ObjectReadContext.empty(), doc)) {
                    assertToken(expToken, p.nextToken());
                    // Scalars are always available as lexical representation too
                    assertEquals(expText, p.getString());
                    valueCheck.accept(p);
                    assertNull(p.nextToken());
                }
            }
        }
    }

    // // Then root-level output testing

    @Test
    void rootIntsWrite() throws Exception
    {
        for (boolean useBytes : BOOLEANS) {
            String docStr = WriteTestHelper.write(JSON_F, useBytes, g -> {
                g.writeNumber(1);
                g.writeNumber((short) 2); // for test coverage
                g.writeNumber(-13);
            });
            try (JsonParser p = createParserUsingReader(JSON_F, docStr)) {
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(1, p.getIntValue());
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(2, p.getIntValue());
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(-13, p.getIntValue());
                assertNull(p.nextToken());
            }
        }
    }

    // Convenience methods

    @Test
    void fieldValueWrites() throws Exception
    {
        assertEquals("{\"short\":3,\"int\":3,\"long\":3,\"big\":1707,\"double\":0.25,\"float\":-0.25,\"decimal\":17.07}",
                WriteTestHelper.writeBoth(JSON_F, gen -> {
                    gen.writeStartObject();
                    gen.writeNumberProperty("short", (short) 3);
                    gen.writeNumberProperty("int", 3);
                    gen.writeNumberProperty("long", 3L);
                    gen.writeNumberProperty("big", new BigInteger("1707"));
                    gen.writeNumberProperty("double", 0.25);
                    gen.writeNumberProperty("float", -0.25f);
                    gen.writeNumberProperty("decimal", new BigDecimal("17.07"));
                    gen.writeEndObject();
                }));
    }

    // Number text longer than the output buffer must be chunked across flushes,
    // both plain and quoted (WRITE_NUMBERS_AS_STRINGS), for all number types
    // written via their String form
    @Test
    void longNumberTextAcrossBufferBoundary() throws Exception
    {
        // 10-Dec-2026, tatu: Reduced from 20_000 for faster test runs; still longer
        //    than output buffers (8000 bytes, 4000 chars)
        final int len = 10_000;
        final StringBuilder sb = new StringBuilder(len);
        sb.append('7');
        for (int i = 1; i < len; ++i) {
            sb.append((char) ('0' + ((i - 1) % 10)));
        }
        final String digits = sb.toString();
        final BigInteger bigInt = new BigInteger(digits);
        final BigDecimal bigDec = new BigDecimal(digits + ".5");

        for (boolean quoted : BOOLEANS) {
            // fresh factory as test relies on default (recycled) buffer sizes
            TokenStreamFactory f = JsonFactory.builder()
                    .configure(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS, quoted)
                    .build();
            String q = quoted ? "\"" : "";
            String exp = "[" + q + digits + q + "," + q + digits + ".5" + q + "]";
            assertEquals(exp, WriteTestHelper.writeBoth(f, gen -> {
                gen.writeStartArray();
                gen.writeNumber(bigInt);
                gen.writeNumber(bigDec);
                gen.writeEndArray();
            }));
        }
    }

    /**
     * Unit test that tries to trigger buffer-boundary conditions
     */
    @Test
    void longerObjects() throws Exception
    {
        // 10-Dec-2026, tatu: Reduced from 1500 (then 400) for faster test runs
        final int rounds = 100;
        final String[] names = new String[26 * 20];
        int ix = 0;
        for (int letter = 'a'; letter <= 'z'; ++letter) {
            for (int index = 0; index < 20; ++index) {
                // NOTE: `letter` appended as int (char code)
                names[ix++] = (letter > 'f') ? ("X"+letter+index) : ("__"+index+letter);
            }
        }
        for (int mode = 0; mode < 3; ++mode) {
            ByteArrayOutputStream bout = new ByteArrayOutputStream(200);
            final ObjectWriteContext writeCtxt = ObjectWriteContext.empty();
            JsonGenerator g;
            switch (mode) {
            case 0:
                g = JSON_F.createGenerator(writeCtxt, new OutputStreamWriter(bout, "UTF-8"));
                break;
            case 1:
                g = JSON_F.createGenerator(writeCtxt, bout, JsonEncoding.UTF8);
                break;
            default:
                g = JSON_F.createGenerator(writeCtxt, (DataOutput) new DataOutputStream(bout));
            }

            g.writeStartObject();
            for (int round = 0; round < rounds; ++round) {
                for (int i = 0; i < names.length; ++i) {
                    g.writeName(names[i]);
                    g.writeNumber((i % 20) - 1);
                    if ((i % 20) == 19) {
                        g.writeRaw('\n');
                    }
                }
            }
            g.writeEndObject();
            g.close();

            try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), bout.toByteArray())) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                for (int round = 0; round < rounds; ++round) {
                    for (int i = 0; i < names.length; ++i) {
                        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                        assertEquals(names[i], p.currentName());
                        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                        assertEquals((i % 20) - 1, p.getIntValue());
                    }
                }
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    /**
     * Test to verify that output context actually contains useful information
     */
    @Test
    void outputContext() throws Exception
    {
        StringWriter sw = new StringWriter();
        JsonGenerator gen = JSON_F.createGenerator(ObjectWriteContext.empty(), sw);
        TokenStreamContext ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inRoot());

        gen.writeStartObject();
        assertTrue(gen.streamWriteContext().inObject());

        gen.writeName("a");
        assertEquals("a", gen.streamWriteContext().currentName());

        gen.writeStartArray();
        assertTrue(gen.streamWriteContext().inArray());

        gen.writeStartObject();
        assertTrue(gen.streamWriteContext().inObject());

        gen.writeName("b");
        ctxt = gen.streamWriteContext();
        assertEquals("b", ctxt.currentName());
        gen.writeNumber(123);
        assertEquals("b", ctxt.currentName());

        gen.writeName("c");
        assertEquals("c", gen.streamWriteContext().currentName());
        gen.writeNumber(5);
//        assertEquals("c", gen.getOutputContext().currentName());

        gen.writeName("d");
        assertEquals("d", gen.streamWriteContext().currentName());

        gen.writeStartArray();
        ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inArray());
        assertEquals(0, ctxt.getCurrentIndex());
        assertEquals(0, ctxt.getEntryCount());

        gen.writeBoolean(true);
        ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inArray());
        // NOTE: index still refers to currently output entry
        assertEquals(0, ctxt.getCurrentIndex());
        assertEquals(1, ctxt.getEntryCount());

        gen.writeNumber(3);
        ctxt = gen.streamWriteContext();
        assertTrue(ctxt.inArray());
        assertEquals(1, ctxt.getCurrentIndex());
        assertEquals(2, ctxt.getEntryCount());

        gen.writeEndArray();
        assertTrue(gen.streamWriteContext().inObject());

        gen.writeEndObject();
        assertTrue(gen.streamWriteContext().inArray());

        gen.writeEndArray();
        assertTrue(gen.streamWriteContext().inObject());

        gen.writeEndObject();

        assertTrue(gen.streamWriteContext().inRoot());

        gen.close();
    }

    // for [core#195] (output buffered)
    @Test
    void outputTargetAndBuffered() throws Exception
    {
        for (boolean useBytes : BOOLEANS) {
            Object target = useBytes ? new ByteArrayOutputStream() : new StringWriter();
            JsonGenerator gen = useBytes
                    ? JSON_F.createGenerator(ObjectWriteContext.empty(), (OutputStream) target)
                    : JSON_F.createGenerator(ObjectWriteContext.empty(), (Writer) target);
            assertSame(target, gen.streamWriteOutputTarget());

            gen.writeStartArray(); // 1 byte
            gen.writeNumber(1234); // 4 bytes
            assertEquals(5, gen.streamWriteOutputBuffered());
            gen.flush();
            assertEquals(0, gen.streamWriteOutputBuffered());
            gen.writeEndArray();
            assertEquals(1, gen.streamWriteOutputBuffered());
            gen.close();
            assertEquals(0, gen.streamWriteOutputBuffered());
        }
    }

    @Test
    void nestingDepthWithSmallLimit() throws Exception
    {
        for (boolean useBytes : BOOLEANS) {
            for (boolean nestedArray : BOOLEANS) {
                try {
                    WriteTestHelper.write(JSON_MAX_NESTING_1, useBytes, gen -> {
                        gen.writeStartObject();
                        if (nestedArray) {
                            gen.writeName("array");
                            gen.writeStartArray();
                        } else {
                            gen.writeName("object");
                            gen.writeStartObject();
                        }
                    });
                    fail("expected StreamConstraintsException");
                } catch (StreamConstraintsException e) {
                    assertThat(e.getMessage())
                        .startsWith("Document nesting depth (2) exceeds the maximum allowed (1, from `StreamWriteConstraints.getMaxNestingDepth()`)");
                }
            }
        }
    }

    // NOTE: test for binary data under `base64/` tests
    @Test
    void asEmbedded() throws Exception
    {
        assertEquals("null", WriteTestHelper.writeBoth(JSON_F, g -> g.writeEmbeddedObject(null)));

        // also, for fun, try illegal unknown thingy
        for (boolean useBytes : BOOLEANS) {
            try {
                // try writing a Class object
                WriteTestHelper.write(JSON_F, useBytes, g -> g.writeEmbeddedObject(getClass()));
                fail("Expected an exception");
            } catch (StreamWriteException e) {
                verifyException(e, "No native support for");
            }
        }
    }

    @Test
    void capabilitiesAccess() throws Exception
    {
        for (boolean useBytes : BOOLEANS) {
            WriteTestHelper.write(JSON_F, useBytes, g -> {
                assertFalse(g.streamWriteCapabilities().isEnabled(StreamWriteCapability.CAN_WRITE_BINARY_NATIVELY));
                assertFalse(g.has(StreamWriteCapability.CAN_WRITE_BINARY_NATIVELY));
                assertTrue(g.has(StreamWriteCapability.CAN_WRITE_FORMATTED_NUMBERS));
            });
        }
    }
}

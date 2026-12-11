package tools.jackson.core.unittest.write;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that the {@link StreamWriteFeature#USE_FAST_DOUBLE_WRITER} direct-to-buffer
 * path (of both {@code UTF8JsonGenerator} and {@code WriterBasedJsonGenerator})
 * reserves enough room for the longest possible output, and flushes correctly
 * when values land on the output buffer boundary.
 */
public class FastDoubleBufferBoundaryTest extends JacksonCoreTestBase
{
    // Longest double output: 17 significant digits, sign, 3-digit negative exponent
    // (same as -Double.MIN_NORMAL)
    private final static double LONGEST_DOUBLE = -2.2250738585072014E-308;
    // Longest float output: 9 significant digits, sign, 2-digit negative exponent
    private final static float LONGEST_FLOAT = -1.01897876E-22f;

    // Not shared: tests rely on exact (recycled) output buffer sizes
    private final JsonFactory FAST_FACTORY = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .build();

    private final JsonFactory FAST_AS_STRINGS_FACTORY = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .enable(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS)
            .build();

    @Test
    void numbersAtEveryBufferOffset() throws Exception
    {
        for (boolean bytes : new boolean[] { true, false }) {
            _verifyAllOffsets(FAST_FACTORY, bytes, LONGEST_DOUBLE, String.valueOf(LONGEST_DOUBLE));
            _verifyAllOffsets(FAST_FACTORY, bytes, LONGEST_FLOAT, String.valueOf(LONGEST_FLOAT));
        }
    }

    @Test
    void numbersAsStringsAtEveryBufferOffset() throws Exception
    {
        for (boolean bytes : new boolean[] { true, false }) {
            _verifyAllOffsets(FAST_AS_STRINGS_FACTORY, bytes, LONGEST_DOUBLE,
                    q(String.valueOf(LONGEST_DOUBLE)));
            _verifyAllOffsets(FAST_AS_STRINGS_FACTORY, bytes, LONGEST_FLOAT,
                    q(String.valueOf(LONGEST_FLOAT)));
        }
    }

    @Test
    void floatsAcrossBufferBoundary() throws Exception
    {
        // Float-only so that its (smaller) flush reserve is what trips
        final float v = -Float.MIN_NORMAL;
        final String expectedOne = NumberOutput.toString(v, true);
        final int count = 3000;
        for (boolean bytes : new boolean[] { false, true }) {
            String json = WriteTestHelper.write(FAST_FACTORY, bytes, gen -> {
                gen.writeStartArray();
                for (int i = 0; i < count; ++i) {
                    gen.writeNumber(v);
                }
                gen.writeEndArray();
            });
            assertTrue(json.startsWith("["));
            assertTrue(json.endsWith("]"));
            String[] parts = json.substring(1, json.length() - 1).split(",");
            assertEquals(count, parts.length);
            for (int i = 0; i < count; ++i) {
                assertEquals(expectedOne, parts[i], "at index " + i);
            }
        }
    }

    @Test
    void mixedLengthsAcrossBufferBoundary() throws Exception
    {
        // Varying lengths so that boundary is hit at different offsets
        final double[] values = { 1.0, -Double.MIN_NORMAL, 0.1, 123456789.0, 1.0E-300, -2.5 };
        final int count = 4000;
        StringBuilder expected = new StringBuilder("[");
        for (int i = 0; i < count; ++i) {
            if (i > 0) {
                expected.append(',');
            }
            expected.append(NumberOutput.toString(values[i % values.length], true));
        }
        expected.append(']');
        assertEquals(expected.toString(), WriteTestHelper.write(FAST_FACTORY, false,
                gen -> _writeValues(gen, values, count)));
    }

    // [core#1704]: PrettyPrinter writes indentation from within _verifyValueWrite(),
    // just before the fast path checks for room; varying the indent width walks the
    // value across every offset relative to the output buffer edge.
    @Test
    void prettyPrintedAcrossBufferBoundary() throws Exception
    {
        final double[] values = { -Double.MIN_NORMAL, 1.0, 0.1, 123456789.0, 1.0E-300, -2.5 };
        final int count = 500;

        for (int indentLen = 1; indentLen <= 40; ++indentLen) {
            ObjectWriteContext ctxt = WriteTestHelper.prettyContext(new DefaultPrettyPrinter()
                    .withArrayIndenter(new DefaultIndenter(" ".repeat(indentLen), "\n")));
            // Char- and byte-backed generators must agree...
            String doc = WriteTestHelper.writeBoth(FAST_FACTORY, ctxt,
                    gen -> _writeValues(gen, values, count));
            // ... and every value must survive the round trip
            String desc = "indentLen="+indentLen;
            try (JsonParser p = FAST_FACTORY.createParser(ObjectReadContext.empty(), doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (int i = 0; i < count; ++i) {
                    final int ix = i;
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(values[i % values.length], p.getDoubleValue(),
                            () -> desc+", index "+ix);
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    // Writes padding of increasing length before the number so that the value starts at
    // every possible distance from the end of the generator's output buffer.
    private void _verifyAllOffsets(JsonFactory f, boolean bytes, Number value, String expected)
        throws Exception
    {
        // BufferRecycler sizes: byte write-encoding buffer 8000, char concat buffer 4000
        final int bufferSize = bytes ? 8000 : 4000;
        final int padStart = bufferSize - 100;
        final Consumer<JsonGenerator> numberWriter = (value instanceof Double)
                ? g -> g.writeNumber(value.doubleValue())
                : g -> g.writeNumber(value.floatValue());

        for (int padLen = padStart; padLen < bufferSize; ++padLen) {
            final String pad = "x".repeat(padLen);
            String json = WriteTestHelper.write(f, bytes, g -> {
                g.writeStartArray();
                g.writeString(pad);
                numberWriter.accept(g);
                g.writeEndArray();
            });
            final int len = padLen;
            assertEquals("[\""+pad+"\","+expected+"]", json,
                    () -> "padding length "+len+" (bytes="+bytes+")");
        }
    }

    private void _writeValues(JsonGenerator gen, double[] values, int count)
    {
        gen.writeStartArray();
        for (int i = 0; i < count; ++i) {
            gen.writeNumber(values[i % values.length]);
        }
        gen.writeEndArray();
    }
}

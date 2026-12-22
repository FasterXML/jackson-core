package tools.jackson.core.unittest.write;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.SerializableString;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.io.CharacterEscapes;
import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the quoted (`WRITE_NUMBERS_AS_STRINGS` / `WRITE_NAN_AS_STRINGS`)
 * float/double output paths when {@link StreamWriteFeature#USE_FAST_DOUBLE_WRITER}
 * is enabled, for both byte- and char-backed generators.
 */
public class FastDoubleQuotedWriteTest extends JacksonCoreTestBase
{
    private final static JsonFactory NUMBERS_AS_STRINGS = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .enable(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS)
            .build();

    // Note: WRITE_NAN_AS_STRINGS enabled by default
    private final static JsonFactory NAN_AS_STRINGS = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .enable(JsonWriteFeature.WRITE_NAN_AS_STRINGS)
            .build();

    private final static double[] DOUBLES = {
        0.0, -0.0, 1.5, -1.5, 123.456789, 1.0E10, 1.0E-10,
        Double.MAX_VALUE, Double.MIN_VALUE, Double.MIN_NORMAL,
        Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
    };

    private final static float[] FLOATS = {
        0.0f, -0.0f, 1.5f, -1.5f, 123.456f, 1.0E10f, 1.0E-10f,
        Float.MAX_VALUE, Float.MIN_VALUE, Float.MIN_NORMAL,
        Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
    };

    @Test
    void testNumbersAsStrings() throws Exception
    {
        for (double v : DOUBLES) {
            assertEquals(q(NumberOutput.toString(v, true)), _write(NUMBERS_AS_STRINGS, v));
        }
        for (float v : FLOATS) {
            assertEquals(q(NumberOutput.toString(v, true)), _write(NUMBERS_AS_STRINGS, v));
        }
    }

    @Test
    void testNaNAsStrings() throws Exception
    {
        // Only non-finite values get quoted
        assertEquals(q("NaN"), _write(NAN_AS_STRINGS, Double.NaN));
        assertEquals(q("Infinity"), _write(NAN_AS_STRINGS, Double.POSITIVE_INFINITY));
        assertEquals(q("-Infinity"), _write(NAN_AS_STRINGS, Double.NEGATIVE_INFINITY));
        assertEquals("1.5", _write(NAN_AS_STRINGS, 1.5));

        assertEquals(q("NaN"), _write(NAN_AS_STRINGS, Float.NaN));
        assertEquals(q("Infinity"), _write(NAN_AS_STRINGS, Float.POSITIVE_INFINITY));
        assertEquals(q("-Infinity"), _write(NAN_AS_STRINGS, Float.NEGATIVE_INFINITY));
        assertEquals("1.5", _write(NAN_AS_STRINGS, 1.5f));
    }

    @Test
    void testNaNAsStringsDisabled() throws Exception
    {
        // With WRITE_NAN_AS_STRINGS off, non-finite values go through the
        // unquoted fast path (which must still render them correctly)
        JsonFactory f = JsonFactory.builder()
                .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
                .disable(JsonWriteFeature.WRITE_NAN_AS_STRINGS)
                .build();
        assertEquals("NaN", _write(f, Double.NaN));
        assertEquals("Infinity", _write(f, Double.POSITIVE_INFINITY));
        assertEquals("-Infinity", _write(f, Double.NEGATIVE_INFINITY));

        assertEquals("NaN", _write(f, Float.NaN));
        assertEquals("Infinity", _write(f, Float.POSITIVE_INFINITY));
        assertEquals("-Infinity", _write(f, Float.NEGATIVE_INFINITY));
    }

    @Test
    void testQuotedAcrossBufferBoundary() throws Exception
    {
        final double[] values = { -Double.MIN_NORMAL, 1.0, 0.1, Double.NaN, 1.0E-300 };
        final float[] fvalues = { -Float.MIN_NORMAL, 1.0f, 0.1f, Float.NaN, 1.0E-30f };
        final int count = 4000;
        StringBuilder expected = new StringBuilder("[");
        for (int i = 0; i < count; ++i) {
            if (i > 0) {
                expected.append(',');
            }
            expected.append(q(NumberOutput.toString(values[i % values.length], true)));
            expected.append(',');
            expected.append(q(NumberOutput.toString(fvalues[i % fvalues.length], true)));
        }
        expected.append(']');

        assertEquals(expected.toString(), WriteTestHelper.writeBoth(NUMBERS_AS_STRINGS, gen -> {
            gen.writeStartArray();
            for (int i = 0; i < count; ++i) {
                gen.writeNumber(values[i % values.length]);
                gen.writeNumber(fvalues[i % fvalues.length]);
            }
            gen.writeEndArray();
        }));
    }

    @Test
    void testQuotedFloatsOnlyAcrossBufferBoundary() throws Exception
    {
        // Float-only run: the float flush check has a smaller reserve than the
        // double one, so mixing types never lets it trigger
        final float[] fvalues = { -Float.MIN_NORMAL, 1.0f, 0.1f, Float.NaN, 1.0E-30f };
        final int count = 6000;
        StringBuilder expected = new StringBuilder("[");
        for (int i = 0; i < count; ++i) {
            if (i > 0) {
                expected.append(',');
            }
            expected.append(q(NumberOutput.toString(fvalues[i % fvalues.length], true)));
        }
        expected.append(']');

        assertEquals(expected.toString(), WriteTestHelper.writeBoth(NUMBERS_AS_STRINGS, gen -> {
            gen.writeStartArray();
            for (int i = 0; i < count; ++i) {
                gen.writeNumber(fvalues[i % fvalues.length]);
            }
            gen.writeEndArray();
        }));
    }

    @Test
    void testQuotedWithCustomQuoteChar() throws Exception
    {
        JsonFactory f = NUMBERS_AS_STRINGS.rebuild()
                .quoteChar('\'')
                .build();
        assertEquals("'1.5'", _write(f, 1.5));
        assertEquals("'2.5'", _write(f, 2.5f));
        assertEquals("'NaN'", _write(f, Double.NaN));
        assertEquals("'NaN'", _write(f, Float.NaN));
    }

    @Test
    void testQuotedRootValuesAndInObject() throws Exception
    {
        // Root-level values get the root value separator via _verifyValueWrite()
        assertEquals(a2q("'1.5' '2.5'"), WriteTestHelper.writeBoth(NUMBERS_AS_STRINGS, gen -> {
            gen.writeNumber(1.5);
            gen.writeNumber(2.5f);
        }));
        assertEquals(a2q("{'d':'1.5','f':'2.5'}"), WriteTestHelper.writeBoth(NUMBERS_AS_STRINGS, gen -> {
            gen.writeStartObject();
            gen.writeName("d");
            gen.writeNumber(1.5);
            gen.writeName("f");
            gen.writeNumber(2.5f);
            gen.writeEndObject();
        }));
    }

    // [core#1704]: PrettyPrinter writes indentation from within _verifyValueWrite(),
    // just before the quoted fast path checks for room
    @Test
    void testQuotedPrettyPrintedAcrossBufferBoundary() throws Exception
    {
        final double[] values = { -Double.MIN_NORMAL, 1.0, 0.1, Double.NaN, 1.0E-300 };
        final int count = 500;

        for (int indentLen = 1; indentLen <= 40; ++indentLen) {
            final String indent = " ".repeat(indentLen);
            ObjectWriteContext ctxt = WriteTestHelper.prettyContext(new DefaultPrettyPrinter()
                    .withArrayIndenter(new DefaultIndenter(indent, "\n")));
            String doc = WriteTestHelper.writeBoth(NUMBERS_AS_STRINGS, ctxt, gen -> {
                gen.writeStartArray();
                for (int i = 0; i < count; ++i) {
                    gen.writeNumber(values[i % values.length]);
                }
                gen.writeEndArray();
            });
            // Values are all on their own (indented) lines
            StringBuilder expected = new StringBuilder("[");
            for (int i = 0; i < count; ++i) {
                if (i > 0) {
                    expected.append(',');
                }
                expected.append('\n').append(indent)
                    .append(q(NumberOutput.toString(values[i % values.length], true)));
            }
            expected.append("\n]");
            assertEquals(expected.toString(), doc, "indentLen="+indentLen);
        }
    }

    // Escapes every digit; number text must never be escaped, regardless of
    // whether USE_FAST_DOUBLE_WRITER is enabled
    @SuppressWarnings("serial")
    static class DigitEscapes extends CharacterEscapes
    {
        private final int[] _asciiEscapes;

        public DigitEscapes() {
            _asciiEscapes = standardAsciiEscapesForJSON();
            for (int c = '0'; c <= '9'; ++c) {
                _asciiEscapes[c] = CharacterEscapes.ESCAPE_STANDARD;
            }
        }

        @Override
        public int[] getEscapeCodesForAscii() { return _asciiEscapes; }

        @Override
        public SerializableString getEscapeSequence(int ch) { return null; }
    }

    @Test
    void testQuotedNotEscapedRegardlessOfFastWriter() throws Exception
    {
        for (boolean useFast : new boolean[] { true, false }) {
            JsonFactory f = JsonFactory.builder()
                    .configure(StreamWriteFeature.USE_FAST_DOUBLE_WRITER, useFast)
                    .enable(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS)
                    .characterEscapes(new DigitEscapes())
                    .build();
            String desc = "useFast="+useFast;
            assertEquals(q("1.5"), _write(f, 1.5), desc);
            assertEquals(q("2.5"), _write(f, 2.5f), desc);
            // ... just like the pre-existing quoted-number paths
            assertEquals(q("1.5"), WriteTestHelper.writeBoth(f,
                    g -> g.writeNumber(new BigDecimal("1.5"))), desc);
        }
    }

    // Writes single value with both char- and byte-backed generators
    private String _write(JsonFactory f, double v) {
        return WriteTestHelper.writeBoth(f, g -> g.writeNumber(v));
    }

    private String _write(JsonFactory f, float v) {
        return WriteTestHelper.writeBoth(f, g -> g.writeNumber(v));
    }
}

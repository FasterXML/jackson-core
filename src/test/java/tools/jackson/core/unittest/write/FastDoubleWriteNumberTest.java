package tools.jackson.core.unittest.write;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonGenerator#writeNumber(double)} and
 * {@link JsonGenerator#writeNumber(float)} with
 * {@link StreamWriteFeature#USE_FAST_DOUBLE_WRITER} enabled
 * (for non-finite and quoted values see {@link FastDoubleQuotedWriteTest}).
 */
public class FastDoubleWriteNumberTest extends JacksonCoreTestBase
{
    private final static JsonFactory FAST_FACTORY = JsonFactory.builder()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .build();

    @Test
    void testDoubleValues() throws Exception
    {
        double[] values = {
            0.0, -0.0, 1.0, -1.0, 1.5, -1.5,
            0.25, -0.25, 123.456, -123.456,
            1.0E10, 1.0E-10, -1.0E10, -1.0E-10,
            Double.MAX_VALUE, Double.MIN_VALUE, Double.MIN_NORMAL
        };
        for (double v : values) {
            // Verify fast mode produces output that round-trips to the same value
            String output = WriteTestHelper.writeBoth(FAST_FACTORY, g -> g.writeNumber(v));
            assertEquals(v, Double.parseDouble(output), "round-trip failure for double " + v);
        }
    }

    @Test
    void testFloatValues() throws Exception
    {
        float[] values = {
            0.0f, -0.0f, 1.0f, -1.0f, 1.5f, -1.5f,
            0.25f, -0.25f, 123.456f, -123.456f,
            1.0E10f, 1.0E-10f, -1.0E10f, -1.0E-10f,
            Float.MAX_VALUE, Float.MIN_VALUE, Float.MIN_NORMAL
        };
        for (float v : values) {
            String output = WriteTestHelper.writeBoth(FAST_FACTORY, g -> g.writeNumber(v));
            assertEquals(v, Float.parseFloat(output), "round-trip failure for float " + v);
        }
    }

    @Test
    void testWriteInObject() throws Exception
    {
        assertEquals(a2q("{'value':1.5}"), WriteTestHelper.writeBoth(FAST_FACTORY, gen -> {
            gen.writeStartObject();
            gen.writeName("value");
            gen.writeNumber(1.5);
            gen.writeEndObject();
        }));
        assertEquals(a2q("{'value':1.5}"), WriteTestHelper.writeBoth(FAST_FACTORY, gen -> {
            gen.writeStartObject();
            gen.writeName("value");
            gen.writeNumber(1.5f);
            gen.writeEndObject();
        }));
    }

    @Test
    void testWriteInArray() throws Exception
    {
        assertEquals("[0.25,-0.25,17.07,1.5]", WriteTestHelper.writeBoth(FAST_FACTORY, gen -> {
            gen.writeStartArray();
            gen.writeNumber(0.25);
            gen.writeNumber(-0.25);
            gen.writeNumber(17.07);
            gen.writeNumber(1.5);
            gen.writeEndArray();
        }));
        assertEquals("[0.25,-0.25,17.07,1.5]", WriteTestHelper.writeBoth(FAST_FACTORY, gen -> {
            gen.writeStartArray();
            gen.writeNumber(0.25f);
            gen.writeNumber(-0.25f);
            gen.writeNumber(17.07f);
            gen.writeNumber(1.5f);
            gen.writeEndArray();
        }));
    }
}

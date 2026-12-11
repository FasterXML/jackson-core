package tools.jackson.core.unittest.write;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Basic testing for scalar-array write methods added in 2.8.
 */
class ArrayGenerationTest extends JacksonCoreTestBase
{
    // 17-Sep-2024, tatu: [core#223] change to surrogates, let's use old behavior
    //   for now for simpler testing
    private final static JsonFactory FACTORY = JsonFactory.builder()
            .disable(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8)
            .build();

    private final static JsonFactory FAST_DOUBLE_FACTORY = FACTORY.rebuild()
            .enable(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)
            .build();

    // Element count, then number of leading and trailing elements not to write;
    // first special cases of 0, 1 values, then some bigger data
    private final static int[][] SIZES = {
            { 0, 0, 0 }, { 0, 1, 1 }, { 1, 0, 0 }, { 1, 1, 1 },
            { 15, 0, 0 }, { 15, 2, 3 }, { 39, 0, 0 }, { 39, 4, 0 },
            { 271, 0, 0 }, { 271, 0, 4 }, { 5009, 0, 0 }, { 5009, 0, 1 }
    };

    @Test
    void intArray() throws Exception
    {
        for (int[] size : SIZES) {
            final int elements = size[0], pre = size[1];
            int[] values = new int[elements + pre + size[2]];
            for (int i = 0; i < elements; ++i) {
                values[pre + i] = i;
            }
            _verify(FACTORY, g -> g.writeArray(values, pre, elements), p -> {
                for (int i = 0; i < elements; ++i) {
                    if ((i & 1) == 0) { // alternate
                        _expectToken(p, JsonToken.VALUE_NUMBER_INT, i);
                        assertEquals(i, p.getIntValue());
                    } else {
                        assertEquals(i, p.nextIntValue(-1));
                    }
                }
            });
        }
    }

    @Test
    void longArray() throws Exception
    {
        for (int[] size : SIZES) {
            final int elements = size[0], pre = size[1];
            long[] values = new long[elements + pre + size[2]];
            for (int i = 0; i < elements; ++i) {
                values[pre + i] = i;
            }
            _verify(FACTORY, g -> g.writeArray(values, pre, elements), p -> {
                for (int i = 0; i < elements; ++i) {
                    if ((i & 1) == 0) { // alternate
                        _expectToken(p, JsonToken.VALUE_NUMBER_INT, i);
                        assertEquals(i, p.getLongValue());
                    } else {
                        assertEquals(i, p.nextLongValue(-1));
                    }
                }
            });
        }
    }

    // Both with default and fast double writer
    @Test
    void doubleArray() throws Exception
    {
        for (JsonFactory f : new JsonFactory[] { FACTORY, FAST_DOUBLE_FACTORY }) {
            for (int[] size : SIZES) {
                final int elements = size[0], pre = size[1];
                double[] values = new double[elements + pre + size[2]];
                for (int i = 0; i < elements; ++i) {
                    values[pre + i] = i;
                }
                _verify(f, g -> g.writeArray(values, pre, elements), p -> {
                    for (int i = 0; i < elements; ++i) {
                        _expectToken(p, JsonToken.VALUE_NUMBER_FLOAT, i);
                        assertEquals((double) i, p.getDoubleValue());
                    }
                });
            }
        }
    }

    @Test
    void stringArray() throws Exception
    {
        final Random random = new Random();
        for (int[] size : SIZES) {
            final int elements = size[0], pre = size[1];
            String[] values = new String[elements + pre + size[2]];
            for (int i = 0; i < elements; ++i) {
                byte[] content = new byte[16];
                random.nextBytes(content);
                values[pre + i] = new String(content, StandardCharsets.UTF_8);
            }
            _verify(FACTORY, g -> g.writeArray(values, pre, elements), p -> {
                for (int i = 0; i < elements; ++i) {
                    _expectToken(p, JsonToken.VALUE_STRING, i);
                    assertEquals(values[pre + i], p.getValueAsString());
                }
            });
        }
    }

    // Writes with both Writer- and OutputStream-backed generators, verifies
    // array contents using matching parser
    private void _verify(JsonFactory f, Consumer<JsonGenerator> writer,
            Consumer<JsonParser> elementVerifier) throws Exception
    {
        for (boolean useBytes : new boolean[] { false, true }) {
            String json = WriteTestHelper.write(f, useBytes, writer);
            try (JsonParser p = useBytes
                    ? f.createParser(ObjectReadContext.empty(), json.getBytes(StandardCharsets.UTF_8))
                    : f.createParser(ObjectReadContext.empty(), json)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                elementVerifier.accept(p);
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    private void _expectToken(JsonParser p, JsonToken expToken, int index)
    {
        JsonToken t = p.nextToken();
        if (t != expToken) {
            fail("Expected "+expToken+", got "+t+", element #"+index);
        }
    }
}

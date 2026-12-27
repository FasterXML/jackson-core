package tools.jackson.core.unittest.filter;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.JsonGeneratorDelegate;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [core#1952]: declared size must not be passed for Arrays, Objects being filtered
class GeneratorFiltering1952Test
    extends JacksonCoreTestBase
{
    // Drops property "b" and element #1; fully includes property "all"
    static class DropSomeFilter extends TokenFilter {
        @Override
        public TokenFilter includeProperty(String name) {
            if ("all".equals(name)) {
                return TokenFilter.INCLUDE_ALL;
            }
            return "b".equals(name) ? null : this;
        }

        @Override
        public TokenFilter includeElement(int index) {
            return (index == 1) ? null : this;
        }

        @Override
        protected boolean _includeScalar() { return true; }
    }

    // Records declared sizes that reach the underlying generator
    static class SizeRecorder extends JsonGeneratorDelegate {
        final List<Integer> sizes = new ArrayList<>();

        SizeRecorder(JsonGenerator g) { super(g); }

        @Override
        public JsonGenerator writeStartArray(Object forValue, int size) {
            sizes.add(size);
            return super.writeStartArray(forValue, size);
        }

        @Override
        public JsonGenerator writeStartObject(Object forValue, int size) {
            sizes.add(size);
            return super.writeStartObject(forValue, size);
        }
    }

    @Test
    void filteredObjectSizeNotPassed() throws Exception
    {
        _verify("{'a':1}", List.of(), gen -> {
            gen.writeStartObject(null, 2);
            gen.writeNumberProperty("a", 1);
            gen.writeNumberProperty("b", 2);
            gen.writeEndObject();
        });
    }

    @Test
    void filteredArraySizeNotPassed() throws Exception
    {
        _verify("[1,3]", List.of(), gen -> {
            gen.writeStartArray(null, 3);
            gen.writeNumber(1);
            gen.writeNumber(2);
            gen.writeNumber(3);
            gen.writeEndArray();
        });
        _verify("[1,3]", List.of(),
                gen -> gen.writeArray(new int[] { 1, 2, 3 }, 0, 3));
    }

    // Nothing within gets filtered so size is valid, should be retained
    @Test
    void fullyIncludedSizePassed() throws Exception
    {
        _verify("{'all':{'b':[1,2]}}", List.of(1, 2), gen -> {
            gen.writeStartObject(null, 1);
            gen.writeName("all");
            gen.writeStartObject(null, 1);
            gen.writeName("b");
            gen.writeStartArray(null, 2);
            gen.writeNumber(1);
            gen.writeNumber(2);
            gen.writeEndArray();
            gen.writeEndObject();
            gen.writeEndObject();
        });
    }

    private void _verify(String expJson, List<Integer> expSizes,
            Consumer<JsonGenerator> body) throws Exception
    {
        StringWriter w = new StringWriter();
        SizeRecorder recorder = new SizeRecorder(
                newStreamFactory().createGenerator(ObjectWriteContext.empty(), w));
        try (JsonGenerator gen = new FilteringGeneratorDelegate(recorder,
                new DropSomeFilter(), Inclusion.INCLUDE_NON_NULL, true)) {
            body.accept(gen);
        }
        assertEquals(a2q(expJson), w.toString());
        assertEquals(expSizes, recorder.sizes);
    }
}

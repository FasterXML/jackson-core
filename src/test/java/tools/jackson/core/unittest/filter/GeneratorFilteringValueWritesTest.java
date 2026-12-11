package tools.jackson.core.unittest.filter;

import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.JsonGeneratorDelegate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests to ensure that no value write method of {@link FilteringGeneratorDelegate}
 * skips filtering, and that all value writes advance the array element index.
 */
class GeneratorFilteringValueWritesTest
    extends JacksonCoreTestBase
{
    static class DenyAllFilter extends TokenFilter {
        @Override
        public TokenFilter includeElement(int index) { return null; }
        @Override
        public TokenFilter includeProperty(String name) { return null; }
        @Override
        protected boolean _includeScalar() { return false; }
    }

    // Includes only root value at specified index
    static class RootIndexFilter extends TokenFilter {
        private final int _index;

        RootIndexFilter(int index) { _index = index; }

        @Override
        public TokenFilter includeRootValue(int index) {
            return (index == _index) ? TokenFilter.INCLUDE_ALL : null;
        }
    }

    private final static byte[] SECRET = utf8Bytes("secret");

    @Test
    void embeddedObjectFiltered() throws Exception
    {
        Consumer<JsonGenerator> body = gen -> {
            gen.writeStartArray();
            gen.writeString("a");
            gen.writeEmbeddedObject(SECRET);
            gen.writeEndArray();
        };
        assertEquals("", _write(new DenyAllFilter(), body));
        // but included if filter allows
        assertEquals(q("c2VjcmV0"), _write(new JsonPointerBasedFilter("/1"), body));
    }

    @Test
    void rawValueAdvancesIndex() throws Exception
    {
        assertEquals(q("b"), _write(new JsonPointerBasedFilter("/2"), gen -> {
            gen.writeStartArray();
            gen.writeRawValue(q("raw"));
            gen.writeString("a");
            gen.writeString("b");
            gen.writeString("c");
            gen.writeEndArray();
        }));
        assertEquals(q("raw"), _write(new JsonPointerBasedFilter("/0"), gen -> {
            gen.writeStartArray();
            gen.writeRawValue(q("raw"));
            gen.writeString("a");
            gen.writeEndArray();
        }));
    }

    @Test
    void binaryAdvancesIndex() throws Exception
    {
        assertEquals(q("a"), _write(new JsonPointerBasedFilter("/2"), gen -> {
            gen.writeStartArray();
            gen.writeBinary(SECRET);
            gen.writeBinary(new ByteArrayInputStream(SECRET), SECRET.length);
            gen.writeString("a");
            gen.writeString("b");
            gen.writeEndArray();
        }));
        assertEquals(q("c2VjcmV0"), _write(new JsonPointerBasedFilter("/1"), gen -> {
            gen.writeStartArray();
            gen.writeString("a");
            gen.writeBinary(SECRET);
            gen.writeString("b");
            gen.writeEndArray();
        }));
    }

    // [core#1867]: methods JsonGeneratorDelegate now forwards as-is must still be filtered
    @Test
    void forwardedValueWritesFiltered() throws Exception
    {
        assertEquals(q("a"), _write(new JsonPointerBasedFilter("/4"), gen -> {
            gen.writeStartArray();
            gen.writeRawValue(new SerializedString("true"));
            gen.writeBinary(SECRET, 0, 3);
            gen.writeBinary(SECRET);
            assertEquals(-1, gen.writeBinary(new ByteArrayInputStream(SECRET), SECRET.length));
            gen.writeString("a");
            gen.writeEndArray();
        }));
        assertEquals("true", _write(new JsonPointerBasedFilter("/1"), gen -> {
            gen.writeStartArray();
            gen.writeString("a");
            gen.writeRawValue(new SerializedString("true"));
            gen.writeEndArray();
        }));
        assertEquals(q("c2Vj"), _write(new JsonPointerBasedFilter("/1"), gen -> {
            gen.writeStartArray();
            gen.writeString("a");
            gen.writeBinary(SECRET, 0, 3);
            gen.writeEndArray();
        }));
    }

    // Object property path: raw/binary/embedded values filtered by property name
    @Test
    void objectPropertyValuesFiltered() throws Exception
    {
        for (String prop : new String[] { "raw", "bin", "emb" }) {
            String act = _write(new JsonPointerBasedFilter("/"+prop), Inclusion.INCLUDE_ALL_AND_PATH, false, gen -> {
                gen.writeStartObject();
                gen.writeName("raw");
                gen.writeRawValue("123");
                gen.writeName("bin");
                gen.writeBinary(SECRET);
                gen.writeName("emb");
                gen.writeEmbeddedObject(SECRET);
                gen.writeName("str");
                gen.writeString("a");
                gen.writeEndObject();
            });
            String exp = "raw".equals(prop) ? "{'raw':123}" : "{'"+prop+"':'c2VjcmV0'}";
            assertEquals(a2q(exp), act);
        }
    }

    // Root-level raw/binary/embedded values must advance root value index too
    @Test
    void rootValuesAdvanceIndex() throws Exception
    {
        assertEquals(q("a"), _write(new RootIndexFilter(3), gen -> {
            gen.writeRawValue(q("raw"));
            gen.writeBinary(SECRET);
            gen.writeEmbeddedObject(SECRET);
            gen.writeString("a");
            gen.writeString("b");
        }));
        assertEquals(q("c2VjcmV0"), _write(new RootIndexFilter(1), gen -> {
            gen.writeString("a");
            gen.writeBinary(SECRET);
            gen.writeString("b");
        }));
    }

    @Test
    void typedArraysFiltered() throws Exception
    {
        assertEquals("", _write(new DenyAllFilter(), gen -> {
            gen.writeStartArray();
            gen.writeArray(new int[] { 1, 2 }, 0, 2);
            gen.writeArray(new long[] { 3L }, 0, 1);
            gen.writeArray(new double[] { 0.5 }, 0, 1);
            gen.writeArray(new String[] { "x" }, 0, 1);
            gen.writeEndArray();
        }));
        assertEquals("2", _write(new JsonPointerBasedFilter("/a/1"), gen -> {
            gen.writeStartObject();
            gen.writeName("a");
            gen.writeArray(new int[] { 1, 2, 3 }, 0, 3);
            gen.writeName("b");
            gen.writeArray(new String[] { "x", "y" }, 0, 2);
            gen.writeEndObject();
        }));
    }

    // Fully included typed arrays should be passed to delegate as-is
    @Test
    void typedArraysFullyIncluded() throws Exception
    {
        StringWriter w = new StringWriter();
        ArrayWriteCounter counter = new ArrayWriteCounter(createGenerator(w));
        try (JsonGenerator gen = new FilteringGeneratorDelegate(counter,
                new JsonPointerBasedFilter("/a"), Inclusion.ONLY_INCLUDE_ALL, true)) {
            gen.writeStartObject();
            gen.writeName("a");
            gen.writeStartArray();
            gen.writeArray(new int[] { 1, 2, 3 }, 0, 3);
            gen.writeArray(new long[] { 4L }, 0, 1);
            gen.writeArray(new double[] { 0.5 }, 0, 1);
            gen.writeArray(new String[] { "x", "y" }, 1, 1);
            gen.writeEndArray();
            gen.writeName("b");
            gen.writeArray(new int[] { 7 }, 0, 1);
            gen.writeEndObject();
        }
        assertEquals(a2q("[[1,2,3],[4],[0.5],['y']]"), w.toString());
        assertEquals(4, counter.arrayWrites);
    }

    static class ArrayWriteCounter extends JsonGeneratorDelegate {
        int arrayWrites;

        ArrayWriteCounter(JsonGenerator d) { super(d, false); }

        @Override
        public JsonGenerator writeArray(int[] array, int offset, int length) {
            ++arrayWrites;
            return super.writeArray(array, offset, length);
        }

        @Override
        public JsonGenerator writeArray(long[] array, int offset, int length) {
            ++arrayWrites;
            return super.writeArray(array, offset, length);
        }

        @Override
        public JsonGenerator writeArray(double[] array, int offset, int length) {
            ++arrayWrites;
            return super.writeArray(array, offset, length);
        }

        @Override
        public JsonGenerator writeArray(String[] array, int offset, int length) {
            ++arrayWrites;
            return super.writeArray(array, offset, length);
        }
    }

    // Guard against future additions to JsonGeneratorDelegate that pass writes
    // straight through to the underlying generator
    @Test
    void allWriteMethodsOverridden() throws Exception
    {
        // Handled locally by JsonGeneratorDelegate (via "this") since
        // FilteringGeneratorDelegate disables "delegateCopyMethods"
        final Set<String> handledLocally = new HashSet<>(Arrays.asList(
                "writeObject", "writePOJO", "writeTree",
                "copyCurrentEvent", "copyCurrentStructure",
                "copyCurrentEventExact", "copyCurrentStructureExact"));
        List<String> missing = new ArrayList<>();
        for (Method m : JsonGeneratorDelegate.class.getDeclaredMethods()) {
            final String name = m.getName();
            if (!Modifier.isPublic(m.getModifiers())
                    || !(name.startsWith("write") || name.startsWith("copy"))
                    || handledLocally.contains(name)) {
                continue;
            }
            try {
                FilteringGeneratorDelegate.class.getDeclaredMethod(name, m.getParameterTypes());
            } catch (NoSuchMethodException e) {
                missing.add(m.toString());
            }
        }
        assertEquals(new ArrayList<String>(), missing);
    }

    private String _write(TokenFilter f, Consumer<JsonGenerator> body) throws Exception {
        return _write(f, Inclusion.ONLY_INCLUDE_ALL, true, body);
    }

    private String _write(TokenFilter f, Inclusion inclusion, boolean multipleMatches,
            Consumer<JsonGenerator> body) throws Exception
    {
        StringWriter w = new StringWriter();
        try (JsonGenerator gen = new FilteringGeneratorDelegate(createGenerator(w),
                f, inclusion, multipleMatches)) {
            body.accept(gen);
        }
        return w.toString();
    }
}

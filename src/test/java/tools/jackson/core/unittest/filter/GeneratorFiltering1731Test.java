package tools.jackson.core.unittest.filter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [core#1731]
class GeneratorFiltering1731Test
    extends JacksonCoreTestBase
{
    /**
     * Drops the string {@code drop}. Raw values stay included, which is how
     * UTF-8 string writes currently bypass {@code includeString}.
     */
    static class DropStringFilter extends TokenFilter {
        @Override
        public boolean includeString(String value) {
            return !"drop".equals(value);
        }
    }

    /**
     * Strings are included; raw values are not.
     */
    static class StringsNotRawFilter extends TokenFilter {
        @Override
        public boolean includeRawValue() {
            return false;
        }
    }

    /**
     * Includes only an exact string. Raw values are excluded so a raw-value
     * check cannot accidentally accept the UTF-8 write.
     */
    static class ExactStringFilter extends TokenFilter {
        private final String accepted;

        ExactStringFilter(String accepted) {
            this.accepted = accepted;
        }

        @Override
        public boolean includeString(String value) {
            return accepted.equals(value);
        }

        @Override
        public boolean includeRawValue() {
            return false;
        }
    }

    @Test
    void utf8StringWritesUseStringFilter() throws Exception
    {
        assertEquals(a2q("{'plain':'keep','utf8keep':'keep'}"), _write(new DropStringFilter(), g -> {
            g.writeStartObject();
            g.writeName("plain");
            g.writeString("keep");
            g.writeName("utf8drop");
            _utf8(g, "drop");
            g.writeName("rawdrop");
            _rawUtf8(g, "drop");
            g.writeName("utf8keep");
            byte[] padded = utf8Bytes("xxkeep");
            g.writeUTF8String(padded, 2, 4);
            g.writeEndObject();
        }));
    }

    @Test
    void utf8StringWritesAreNotRawValues() throws Exception
    {
        assertEquals(a2q("{'utf8':'yes','rawutf8':'yes2'}"), _write(new StringsNotRawFilter(), g -> {
            g.writeStartObject();
            g.writeName("raw");
            g.writeRaw("1");
            g.writeName("utf8");
            _utf8(g, "yes");
            g.writeName("rawutf8");
            _rawUtf8(g, "yes2");
            g.writeEndObject();
        }));
    }

    @Test
    void utf8StringFilterDecodesTheWrittenSlice() throws Exception
    {
        assertEquals(a2q("['héllo']"), _write(new ExactStringFilter("héllo"), g -> {
            // Surrounding bytes would not match; only the slice is the value.
            byte[] padded = utf8Bytes("xxhélloyy");
            g.writeStartArray();
            g.writeUTF8String(padded, 2, padded.length - 4);
            // includeString sees the escaped text as-is (a\"b with the backslash),
            // not héllo, so it stays excluded.
            _rawUtf8(g, a2q("a\\'b"));
            g.writeEndArray();
        }));
    }

    @Test
    void utf8StringWritesRespectPropertyFilter() throws Exception
    {
        TokenFilter keepOnly = new TokenFilter() {
            @Override
            public TokenFilter includeProperty(String name) {
                return "keep".equals(name) ? TokenFilter.INCLUDE_ALL : null;
            }
        };
        assertEquals(a2q("{'keep':'yes'}"), _write(keepOnly, g -> {
            g.writeStartObject();
            g.writeName("drop");
            _utf8(g, "no");
            g.writeName("keep");
            _rawUtf8(g, "yes");
            g.writeEndObject();
        }));
    }

    @Test
    void utf8StringWritesInArrayAdvanceIndex() throws Exception
    {
        // ONLY_INCLUDE_ALL: matched value only, without parent path
        assertEquals(a2q("'b'"), _write(new JsonPointerBasedFilter("/1"), Inclusion.ONLY_INCLUDE_ALL, false, g -> {
            g.writeStartArray();
            _utf8(g, "a");
            _rawUtf8(g, "b");
            _utf8(g, "c");
            g.writeEndArray();
        }));
    }

    @Test
    void utf8StringWritesAllRejected() throws Exception
    {
        assertEquals("", _write(new ExactStringFilter("none"), g -> {
            g.writeStartObject();
            g.writeName("a");
            _utf8(g, "x");
            g.writeName("b");
            _rawUtf8(g, "x");
            g.writeEndObject();
            g.writeStartArray();
            _utf8(g, "x");
            g.writeEndArray();
        }));
    }

    private static String _write(TokenFilter filter, Consumer<JsonGenerator> body) throws Exception {
        return _write(filter, Inclusion.INCLUDE_ALL_AND_PATH, true, body);
    }

    private static String _write(TokenFilter filter, Inclusion inclusion, boolean multipleMatches,
            Consumer<JsonGenerator> body) throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = new FilteringGeneratorDelegate(createGenerator(out),
                filter, inclusion, multipleMatches)) {
            body.accept(g);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static void _utf8(JsonGenerator g, String text) {
        byte[] b = utf8Bytes(text);
        g.writeUTF8String(b, 0, b.length);
    }

    private static void _rawUtf8(JsonGenerator g, String text) {
        byte[] b = utf8Bytes(text);
        g.writeRawUTF8String(b, 0, b.length);
    }
}

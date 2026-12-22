package tools.jackson.core.unittest.json;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.PrettyPrinter;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.CharTypes;
import tools.jackson.core.io.CharacterEscapes;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.util.MinimalPrettyPrinter;

import static org.junit.jupiter.api.Assertions.*;

// For [core#549], ability to use alternate quote characters;
// also [core#1827]: Custom CharacterEscapes must not drop escaping of quote char
// (or forward slash, if ESCAPE_FORWARD_SLASHES enabled)
class CustomQuoteCharTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    @SuppressWarnings("serial")
    static class HtmlEscapes extends CharacterEscapes
    {
        private final int[] _asciiEscapes;

        HtmlEscapes() {
            _asciiEscapes = standardAsciiEscapesForJSON();
            _asciiEscapes['<'] = CharacterEscapes.ESCAPE_STANDARD;
        }

        @Override
        public int[] getEscapeCodesForAscii() {
            return _asciiEscapes;
        }

        @Override
        public SerializableString getEscapeSequence(int ch) {
            return null;
        }
    }

    private final static JsonFactory APOS_F = JsonFactory.builder()
            .quoteChar('\'')
            .build();

    // Only ASCII range supported as of 2.10
    @Test
    void invalidQuote() throws Exception
    {
        try {
            streamFactoryBuilder()
                .quoteChar('\u00A0');
            fail("Should not allow quote character outside ASCII range");
        } catch (IllegalArgumentException e) {
            verifyException(e, "Can only use Unicode characters up to 0x7F");
        }
    }

    @Test
    void basicApos() throws Exception
    {
        _verifyAllOutputs(APOS_F, "{'question':'answer'}",
                g -> _writeObject(g, "question", "answer"));
        _verifyAllOutputs(APOS_F, "['hello world']",
                g -> _writeArray(g, "hello world"));
    }

    @Test
    void aposQuoting() throws Exception
    {
        // should escape apostrophes but not quotes?
        _verifyAllOutputs(APOS_F, "{'key':'It\\'s \\\"fun\\\"'}",
                g -> _writeObject(g, "key", "It's \"fun\""));
        _verifyAllOutputs(APOS_F, "['It\\'s a sin']",
                g -> _writeArray(g, "It's a sin"));
    }

    // SerializableString names/values must also escape the custom quote char
    @Test
    void aposQuotingWithSerializableString() throws Exception
    {
        final ObjectWriteContext ppCtxt = new ObjectWriteContext.Base() {
            @Override
            public PrettyPrinter getPrettyPrinter() { return new MinimalPrettyPrinter(); }
        };
        for (ObjectWriteContext ctxt : new ObjectWriteContext[] { ObjectWriteContext.empty(), ppCtxt }) {
            _verifyAllOutputs(APOS_F, ctxt, "{'it\\'s':'x\\', \\'admin\\': \\'true'}",
                    g -> _writeSerializableObject(g, "it's", "x', 'admin': 'true"));
        }
    }

    // Same with unquoted property names: escaping must match the String overloads
    @Test
    void aposQuotingWithSerializableStringUnquotedNames() throws Exception
    {
        final JsonFactory f = streamFactoryBuilder()
                .quoteChar('\'')
                .disable(JsonWriteFeature.QUOTE_PROPERTY_NAMES)
                .build();
        final String EXP = "{it\\'s:'x\\', \\'admin\\': \\'true'}";

        _verifyAllOutputs(f, EXP,
                g -> _writeSerializableObject(g, "it's", "x', 'admin': 'true"));
        // and verify String overloads produce identical output
        _verifyAllOutputs(f, EXP, g -> {
            g.writeStartObject();
            g.writeName("it's");
            g.writeString("x', 'admin': 'true");
            g.writeEndObject();
        });
    }

    /*
    /**********************************************************
    /* Tests for [core#1827]: custom CharacterEscapes
    /**********************************************************
     */

    @Test
    void aposQuotingWithCustomEscapes() throws Exception
    {
        final JsonFactory f = streamFactoryBuilder()
                .quoteChar('\'')
                .characterEscapes(new HtmlEscapes())
                .build();
        _verifyAllOutputs(f, "{'it\\'s':'x\\', \\'admin\\': \\'true'}",
                g -> _writeObject(g, "it's", "x', 'admin': 'true"));
    }

    // Quote chars without "natural" escape get standard escape
    @Test
    void backtickQuotingWithCustomEscapes() throws Exception
    {
        final JsonFactory f = streamFactoryBuilder()
                .quoteChar('`')
                .characterEscapes(new HtmlEscapes())
                .build();
        _verifyAllOutputs(f, "{`a\\u0060b`:`x\\u0060y`}",
                g -> _writeObject(g, "a`b", "x`y"));
    }

    @Test
    void forwardSlashWithCustomEscapes() throws Exception
    {
        for (boolean escapeSlash : new boolean[] { true, false }) {
            final JsonFactory f = streamFactoryBuilder()
                    .configure(JsonWriteFeature.ESCAPE_FORWARD_SLASHES, escapeSlash)
                    .characterEscapes(new HtmlEscapes())
                    .build();
            _verifyAllOutputs(f, escapeSlash
                    ? "{\"url\":\"http:\\/\\/example.com\"}"
                    : "{\"url\":\"http://example.com\"}",
                    g -> _writeObject(g, "url", "http://example.com"));
        }
    }

    // Derived escape table is only copied if needed, and then cached
    @Test
    void derivedEscapesCached()
    {
        final CharacterEscapes esc = new HtmlEscapes();
        final int[] base = esc.getEscapeCodesForAscii();

        // No custom escapes: standard tables
        assertSame(CharTypes.get7BitOutputEscapes('"', true),
                CharTypes.get7BitOutputEscapes(null, '"', true));

        // Already escapes '"', no slash: no copy needed
        assertSame(base, CharTypes.get7BitOutputEscapes(esc, '"', false));

        // Slash escaping needed: copy, then reused
        int[] withSlash = CharTypes.get7BitOutputEscapes(esc, '"', true);
        assertNotSame(base, withSlash);
        assertEquals('/', withSlash['/']);
        assertEquals(0, base['/']);
        assertSame(withSlash, CharTypes.get7BitOutputEscapes(esc, '"', true));

        // Different settings: new table
        int[] apos = CharTypes.get7BitOutputEscapes(esc, '\'', false);
        assertNotSame(withSlash, apos);
        assertEquals('\'', apos['\'']);
        assertEquals(0, apos['/']);
        assertSame(apos, CharTypes.get7BitOutputEscapes(esc, '\'', false));
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _verifyAllOutputs(JsonFactory f, String exp, Consumer<JsonGenerator> writes)
    {
        _verifyAllOutputs(f, ObjectWriteContext.empty(), exp, writes);
    }

    // Verify output via Writer, OutputStream and DataOutput backed generators
    private void _verifyAllOutputs(JsonFactory f, ObjectWriteContext ctxt, String exp,
            Consumer<JsonGenerator> writes)
    {
        StringWriter w = new StringWriter();
        try (JsonGenerator g = f.createGenerator(ctxt, w)) {
            writes.accept(g);
        }
        assertEquals(exp, w.toString());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = f.createGenerator(ctxt, out)) {
            writes.accept(g);
        }
        assertEquals(exp, out.toString(StandardCharsets.UTF_8));

        out = new ByteArrayOutputStream();
        try (JsonGenerator g = f.createGenerator(ctxt, (DataOutput) new DataOutputStream(out))) {
            writes.accept(g);
        }
        assertEquals(exp, out.toString(StandardCharsets.UTF_8));
    }

    private void _writeSerializableObject(JsonGenerator g, String key, String value) {
        g.writeStartObject();
        g.writeName(new SerializedString(key));
        g.writeString(new SerializedString(value));
        g.writeEndObject();
    }

    private void _writeObject(JsonGenerator g, String key, String value) {
        g.writeStartObject();
        g.writeStringProperty(key, value);
        g.writeEndObject();
    }

    private void _writeArray(JsonGenerator g, String value) {
        g.writeStartArray();
        g.writeString(value);
        g.writeEndArray();
    }
}

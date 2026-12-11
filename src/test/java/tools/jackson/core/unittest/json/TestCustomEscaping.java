package tools.jackson.core.unittest.json;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.io.CharacterEscapes;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.util.JsonpCharacterEscapes;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestCustomEscaping extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    final static int TWO_BYTE_ESCAPED = 0x111;
    final static int THREE_BYTE_ESCAPED = 0x1111;

    final static SerializedString TWO_BYTE_ESCAPED_STRING = new SerializedString("&111;");
    final static SerializedString THREE_BYTE_ESCAPED_STRING = new SerializedString("&1111;");

    /*
    /********************************************************
    /* Helper types
    /********************************************************
     */

    /**
     * Trivial simple custom escape definition set.
     */
    @SuppressWarnings("serial")
    static class MyEscapes extends CharacterEscapes
    {
        private final int[] _asciiEscapes;
        private final SerializedString _customRepl;

        public MyEscapes(String custom) {
            _customRepl = new SerializedString(custom);
            _asciiEscapes = standardAsciiEscapesForJSON();
            _asciiEscapes['a'] = 'A'; // to basically give us "\A"
            _asciiEscapes['b'] = CharacterEscapes.ESCAPE_STANDARD; // to force standard 6-char escape
            _asciiEscapes['d'] = CharacterEscapes.ESCAPE_CUSTOM;
        }

        @Override
        public int[] getEscapeCodesForAscii() {
            return _asciiEscapes;
        }

        @Override
        public SerializableString getEscapeSequence(int ch)
        {
            if (ch == 'd') {
                return _customRepl;
            }
            if (ch == TWO_BYTE_ESCAPED) {
                return TWO_BYTE_ESCAPED_STRING;
            }
            if (ch == THREE_BYTE_ESCAPED) {
                return THREE_BYTE_ESCAPED_STRING;
            }
            return null;
        }
    }

    // [core#1668]: zero-length custom escape
    @SuppressWarnings("serial")
    static class ZeroLengthNulEscape extends CharacterEscapes
    {
        private final static SerializableString EMPTY = new SerializedString("");

        private final int[] _asciiEscapes;

        public ZeroLengthNulEscape() {
            _asciiEscapes = standardAsciiEscapesForJSON();
            _asciiEscapes[0] = CharacterEscapes.ESCAPE_CUSTOM;
        }

        @Override
        public int[] getEscapeCodesForAscii() { return _asciiEscapes; }

        @Override
        public SerializableString getEscapeSequence(int ch) {
            return (ch == 0) ? EMPTY : null;
        }
    }

    private final static boolean[] BOOLEANS = new boolean[] { false, true };

    private final static JsonFactory ESCAPE_NON_ASCII_F = JsonFactory.builder()
            .enable(JsonWriteFeature.ESCAPE_NON_ASCII)
            .build();

    /*
    /********************************************************
    /* Unit tests
    /********************************************************
     */

    /**
     * Test to ensure that it is possible to force escaping
     * of non-ASCII characters.
     * Related to [JACKSON-102]
     */
    @Test
    void aboveAsciiEscape() throws Exception
    {
        final String VALUE = "chars: [\u00A0]-[\u1234]";
        final String KEY = "fun:\u0088:\u3456";

        for (boolean useStream : BOOLEANS) {
            for (boolean stringAsChars : BOOLEANS) {
                // First: output normally; should not add escaping
                assertEquals("["+q(VALUE)+"]", _generate(JSON_FACTORY, useStream, g -> {
                    g.writeStartArray();
                    _writeString(g, VALUE, stringAsChars);
                    g.writeEndArray();
                }));

                // And then with forced ASCII; first, values
                assertEquals("["+q("chars: [\\u00A0]-[\\u1234]\\\\")+"]",
                        _generate(ESCAPE_NON_ASCII_F, useStream, g -> {
                    g.writeStartArray();
                    _writeString(g, VALUE+"\\", stringAsChars);
                    g.writeEndArray();
                }));

                // and then keys
                assertEquals("{"+q("fun:\\u0088:\\u3456\\\\")+":true}",
                        _generate(ESCAPE_NON_ASCII_F, useStream, g -> {
                    g.writeStartObject();
                    g.writeName(KEY+"\\");
                    g.writeBoolean(true);
                    g.writeEndObject();
                }));
            }
        }
    }

    // // // Tests for [JACKSON-106]

    @Test
    void escapeCustom() throws Exception
    {
        // short and longer (above 6 characters) replacements
        for (String customRepl : new String[] { "[x]", "[abcde]", "[12345]",
                "[xxyyzz4321]", "[zzyyxx1234]", "[abcdefghiz]", "[123456789ABCDEF]" }) {
            final JsonFactory f = JsonFactory.builder()
                    .characterEscapes(new MyEscapes(customRepl))
                    .build();
            final String STR_IN = "[abcd-"+((char) TWO_BYTE_ESCAPED)+"-"+((char) THREE_BYTE_ESCAPED)+"]";
            final String STR_OUT = "[\\A\\u0062c"+customRepl+"-"+TWO_BYTE_ESCAPED_STRING+"-"+THREE_BYTE_ESCAPED_STRING+"]";
            for (boolean useStream : BOOLEANS) {
                for (boolean stringAsChars : BOOLEANS) {
                    assertEquals("{"+q(STR_OUT)+":"+q(STR_OUT)+"}", _generate(f, useStream, g -> {
                        g.writeStartObject();
                        g.writeName(STR_IN);
                        _writeString(g, STR_IN, stringAsChars);
                        g.writeEndObject();
                    }));
                }
            }
        }
    }

    @Test
    void jsonpEscapes() throws Exception
    {
        final JsonFactory f = JsonFactory.builder()
                .characterEscapes(JsonpCharacterEscapes.instance())
                .build();
        final String VALUE_TEMPLATE = "String with JS 'linefeeds': %s and %s...";
        final String INPUT_VALUE = String.format(VALUE_TEMPLATE, "\u2028", "\u2029");
        final String EXP = String.format("[%s]",
                q(String.format(VALUE_TEMPLATE, "\\u2028", "\\u2029")));

        for (boolean useStream : BOOLEANS) {
            for (boolean stringAsChars : BOOLEANS) {
                assertEquals(EXP, _generate(f, useStream, g -> {
                    g.writeStartArray();
                    _writeString(g, INPUT_VALUE, stringAsChars);
                    g.writeEndArray();
                }));
            }
        }
    }

    // [core#1668]: zero-length custom escape ending exactly at output buffer boundary.
    // Escaped char is last of the String, and at various offsets straddling
    // the output buffer boundary (4000 chars for Writer-backed, 8000 bytes for byte-backed)
    @Test
    void zeroLengthEscapeAtBufferBoundary() throws Exception
    {
        final JsonFactory f = JsonFactory.builder()
                .characterEscapes(new ZeroLengthNulEscape())
                .build();
        for (boolean useStream : BOOLEANS) {
            final int boundary = useStream ? 8000 : 4000;
            for (int pad = boundary - 100; pad <= boundary + 100; ++pad) {
                final String padding = "x".repeat(pad);
                String json = _generate(f, useStream, g -> {
                    g.writeStartArray();
                    g.writeString(padding);
                    g.writeString("abc\0"); // last char is the custom-escaped one
                    g.writeEndArray();
                });
                assertEquals("[\"" + padding + "\",\"abc\"]", json, "Failure with pad="+pad);
            }
        }
    }

    /*
    /********************************************************
    /* Helper methods
    /********************************************************
     */

    private static String _generate(JsonFactory f, boolean useStream,
            Consumer<JsonGenerator> writes)
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JsonGenerator g = useStream
                ? f.createGenerator(ObjectWriteContext.empty(), bytes, JsonEncoding.UTF8)
                : f.createGenerator(ObjectWriteContext.empty(),
                        new OutputStreamWriter(bytes, StandardCharsets.UTF_8))) {
            writes.accept(g);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static void _writeString(JsonGenerator g, String str, boolean stringAsChars)
    {
        if (stringAsChars) {
            g.writeString(str);
        } else {
            char[] ch = str.toCharArray();
            g.writeString(ch, 0, ch.length);
        }
    }
}

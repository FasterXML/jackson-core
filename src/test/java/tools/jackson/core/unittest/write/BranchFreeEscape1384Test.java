package tools.jackson.core.unittest.write;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.CharTypes;
import tools.jackson.core.io.CharacterEscapes;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.json.UTF8JsonGenerator;
import tools.jackson.core.util.JsonpCharacterEscapes;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// [core#1384]: exercise the packed default-escape table path, including exact
// output-buffer margins and all non-default escape configurations.
class BranchFreeEscape1384Test extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    @SuppressWarnings("serial")
    static class CustomEscapes extends CharacterEscapes
    {
        private final int[] _asciiEscapes = standardAsciiEscapesForJSON();

        CustomEscapes() {
            _asciiEscapes['a'] = 'A';
            _asciiEscapes['b'] = CharacterEscapes.ESCAPE_STANDARD;
            _asciiEscapes['d'] = CharacterEscapes.ESCAPE_CUSTOM;
        }

        @Override
        public int[] getEscapeCodesForAscii() { return _asciiEscapes; }

        @Override
        public SerializableString getEscapeSequence(int ch) {
            if (ch == 'd') {
                return new SerializedString("<d>");
            }
            if (ch == 0x20AC) {
                return new SerializedString("<euro>");
            }
            return null;
        }
    }

    // Returns the shared default table itself: must still be treated as custom
    // escapes (not as the default configuration).
    @SuppressWarnings("serial")
    static class SharedDefaultTableEscapes extends CharacterEscapes
    {
        @Override
        public int[] getEscapeCodesForAscii() { return CharTypes.get7BitOutputEscapes(); }

        @Override
        public SerializableString getEscapeSequence(int ch) {
            if (ch == 0x20AC) {
                return new SerializedString("<euro>");
            }
            return null;
        }
    }

    private final static JsonFactory[] CONFIG_FACTORIES = {
            new JsonFactory(),
            JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build(),
            JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build(),
            JsonFactory.builder().quoteChar('\'').build(),
            JsonFactory.builder().quoteChar('\'').enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build(),
            JsonFactory.builder().highestNonEscapedChar(0xFF).build(),
            JsonFactory.builder().characterEscapes(JsonpCharacterEscapes.instance()).build(),
            JsonFactory.builder().characterEscapes(new CustomEscapes()).build(),
            JsonFactory.builder().characterEscapes(new SharedDefaultTableEscapes()).build(),
            JsonFactory.builder().characterEscapes(new CustomEscapes())
                    .quoteChar('\'').enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build()
    };

    private final static String[] BOUNDARY_VALUES = {
            // ordinary ASCII
            "a", "ab", "abc", "abcdef",
            // 2-byte escapes (quote, backslash, short control escapes)
            "\"", "\\", "\n", "\r", "\t", "\b", "\f",
            "\"a", "a\"", "\"\\\n\r\t\b\fa\"",
            // 6-byte generic control escapes
            "\u0000", "\u0001", "\u001F", "\u0001a", "a\u0001", "\u0001\u0002a",
            // non-ASCII 2-, 3- and 4-byte UTF-8
            "\u00E9", "\u20AC", "\uD83D\uDE00", "\u4E2D\u6587",
            // dense mix
            "\"a\\b\nc\u0001d\u0002e\u20ACf\uD83D\uDE00g",
            // larger than the custom buffer (full flush)
            "aaaaaaaaaa\"bbbbbbbbbb\\cccccccccc\ndddddddddd\u0001eeeeeeeeee"
    };

    @Test
    void all7BitAndMultibyteCharsMatchWriter() {
        // every ASCII / Latin-1 code unit, plus selected BMP and supplementary chars
        List<String> common = new ArrayList<>();
        for (int ch = 0; ch <= 0x2FF; ++ch) {
            common.add(String.valueOf((char) ch));
        }
        for (int ch : new int[] { 0x0800, 0x20AC, 0x4E2D, 0x6587, 0xD7FF, 0xE000, 0xFFFF }) {
            common.add(String.valueOf((char) ch));
        }
        common.add("\uD83D\uDE00");
        common.add("a\"b\\c\nd\u0001e\u00E9f\u20ACg\uD83D\uDE00h");
        for (JsonFactory f : CONFIG_FACTORIES) {
            _verifyChars(f, common);
        }

        // exhaustive non-surrogate BMP chars for the default (table-driven) path
        List<String> allBmp = new ArrayList<>();
        for (int ch = 0x300; ch <= 0xFFFF; ++ch) {
            if (ch < 0xD800 || ch > 0xDFFF) {
                allBmp.add(String.valueOf((char) ch));
            }
        }
        _verifyChars(new JsonFactory(), allBmp);
    }

    private static void _verifyChars(JsonFactory f, List<String> values)
    {
        Consumer<JsonGenerator> body = g -> {
            g.writeStartArray();
            for (String v : values) {
                g.writeString(v);
                char[] cs = v.toCharArray();
                g.writeString(cs, 0, cs.length);
            }
            g.writeEndArray();
        };
        byte[] utf8 = _bytes(f, body);
        String writer = WriteTestHelper.write(f, false, body);
        assertEquals(writer, new String(utf8, StandardCharsets.UTF_8));
    }

    @Test
    void customEscapesWithSharedDefaultTableAreNotTreatedAsDefault() {
        // Same array identity as CharTypes.get7BitOutputEscapes(), but custom
        // escapes are configured and escape the euro sign.
        JsonFactory custom = JsonFactory.builder()
                .characterEscapes(new SharedDefaultTableEscapes()).build();
        JsonFactory plain = new JsonFactory();
        for (String value : new String[] {
                "a\"b\\c\nd\u0001e", "\u20AC", "x\u20ACy", "plain"
        }) {
            String escaped = value
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\u0001", "\\u0001")
                    .replace("\u20AC", "<euro>");
            String expected = "\"" + escaped + "\"";
            assertEquals(expected, WriteTestHelper.write(custom, ObjectWriteContext.empty(), true,
                    g -> g.writeString(value)));
            // Same content without custom escapes only differs for the euro sign
            assertEquals(expected, WriteTestHelper.write(plain, ObjectWriteContext.empty(), true,
                    g -> g.writeString(value)).replace("\u20AC", "<euro>"));
        }
    }

    @Test
    void nonDefaultConfigurationsAroundBufferEnd() throws Exception
    {
        final int bufLen = new tools.jackson.core.util.BufferRecycler()
                .allocByteBuffer(tools.jackson.core.util.BufferRecycler.BYTE_WRITE_ENCODING_BUFFER).length;
        final String[] values = {
                "plain", "\"", "\\", "\n", "\u0001", "a\"b\\c\nd\u0001e",
                "\u00E9\u20AC\u4E2D\uD83D\uDE00", "a/b/c", "'quoted'"
        };
        for (JsonFactory f : CONFIG_FACTORIES) {
            for (String value : values) {
                int len = value.length();
                for (int gap : new int[] { 0, 1, 2, 3, 6, 10 }) {
                    int fillerLen = bufLen - len - gap;
                    if (fillerLen <= 0) {
                        continue;
                    }
                    String filler = "x".repeat(fillerLen);
                    Consumer<JsonGenerator> body = g -> {
                        g.writeStartArray();
                        g.writeString(filler);
                        g.writeString(value);
                        char[] cs = value.toCharArray();
                        g.writeString(cs, 0, cs.length);
                        g.writeEndArray();
                    };
                    byte[] utf8 = _bytes(f, body);
                    String writer = WriteTestHelper.write(f, false, body);
                    assertEquals(writer, new String(utf8, StandardCharsets.UTF_8),
                            f.getClass().getName() + " value len=" + len + " gap=" + gap);
                }
            }
        }
    }

    @Test
    void exactRemainingOneTwoThreeSixBytes() throws Exception
    {
        final int[] remainings = { 1, 2, 3, 6 };
        for (int remaining : remainings) {
            for (String value : BOUNDARY_VALUES) {
                String expected = _defaultSerialized(value, false);
                String got = _writeAtTail(value, remaining, false);
                assertEquals(expected, got,
                        "String, remaining=" + remaining + ", value length=" + value.length());
                assertEquals(expected, _writeAtTail(value, remaining, true),
                        "char[], remaining=" + remaining + ", value length=" + value.length());
            }
        }
    }

    @Test
    void branchlessLoopAtSixByteTailMargin() throws Exception
    {
        // The segment method reserves 6 bytes per remaining char, so the packed loop
        // can reach an exact 6-byte tail margin after generic control escapes.
        // First char is a 6-byte generic control so the fast ASCII prefix loop stops
        // immediately and the packed-table loop handles the rest.
        final String[] targets = {
                "a", "\"", "\\", "\n", "\b", "\t", "\f", "\r",
                "\u0000", "\u0001", "\u001F", "\u00E9", "\u20AC", "\uD83D\uDE00",
                "abc\"def\\ghi\njkl\u0001mno"
        };
        for (String target : targets) {
            for (int controls : new int[] { 1, 3, 5 }) {
                String value = "\u0001".repeat(controls) + target;
                int chars = value.length();
                if (chars > 16) { // keep within _outputMaxContiguous for 128-byte buffer
                    continue;
                }
                // Reserve 6 bytes per Java char so no pre-loop flush happens
                int segRemaining = 6 * chars;
                String expected = _defaultSerialized(value, false);
                assertEquals(expected, _writeAtTail(value, segRemaining, false),
                        "String, controls=" + controls + ", target length=" + target.length());
                assertEquals(expected, _writeAtTail(value, segRemaining, true),
                        "char[], controls=" + controls + ", target length=" + target.length());
            }
        }

        // A run of escapes/ordinary chars that fills the reserved margin exactly
        final String[] exactValues = {
                "\u0001\"", "\u0001\\", "\u0001\n", "\u0001a",
                "\u0001\u0001\u0001\u0001\u0001a",
                "\u0001\u0001\u0001\u0001\u0001\"",
                "\u0001\u0001\u0001\u0001\u0001\u0002",
                "\u0001\u0001\u0001\u0001\u0001\u20AC"
        };
        for (String value : exactValues) {
            int segRemaining = 6 * value.length();
            String expected = _defaultSerialized(value, false);
            assertEquals(expected, _writeAtTail(value, segRemaining, false));
            assertEquals(expected, _writeAtTail(value, segRemaining, true));
        }
    }

    @Test
    void repeatedFlushAcrossSegments() throws Exception
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 400; ++i) {
            sb.append("abcdefghij\"klmnopqrst\\uvwxyz\n\u0001\u0002\u00E9\u20AC")
              .append("\uD83D\uDE00");
        }
        String value = sb.toString();
        JsonFactory f = new JsonFactory();
        Consumer<JsonGenerator> body = g -> {
            g.writeStartArray();
            g.writeString(value);
            char[] cs = value.toCharArray();
            g.writeString(cs, 0, cs.length);
            g.writeEndArray();
        };
        byte[] utf8 = _bytes(f, body);
        String writer = WriteTestHelper.write(f, false, body);
        assertEquals(writer, new String(utf8, StandardCharsets.UTF_8));
    }

    private static String _defaultSerialized(String value, boolean asChars)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = new JsonFactory().createGenerator(ObjectWriteContext.empty(), out)) {
            if (asChars) {
                char[] cs = value.toCharArray();
                g.writeString(cs, 0, cs.length);
            } else {
                g.writeString(value);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private String _writeAtTail(String value, int remainingAfterQuote, boolean asChars)
    {
        final int bufLen = 128;
        byte[] buf = new byte[bufLen];
        Arrays.fill(buf, (byte) 'U');
        final int offset = bufLen - remainingAfterQuote - 1;
        assertTrue(offset >= 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IOContext ioc = testIOContext();
        try (UTF8JsonGenerator g = new UTF8JsonGenerator(ObjectWriteContext.empty(), ioc,
                0, JsonWriteFeature.collectDefaults(), out,
                JsonFactory.DEFAULT_ROOT_VALUE_SEPARATOR, null, null,
                0, '"', buf, offset, false)) {
            if (asChars) {
                char[] cs = value.toCharArray();
                g.writeString(cs, 0, cs.length);
            } else {
                g.writeString(value);
            }
            g.flush();
        }
        byte[] raw = out.toByteArray();
        for (int i = 0; i < offset; ++i) {
            assertEquals('U', raw[i], "prefix byte corrupted at " + i);
        }
        return new String(raw, offset, raw.length - offset, StandardCharsets.UTF_8);
    }

    private static byte[] _bytes(JsonFactory f, Consumer<JsonGenerator> body)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), out)) {
            body.accept(g);
        }
        return out.toByteArray();
    }
}

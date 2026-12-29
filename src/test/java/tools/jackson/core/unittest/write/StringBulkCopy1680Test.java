package tools.jackson.core.unittest.write;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.io.CharTypes;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.JsonpCharacterEscapes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

// [core#1680]: scan-then-bulk-copy fast path for longer String values in UTF8JsonGenerator;
// verify output matches WriterBasedJsonGenerator (which does not use it).
// Also: WriterBasedJsonGenerator tests constants instead of the escape table when the
// default table is in use; verify that every 7-bit char is escaped the same as by
// the (table-driven) UTF-8 generator.
class StringBulkCopy1680Test extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    // Chars to inject: escapes, non-ASCII Latin-1, and non-Latin-1 chars whose low byte
    // is plain ASCII (would be corrupted if copied by truncation), plus a surrogate pair
    private final static String[] SPECIALS = {
            "\"", "\\", "\n", "\u0000", "/", "\u007F", "\u00E9", "\u00FF",
            "\u0141", "\u0122", "\u015C", "\u20AC", "\uD83D\uDE00"
    };

    private final static ObjectWriteContext PRETTY_CTXT =
            WriteTestHelper.prettyContext(new DefaultPrettyPrinter());

    // Not shared: tests rely on exact (recycled) output buffer sizes
    private final static JsonFactory[] FACTORIES = {
            new JsonFactory(),
            JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build(),
            JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build(),
            JsonFactory.builder().quoteChar('\'').build(),
            JsonFactory.builder().highestNonEscapedChar(0xFF).build(),
            JsonFactory.builder().characterEscapes(JsonpCharacterEscapes.instance()).build()
    };

    // Longest ASCII filler needed; `_ascii(len)` is its prefix
    private final static String ASCII;
    static {
        StringBuilder sb = new StringBuilder(20000);
        for (int i = 0; i < 20000; ++i) {
            sb.append((char) ('a' + (i % 26)));
        }
        ASCII = sb.toString();
    }

    // Longer than the Writer output buffer (4000), to go through _writeSegment();
    // last char will be alone in the last segment (of both generators)
    private final static int LONG_LEN = 8000;

    @Test
    void specialCharAtEachPosition() throws Exception
    {
        // Every position around the bulk-copy threshold (32); for longer value
        // only start, end and threshold-relative positions
        final int[] positionsFor100 = { 0, 1, 2, 31, 32, 33, 50, 67, 68, 69, 98, 99, 100 };
        for (JsonFactory f : FACTORIES) {
            for (int len : new int[] { 31, 32, 33, 100 }) {
                for (String special : SPECIALS) {
                    if (len == 100) {
                        for (int pos : positionsFor100) {
                            _verify(f, _ascii(pos) + special + _ascii(len - pos));
                        }
                    } else {
                        for (int pos = 0; pos <= len; ++pos) {
                            _verify(f, _ascii(pos) + special + _ascii(len - pos));
                        }
                    }
                }
            }
        }
    }

    @Test
    void cleanAndMixedValues() throws Exception
    {
        for (JsonFactory f : FACTORIES) {
            for (int len = 0; len < 200; ++len) {
                _verify(f, _ascii(len));
            }
            _verify(f, _ascii(40) + "\u00E9" + _ascii(40) + "\"" + _ascii(40) + "\u0141" + _ascii(40));
            // Longer than output buffer max contiguous segment, to go through segmented writes
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 300; ++i) {
                sb.append(_ascii(37)).append(SPECIALS[i % SPECIALS.length]);
            }
            _verify(f, sb.toString());
            _verify(f, _ascii(20000));
        }
    }

    // Every char around the bounds of the escape checks (0x1F/0x20, 0x7F/0x80), for values
    // both below and above the bulk-copy threshold
    @Test
    void allCharsThroughLatin1() throws Exception
    {
        for (JsonFactory f : FACTORIES) {
            for (int len : new int[] { 20, 64 }) {
                for (int ch = 0; ch <= 0x100; ++ch) {
                    // Pretty-printed names go through same segment-writing paths as
                    // values, so check those at one position only
                    _verify(f, _ascii(len / 2) + (char) ch + _ascii(len - len / 2));
                    _verify(f, (char) ch + _ascii(len), false);
                    _verify(f, _ascii(len) + (char) ch, false);
                }
            }
        }
    }

    @Test
    void afterShortEscapes() throws Exception
    {
        // Force entry into the secondary loop before testing the next character.
        String prefix = "\"a\\b\n\t/";
        for (JsonFactory f : FACTORIES) {
            for (int ch = 0; ch <= 0xFF; ++ch) {
                _verify(f, prefix + (char) ch + "z\"/");
            }
            for (String special : SPECIALS) {
                _verify(f, prefix + _ascii(64) + special + prefix);
            }
        }
    }

    // Value that barely fits (or just doesn't) in what is left of the output buffer
    @Test
    void valueAtEndOfOutputBuffer() throws Exception
    {
        final int bufLen = new BufferRecycler()
                .allocByteBuffer(BufferRecycler.BYTE_WRITE_ENCODING_BUFFER).length;
        final int maxContiguous = bufLen >> 3;
        for (JsonFactory f : FACTORIES) {
            for (int len : new int[] { 32, 33, 100, maxContiguous - 1, maxContiguous, maxContiguous + 1 }) {
                final String[] values = {
                        _ascii(len),
                        _ascii(len - 1) + "\n",
                        _ascii(len / 2) + "\u00E9" + _ascii(len - (len / 2) - 1)
                };
                for (String value : values) {
                    // Sweep end position of the value across end of buffer; gap is large
                    // enough to cover structural chars and quotes around filler and value
                    for (int gap = 0; gap <= 16; ++gap) {
                        _verifyAfterFiller(f, _ascii(bufLen - len - gap), value);
                    }
                }
            }
        }
    }

    @Test
    void defaultTableMatchesConstantCheck()
    {
        // Must agree with WriterBasedJsonGenerator._needsEscape() for default table
        final int[] table = CharTypes.get7BitOutputEscapes();
        assertThat(table).hasSize(128);
        for (int c = 0; c < table.length; ++c) {
            boolean expEscape = (c < 0x20) || (c == '"') || (c == '\\');
            assertThat(table[c] != 0)
                .as("char 0x%02X", c)
                .isEqualTo(expEscape);
        }
    }

    // Every 7-bit char, for default and non-default escape tables, across
    // short-String, long-String and char[] paths of Writer-backed generator
    @Test
    void allAsciiEscapesSameAsUTF8()
    {
        final JsonFactory[] factories = {
                new JsonFactory(),
                JsonFactory.builder().quoteChar('\'').build(),
                JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build(),
                JsonFactory.builder().quoteChar('\'')
                    .enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build()
        };
        StringBuilder sb = new StringBuilder(LONG_LEN + 10);
        for (JsonFactory f : factories) {
            for (int c = 0; c < 128; ++c) {
                _verifySameAsUTF8(f, "a" + (char) c + "b", c);

                // Long: escapable char at start, middle (of a segment) and end
                sb.setLength(0);
                sb.append((char) c);
                while (sb.length() < (LONG_LEN / 4) * 3) {
                    sb.append('x');
                }
                sb.append((char) c);
                while (sb.length() < LONG_LEN) {
                    sb.append('y');
                }
                sb.append((char) c);
                _verifySameAsUTF8(f, sb.toString(), c);
            }
        }
    }

    private void _verifySameAsUTF8(JsonFactory f, String value, int c)
    {
        final String exp = WriteTestHelper.write(f, true, g -> {
            g.writeStartArray();
            g.writeString(value);
            g.writeEndArray();
        });
        assertThat(WriteTestHelper.write(f, false, g -> {
                    g.writeStartArray();
                    g.writeString(value);
                    g.writeEndArray();
                }))
            .as("String, char 0x%02X, length %d", c, value.length())
            .isEqualTo(exp);
        final char[] ch = value.toCharArray();
        assertThat(WriteTestHelper.write(f, false, g -> {
                    g.writeStartArray();
                    g.writeString(ch, 0, ch.length);
                    g.writeEndArray();
                }))
            .as("char[], char 0x%02X, length %d", c, value.length())
            .isEqualTo(exp);
    }

    private void _verifyAfterFiller(JsonFactory f, String filler, String value) throws Exception
    {
        final String fromChars = WriteTestHelper.write(f, false, g -> _writeAfterFiller(g, filler, value));
        final String fromBytes = WriteTestHelper.write(f, true, g -> _writeAfterFiller(g, filler, value));
        if (!fromChars.equals(fromBytes)) {
            assertEquals(fromChars, fromBytes, "Mismatch for value of length "+value.length()
                    +" after filler of length "+filler.length());
        }
    }

    // Covers both String value and name paths; flush so that the name case starts from
    // an empty buffer too
    private void _writeAfterFiller(JsonGenerator g, String filler, String value)
    {
        g.writeStartArray();
        g.writeString(filler);
        g.writeString(value);
        g.writeEndArray();

        g.flush();
        g.writeStartObject();
        g.writeName(filler);
        g.writeNull();
        g.writeName(value);
        g.writeNull();
        g.writeEndObject();
    }

    private void _verify(JsonFactory f, String value) throws Exception
    {
        _verify(f, value, false);
        // pretty-printing writes names via a different path
        _verify(f, value, true);
    }

    private void _verify(JsonFactory f, String value, boolean pretty) throws Exception
    {
        ObjectWriteContext ctxt = pretty ? PRETTY_CTXT : ObjectWriteContext.empty();
        final String fromChars = WriteTestHelper.write(f, ctxt, false, g -> _write(g, value));
        final String fromBytes = WriteTestHelper.write(f, ctxt, true, g -> _write(g, value));
        if (!fromChars.equals(fromBytes)) {
            assertEquals(fromChars, fromBytes,
                    "Mismatch for value of length "+value.length()+" (pretty: "+pretty+")");
        }
    }

    private void _write(JsonGenerator g, String value)
    {
        final char[] chars = value.toCharArray();
        g.writeStartObject();
        g.writeName(value);
        g.writeString(value);
        g.writeName("chars");
        g.writeString(chars, 0, chars.length);
        g.writeEndObject();
    }

    private static String _ascii(int len)
    {
        return ASCII.substring(0, len);
    }
}

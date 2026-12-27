package tools.jackson.core.unittest.util;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.ErrorReportConfiguration;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.TextBuffer;

import static org.junit.jupiter.api.Assertions.*;

class TextBufferTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    // Trimming trailing spaces that fill a whole segment must not cause the
    // largest segment to be replaced, in the recycler, by a smaller one
    @Test
    void releaseAfterTrimKeepsLargestSegment() throws Exception
    {
        BufferRecycler br = new BufferRecycler();
        TextBuffer tb = new TextBuffer(br);
        char[] seg = tb.emptyAndGetCurrentSegment();
        Arrays.fill(seg, 'a');
        char[] last = tb.finishCurrentSegment();
        Arrays.fill(last, ' ');
        assertEquals(seg.length, tb.finishAndReturn(last.length, true).length());
        tb.releaseBuffers();

        char[] recycled = br.allocCharBuffer(BufferRecycler.CHAR_TEXT_BUFFER);
        assertSame(last, recycled,
                "largest segment (length " + last.length + ") should be recycled, got length "
                + recycled.length);
    }

    // Size must not count the segments dropped by trimming
    @Test
    void sizeAfterTrimAcrossSegments() throws Exception
    {
        TextBuffer tb = new TextBuffer(new BufferRecycler());
        char[] seg = tb.emptyAndGetCurrentSegment();
        Arrays.fill(seg, ' ');
        seg[0] = 'a';
        char[] last = tb.finishCurrentSegment();
        Arrays.fill(last, ' ');
        assertEquals("a", tb.finishAndReturn(last.length, true));
        assertEquals(1, tb.size());
        assertEquals(1, tb.contentsAsArray().length);

        // and same when everything is trimmed
        tb.resetWithEmpty();
        Arrays.fill(tb.emptyAndGetCurrentSegment(), ' ');
        last = tb.finishCurrentSegment();
        Arrays.fill(last, ' ');
        assertEquals("", tb.finishAndReturn(last.length, true));
        tb.resetWithEmpty();
        tb.append('a');
        assertEquals(1, tb.size());
        assertEquals(1, tb.contentsAsArray().length);
    }

    /**
     * Trivially simple basic test to ensure all basic append
     * methods work
     */
    @Test
    void simple() throws Exception
    {
        TextBuffer tb = new TextBuffer(new BufferRecycler());
        tb.append('a');
        tb.append(new char[] { 'X', 'b' }, 1, 1);
        tb.append("c", 0, 1);
        // all fits within one buffer so it is efficient...
        assertTrue(tb.hasTextAsCharacters());

        assertEquals(3, tb.contentsAsArray().length);
        assertEquals("abc", tb.toString());

        assertNotNull(tb.expandCurrentSegment());
    }

    @Test
    void longer() throws Exception
    {
        TextBuffer tb = new TextBuffer(null);
        for (int i = 0; i < 2000; ++i) {
            tb.append("abc", 0, 3);
        }
        String str = tb.contentsAsString();
        assertEquals(6000, str.length());
        assertEquals(6000, tb.contentsAsArray().length);

        tb.resetWithShared(new char[] { 'a' }, 0, 1);
        assertEquals(1, tb.toString().length());
        assertTrue(tb.hasTextAsCharacters());
    }

    @Test
    void longAppend() throws Exception
    {
        final int len = TextBuffer.MAX_SEGMENT_LEN * 3 / 2;
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; ++i) {
            sb.append('x');
        }
        final String STR = sb.toString();
        final String EXP = "a" + STR + "c";

        // ok: first test with String:
        TextBuffer tb = new TextBuffer(new BufferRecycler());
        tb.append('a');
        tb.append(STR, 0, len);
        tb.append('c');
        assertEquals(len+2, tb.size());
        assertEquals(EXP, tb.contentsAsString());

        // then char[]
        tb = new TextBuffer(new BufferRecycler());
        tb.append('a');
        tb.append(STR.toCharArray(), 0, len);
        tb.append('c');
        assertEquals(len+2, tb.size());
        assertEquals(EXP, tb.contentsAsString());
    }

    // [core#152]
    @Test
    void expand() throws Exception
    {
        TextBuffer tb = new TextBuffer(new BufferRecycler());
        char[] buf = tb.getCurrentSegment();

        while (buf.length < 500 * 1000) {
            char[] old = buf;
            buf = tb.expandCurrentSegment();
            if (old.length >= buf.length) {
                fail("Expected buffer of "+old.length+" to expand, did not, length now "+buf.length);
            }
        }
        tb.resetWithString("Foobar");
        assertEquals("Foobar", tb.contentsAsString());
    }

    // [core#182]
    @Test
    void empty() throws Exception {
        TextBuffer tb = new TextBuffer(new BufferRecycler());
        tb.resetWithEmpty();

        assertEquals(0, tb.getTextBuffer().length);
        tb.contentsAsString();
        assertEquals(0, tb.getTextBuffer().length);
    }

    @Test
    void setCurrentAndReturn() throws Exception {
        TextBuffer textBuffer = new TextBuffer(null);
        textBuffer.resetWith('l');
        String str = textBuffer.setCurrentAndReturn(349);
        assertEquals(349, str.length());
        assertEquals('l', str.charAt(0));
        assertEquals(349, textBuffer.size());

        textBuffer = new TextBuffer(null);
        textBuffer.emptyAndGetCurrentSegment();
        // 26-Aug-2019, tatu: Value depends on "minimum segment size":
        textBuffer.setCurrentAndReturn(500);
        textBuffer.getCurrentSegment();

        assertEquals(500, textBuffer.size());
    }

    // Sequences of calls on new buffers, each checking resulting state
    @Test
    void segmentAndSharingState() throws Exception {
        TextBuffer textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.ensureNotShared();
        char[] charArray = textBuffer.getTextBuffer();
        textBuffer.append(charArray, 0, 200);
        textBuffer.append("5rmk0rx(C@aVYGN@Q", 2, 3);
        assertEquals(3, textBuffer.getCurrentSegmentSize());

        textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.resetWithString("");
        assertFalse(textBuffer.hasTextAsCharacters());
        textBuffer.ensureNotShared();
        assertEquals(0, textBuffer.getCurrentSegmentSize());

        textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.emptyAndGetCurrentSegment();
        textBuffer.finishCurrentSegment();
        textBuffer.getTextBuffer();
        assertEquals(200, textBuffer.size());

        textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.append('(');
        textBuffer.contentsAsArray();
        textBuffer.getTextBuffer();
        assertEquals(1, textBuffer.getCurrentSegmentSize());

        textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.resetWithString("");
        assertFalse(textBuffer.hasTextAsCharacters());
        textBuffer.getTextBuffer();
        assertTrue(textBuffer.hasTextAsCharacters());

        textBuffer = new TextBuffer(new BufferRecycler());
        textBuffer.ensureNotShared();
        textBuffer.finishCurrentSegment();
        assertEquals(200, textBuffer.size());
        textBuffer.resetWithString("asdf");
        assertEquals(0, textBuffer.getTextOffset());
    }

    // 3.1
    @Test
    void resetWithBytes() throws Exception {
        TextBuffer textBuffer = new TextBuffer(new BufferRecycler());

        assertEquals("abc", textBuffer.resetWithASCII(new byte[] { 'a', 'b', 'c' }, 0, 3));
        assertEquals(0, textBuffer.getTextOffset());
        assertEquals("abc", textBuffer.contentsAsString());

        textBuffer = new TextBuffer(new BufferRecycler());
        final String UTF8_STR = "\u00E9\u00E8\u00E0";
        final byte[] BYTES = UTF8_STR.getBytes(StandardCharsets.UTF_8);
        assertEquals(6, BYTES.length);
        assertEquals(UTF8_STR, textBuffer.resetWithUTF8(BYTES, 0, BYTES.length));
        assertEquals(UTF8_STR, textBuffer.contentsAsString());
    }

    @Test
    void resetWithChar() throws Exception {
        TextBuffer textBuffer = new TextBuffer(null);
        textBuffer.resetWith('.');
        textBuffer.resetWith('q');
        assertEquals(1, textBuffer.getCurrentSegmentSize());

        textBuffer = new TextBuffer(null);
        textBuffer.resetWith('.');
        textBuffer.finishCurrentSegment();
        textBuffer.resetWith('q');
        assertEquals(1, textBuffer.size());

        textBuffer = new TextBuffer(null);
        textBuffer.resetWith('q');
        assertEquals(1, textBuffer.size());
        assertArrayEquals(new char[] { 'q' }, textBuffer.contentsAsArray());
        StringWriter w = new StringWriter();
        assertEquals(1, textBuffer.contentsToWriter(w));
        assertEquals("q", w.toString());
    }

    @Test
    void contentsAsFloatAndDouble() throws Exception {
        for (boolean useFastParser : new boolean[] { false, true }) {
            TextBuffer textBuffer = new TextBuffer(null);
            textBuffer.resetWithString("1.2345678");
            assertEquals(1.2345678f, textBuffer.contentsAsFloat(useFastParser));

            textBuffer = new TextBuffer(null);
            textBuffer.resetWithString("1.234567890123456789");
            assertEquals(1.234567890123456789d, textBuffer.contentsAsDouble(useFastParser));
        }
    }

    // Read-constrained buffer must fail once content exceeds max String length,
    // whichever append method is used
    @Test
    void readConstrainedAppend() throws Exception {
        final int segmentSize = TextBuffer.MIN_SEGMENT_LEN;
        final char[] chars = new char[segmentSize];
        Arrays.fill(chars, 'A');
        final Consumer<TextBuffer> appendChars = tb -> tb.append(chars, 0, segmentSize);
        final Consumer<TextBuffer> appendString = tb -> tb.append(new String(chars), 0, segmentSize);
        // pairs of (initial append up to the limit, append past the limit)
        final List<List<Consumer<TextBuffer>>> cases = List.of(
                List.of(appendChars, appendChars),
                List.of(appendString, appendString),
                List.of(appendChars, tb -> tb.append('x')));
        for (int i = 0; i < cases.size(); ++i) {
            try (IOContext ioContext = testIOContext(StreamReadConstraints.builder()
                    .maxStringLength(segmentSize).build(),
                    StreamWriteConstraints.defaults(), ErrorReportConfiguration.defaults())) {
                final TextBuffer constrained = ioContext.constructReadConstrainedTextBuffer();
                final List<Consumer<TextBuffer>> appends = cases.get(i);
                appends.get(0).accept(constrained);
                assertThrows(StreamConstraintsException.class, () -> {
                    appends.get(1).accept(constrained);
                    constrained.contentsAsString();
                }, "case #" + i);
            }
        }
    }

    // [core#1951]: Length must be validated before allocating a buffer for contents to copy
    @Test
    void resetWithCopyValidatesBeforeAllocating() throws Exception {
        final char[] chars = new char[10_000];
        final String str = new String(chars);

        _testResetWithCopyFails(tb -> tb.resetWithCopy(chars, 0, chars.length));
        _testResetWithCopyFails(tb -> tb.resetWithCopy(str, 0, str.length()));
    }

    private void _testResetWithCopyFails(Consumer<TextBuffer> op) {
        try (IOContext ioContext = testIOContext(StreamReadConstraints.builder()
                .maxStringLength(100).build(),
                StreamWriteConstraints.defaults(), ErrorReportConfiguration.defaults())) {
            final TextBuffer tb = ioContext.constructReadConstrainedTextBuffer();
            assertThrows(StreamConstraintsException.class, () -> op.accept(tb));
            assertNull(tb.getBufferWithoutReset());
        }
    }
}

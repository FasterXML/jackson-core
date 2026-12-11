package tools.jackson.core.unittest.io;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.ErrorReportConfiguration;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.io.ContentReference;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.io.UTF8Writer;
import tools.jackson.core.util.BufferRecycler;

import static org.junit.jupiter.api.Assertions.*;

class UTF8WriterTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    @Test
    void simple() throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        UTF8Writer w = new UTF8Writer(testIOContext(), out);

        String str = "AB\u00A0\u1AE9\uFFFC";
        char[] ch = str.toCharArray();

        // Let's write 3 times, using different methods
        w.write(str);

        w.append(ch[0]);
        w.write(ch[1]);
        w.write(ch, 2, 3);
        w.flush();

        w.write(str, 0, str.length());
        w.close();

        // and thus should have 3 times contents
        byte[] data = out.toByteArray();
        assertEquals(3*10, data.length);
        String act = utf8String(out);
        assertEquals(3 * str.length(), act.length());
        assertEquals(str+str+str, act);
    }

    @Test
    void simpleAscii() throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        UTF8Writer w = new UTF8Writer(testIOContext(), out);

        String str = "abcdefghijklmnopqrst\u00A0";
        char[] ch = str.toCharArray();

        w.write(ch, 0, ch.length);
        w.flush(); // trigger different code path for close
        w.close();

        byte[] data = out.toByteArray();
        // one 2-byte encoded char
        assertEquals(ch.length+1, data.length);
        String act = utf8String(out);
        assertEquals(str, act);
    }

    @Test
    void flushAfterClose() throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        UTF8Writer w = new UTF8Writer(testIOContext(), out);

        w.write('X');
        char[] ch = { 'Y' };
        w.write(ch);

        w.close();
        assertEquals(2, out.size());

        // and this ought to be fine...
        w.flush();
        // as well as some more...
        w.close();
        w.flush();
    }

    @Test
    void surrogatesOk() throws Exception
    {
        final byte[] EXP_SURROGATES = new byte[] { (byte) 0xF0, (byte) 0x9F,
               (byte) 0x98, (byte) 0x83 };
        // First, valid case, char by char
        assertArrayEquals(EXP_SURROGATES, _write(w -> {
            w.write(0xD83D);
            w.write(0xDE03);
        }));
        // and then as String
        assertArrayEquals(EXP_SURROGATES, _write(w -> w.write("\uD83D\uDE03")));
    }

    // Surrogate pair split across two write() calls: first half must be
    // carried over and combined with the second half from the next call
    @Test
    void surrogatesSplitAcrossWrites() throws Exception
    {
        final String text = "a\uD83D\uDE00b\uD800\uDC00c\uDBFF\uDFFF";
        final byte[] exp = utf8Bytes(text);
        final char[] chars = text.toCharArray();

        for (int split = 1; split < chars.length; ++split) {
            final int s = split;
            assertArrayEquals(exp, _write(w -> {
                w.write(chars, 0, s);
                w.write(chars, s, chars.length - s);
            }), "char[], split="+split);
            assertArrayEquals(exp, _write(w -> {
                w.write(text, 0, s);
                w.write(text, s, chars.length - s);
            }), "String, split="+split);
            assertArrayEquals(exp, _write(w -> {
                w.write(chars, 0, s);
                for (int i = s; i < chars.length; ++i) {
                    w.write(chars[i]);
                }
            }), "mixed, split="+split);
        }
    }

    // Surrogate pair landing on the internal output buffer flush point
    @Test
    void surrogatesAtOutputBufferEdge() throws Exception
    {
        final String pairs = "\uD83D\uDE00\uD800\uDC00";
        // write buffer is 8000 bytes; flush happens when fewer than 4 bytes left
        for (int prefix = 7990; prefix <= 8010; ++prefix) {
            final String text = "x".repeat(prefix) + pairs;
            final byte[] exp = utf8Bytes(text);
            assertArrayEquals(exp, _write(w -> w.write(text)), "prefix="+prefix);
            assertArrayEquals(exp, _write(w -> w.write(text.toCharArray())), "char[], prefix="+prefix);
        }
    }

    @Test
    void surrogatesFail() throws Exception
    {
        _verifyWriteFail(w -> w.write(0xDE03), "Unmatched second part");
        _verifyWriteFail(w -> {
            w.write(0xD83D);
            w.write('a');
        }, "Broken surrogate pair");
        _verifyWriteFail(w -> w.write("\uDE03"), "Unmatched second part");
        _verifyWriteFail(w -> w.write("\uD83Da"), "Broken surrogate pair");
    }

    // For [core#1218]
    // @since 2.17
    @Test
    void surrogateConversion()
    {
        for (int first = UTF8Writer.SURR1_FIRST; first <= UTF8Writer.SURR1_LAST; first++) {
            for (int second = UTF8Writer.SURR2_FIRST; second <= UTF8Writer.SURR2_LAST; second++) {
                int expected = 0x10000 + ((first - UTF8Writer.SURR1_FIRST) << 10) + (second - UTF8Writer.SURR2_FIRST);
                int actual = (first << 10) + second + UTF8Writer.SURROGATE_BASE;
                if (expected != actual) {
                    fail("Mismatch on: "+Integer.toHexString(first) + " " + Integer.toHexString(second)
                        +"; expected: "+expected+", actual: "+actual);
                }
            }
        }
    }

    // Failure to write out pending content must not prevent releasing of the
    // encoding buffer and closing of the underlying stream
    // (for both checked and unchecked failures)
    @Test
    void releasesResourcesOnFailedClose() throws Exception
    {
        _verifyReleaseOnFailedClose(false);
        _verifyReleaseOnFailedClose(true);
    }

    private void _verifyReleaseOnFailedClose(boolean unchecked) throws Exception
    {
        TrackingBufferRecycler br = new TrackingBufferRecycler();
        FailingOutputStream out = new FailingOutputStream(unchecked);
        UTF8Writer w = new UTF8Writer(new IOContext(StreamReadConstraints.defaults(),
                StreamWriteConstraints.defaults(), ErrorReportConfiguration.defaults(),
                br, ContentReference.unknown(), false, JsonEncoding.UTF8),
                out);
        w.write("abc");
        // nothing pushed to stream yet, so failure occurs during close():
        assertEquals(0, out.writeCount);
        try {
            w.close();
            fail("should not pass");
        } catch (IOException | UncheckedIOException e) {
            verifyException(e, "write() failing");
        }
        assertTrue(out.closed, "Underlying stream should have been closed");
        assertEquals(1, br.encodingBufferReleases, "Encoding buffer should have been released");

        // and second close() is a no-op, not a retry of the failed write
        w.close();
        assertEquals(1, out.writeCount);
        assertEquals(1, br.encodingBufferReleases);
    }

    static class TrackingBufferRecycler extends BufferRecycler {
        public int encodingBufferReleases;

        @Override
        public void releaseByteBuffer(int ix, byte[] buffer) {
            if (ix == BYTE_WRITE_ENCODING_BUFFER) {
                ++encodingBufferReleases;
            }
            super.releaseByteBuffer(ix, buffer);
        }
    }

    static class FailingOutputStream extends OutputStream {
        private final boolean _unchecked;
        public int writeCount;
        public boolean closed;

        public FailingOutputStream(boolean unchecked) { _unchecked = unchecked; }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            ++writeCount;
            IOException e = new IOException("write() failing");
            if (_unchecked) {
                throw new UncheckedIOException(e);
            }
            throw e;
        }

        @Override
        public void close() { closed = true; }
    }

    interface WriteOp {
        void write(UTF8Writer w) throws IOException;
    }

    // Applies given writes to a new UTF8Writer, closes it, returns bytes written
    private byte[] _write(WriteOp op) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (UTF8Writer w = new UTF8Writer(testIOContext(), out)) {
            op.write(w);
        }
        return out.toByteArray();
    }

    private void _verifyWriteFail(WriteOp op, String expMsg) {
        verifyException(assertThrows(IOException.class, () -> _write(op)), expMsg);
    }
}

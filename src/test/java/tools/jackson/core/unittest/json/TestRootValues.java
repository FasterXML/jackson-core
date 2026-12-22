package tools.jackson.core.unittest.json;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;

import static org.junit.jupiter.api.Assertions.*;

class TestRootValues
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    static class Issue516InputStream extends InputStream
    {
        private final byte[][] reads;
        private int currentRead;

        public Issue516InputStream(byte[][] reads) {
            this.reads = reads;
            this.currentRead = 0;
        }

        @Override
        public int read() throws IOException {
            throw new UnsupportedOperationException();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (currentRead >= reads.length) {
                return -1;
            }
            byte[] bytes = reads[currentRead++];
            if (len < bytes.length) {
                throw new IllegalArgumentException();
            }
            System.arraycopy(bytes, 0, b, off, bytes.length);
            return bytes.length;
        }
    }

    static class Issue516Reader extends Reader
    {
        private final char[][] reads;
        private int currentRead;

        public Issue516Reader(char[][] reads) {
            this.reads = reads;
            this.currentRead = 0;
        }

        @Override
        public void close() { }

        @Override
        public int read() throws IOException {
            throw new UnsupportedOperationException();
        }

        @Override
        public int read(char[] b, int off, int len) throws IOException {
            if (currentRead >= reads.length) {
                return -1;
            }
            char[] bytes = reads[currentRead++];
            if (len < bytes.length) {
                throw new IllegalArgumentException();
            }
            System.arraycopy(bytes, 0, b, off, bytes.length);
            return bytes.length;
        }
    }

    /*
    /**********************************************************
    /* Test methods, reads
    /**********************************************************
     */

    @Test
    void simpleNumbers() throws Exception {
        // DataInput cannot detect EOF so:
        for (int mode : ALL_STREAMING_MODES) {
            _testSimpleNumbers(mode);
        }
    }

    private void _testSimpleNumbers(int mode)
    {
        final String DOC = "1 2\t3\r4\n5\r\n6\r\n   7";
        JsonParser p = createParser(mode, DOC);
        for (int i = 1; i <= 7; ++i) {
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(i, p.getIntValue());
        }
        assertNull(p.nextToken());
        p.close();
    }

    @Test
    void brokenNumber() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            _testBrokenNumber(mode);
        }
        // I think DataInput _SHOULD_ be able to detect, fail, but for now...
//        _testBrokenNumber(MODE_DATA_INPUT);
    }

    private void _testBrokenNumber(int mode)
    {
        final String DOC = "14:89:FD:D3:E7:8C";
        JsonParser p = createParser(mode, DOC);
        // Should fail, right away
        try {
            p.nextToken();
            fail("Ought to fail! Instead, got token: "+p.currentToken());
        } catch (StreamReadException e) {
            verifyException(e, "unexpected character");
        }
        p.close();
    }

    // [core#1664]: byte-backed parsers must decode multi-byte UTF-8 character
    // before reporting missing root-level separator
    @Test
    void missingRootSeparatorUTF8() throws Exception
    {
        // 2-byte sequence: NBSP (U+00A0)
        _testMissingRootSeparatorUTF8(new byte[] { '1', (byte) 0xC2, (byte) 0xA0 }, "code 160");
        // 3-byte sequence: LINE SEPARATOR (U+2028)
        _testMissingRootSeparatorUTF8(new byte[] { '1', (byte) 0xE2, (byte) 0x80, (byte) 0xA8 },
                "code 8232");
        // and if input ends mid-sequence, lead byte is reported as-is (not EOF failure)
        _testMissingRootSeparatorUTF8(new byte[] { '1', (byte) 0xC2 }, "code 194");
    }

    private void _testMissingRootSeparatorUTF8(byte[] doc, String expCode) throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(mode, doc)) {
                p.nextToken();
                fail("Should not pass");
            } catch (StreamReadException e) {
                verifyException(e, expCode);
                verifyException(e, "Expected space separating root-level values");
            }
        }
    }

    @Test
    void simpleBooleans() throws Exception {
        // can't do DataInput so
        for (int mode : ALL_STREAMING_MODES) {
            _testSimpleBooleans(mode);
        }
    }

    private void _testSimpleBooleans(int mode)
    {
        final String DOC = "true false\ttrue\rfalse\ntrue\r\nfalse\r\n   true";
        JsonParser p = createParser(mode, DOC);
        boolean exp = true;
        for (int i = 1; i <= 7; ++i) {
            assertToken(exp ? JsonToken.VALUE_TRUE : JsonToken.VALUE_FALSE, p.nextToken());
            exp = !exp;
        }
        assertNull(p.nextToken());
        p.close();
    }

    @Test
    void invalidToken() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testInvalidToken(mode, '\u00c4');
            _testInvalidToken(mode, '\u3456');
        }
    }

    private void _testInvalidToken(int mode, char weirdChar)
    {
        final String DOC = " A"+weirdChar+"C ";
        JsonParser p = createParser(mode, DOC);
        // Should fail, right away
        try {
            p.nextToken();
            fail("Ought to fail! Instead, got token: "+p.currentToken());
        } catch (StreamReadException e) {
            verifyException(e, "Unrecognized token");
        }
        p.close();
    }

    /*
    /**********************************************************
    /* Test methods, writes
    /**********************************************************
     */

    @Test
    void simpleWrites() throws Exception
    {
        _testSimpleWrites(false);
        _testSimpleWrites(true);
    }

    private void _testSimpleWrites(boolean useStream) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        StringWriter w = new StringWriter();
        JsonGenerator gen;

        if (useStream) {
            gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), out, JsonEncoding.UTF8);
        } else {
            gen = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), w);
        }
        gen.writeNumber(123);
        gen.writeString("abc");
        gen.writeBoolean(true);

        gen.close();
        out.close();
        w.close();

        // and verify
        String json = useStream ? utf8String(out) : w.toString();
        assertEquals("123 \"abc\" true", json);
    }

    /*
    /**********************************************************
    /* Test methods, other
    /**********************************************************
     */

    // [core#516]: Off-by-one read problem
    @Test
    void rootOffsetIssue516() throws Exception
    {
        // InputStream/Reader that forces _parseNumber2 to be invoked.
        final InputStream in = new Issue516InputStream(new byte[][] {
            utf8Bytes("1234"), utf8Bytes("5 true")
        });
        final Reader r = new Issue516Reader(new char[][] {
            "1234".toCharArray(), "5 true".toCharArray()
        });

        for (JsonParser p : new JsonParser[] {
                JSON_FACTORY.createParser(ObjectReadContext.empty(), in),
                JSON_FACTORY.createParser(ObjectReadContext.empty(), r)
        }) {
            assertEquals(12345, p.nextIntValue(0));
            // Fails with StreamReadException: Unrecognized token 'rue': was expecting ('true', 'false' or 'null')
            assertTrue(p.nextBooleanValue());
            p.close();
        }
        in.close();
    }
}

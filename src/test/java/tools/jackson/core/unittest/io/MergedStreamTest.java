package tools.jackson.core.unittest.io;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonEncoding;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.io.MergedStream;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

class MergedStreamTest
    extends JacksonCoreTestBase
{
    @Test
    void simple() throws Exception
    {
        IOContext ctxt = testIOContext();
        assertNull(ctxt.contentReference().getRawContent());
        assertFalse(ctxt.isResourceManaged());
        ctxt.setEncoding(JsonEncoding.UTF8);
        MergedStream ms = _mergedStream(ctxt, "ABCDE", 99, "FGHIJ");
        ctxt.close();

        // Ok, first, should have 5 bytes from first buffer:
        assertEquals(5, ms.available());
        // not supported when there's buffered stuff...
        assertFalse(ms.markSupported());
        // so this won't work, but shouldn't throw exception
        ms.mark(1);
        assertEquals((byte) 'A', ms.read());
        assertEquals(3, ms.skip(3));
        byte[] buffer = new byte[5];
        // Ok, now, code is allowed to return anywhere between 1 and 3,
        // but we now it will return 1...
        assertEquals(1, ms.read(buffer, 1, 3));
        assertEquals((byte) 'E', buffer[1]);
        // So let's read bit more
        assertEquals(3, ms.read(buffer, 0, 3));
        assertEquals((byte) 'F', buffer[0]);
        assertEquals((byte) 'G', buffer[1]);
        assertEquals((byte) 'H', buffer[2]);
        assertEquals(2, ms.available());
        // And then skip the reset
        assertEquals(2, ms.skip(200));

        ms.close();
    }

    @Test
    void parameterValidation() throws Exception
    {
        IOContext ctxt = testIOContext();
        MergedStream ms = _mergedStream(ctxt, "ABC", 0, "DEF");
        byte[] buffer = new byte[10];

        // Test null byte array
        assertThrows(NullPointerException.class, () -> {
            ms.read(null, 0, 5);
        });

        // Test negative offset
        assertThrows(IndexOutOfBoundsException.class, () -> {
            ms.read(buffer, -1, 5);
        });

        // Test negative length
        assertThrows(IndexOutOfBoundsException.class, () -> {
            ms.read(buffer, 0, -1);
        });

        // Test offset + length > array length
        assertThrows(IndexOutOfBoundsException.class, () -> {
            ms.read(buffer, 5, 10);
        });

        ms.close();
        ctxt.close();
    }

    @Test
    void skipNonPositive() throws Exception
    {
        IOContext ctxt = testIOContext();
        MergedStream ms = _mergedStream(ctxt, "ABC", 0, "");
        assertEquals('A', ms.read());
        assertEquals(0, ms.skip(-1));
        assertEquals(0, ms.skip(0));
        // must not have rewound
        assertEquals('B', ms.read());
        assertEquals(1, ms.available());
        ms.close();
        ctxt.close();
    }

    @Test
    void emptyPushback() throws Exception
    {
        IOContext ctxt = testIOContext();
        byte[] first = ctxt.allocReadIOBuffer();
        first[5] = (byte) 'X';
        MergedStream ms = new MergedStream(ctxt, new ByteArrayInputStream(utf8Bytes("DEF")),
                                           first, 5, 5);
        assertEquals(3, ms.available());
        byte[] buffer = new byte[10];
        assertEquals(1, ms.read(buffer, 0, 1));
        assertEquals((byte) 'D', buffer[0]);
        assertEquals('E', ms.read());
        assertEquals('F', ms.read());
        assertEquals(-1, ms.read());
        ms.close();
        ctxt.close();
    }

    // Must use recyclable buffer from IOContext, as MergedStream releases it
    private MergedStream _mergedStream(IOContext ctxt, String buffered, int offset, String rest)
    {
        byte[] first = ctxt.allocReadIOBuffer();
        byte[] b = utf8Bytes(buffered);
        System.arraycopy(b, 0, first, offset, b.length);
        return new MergedStream(ctxt, new ByteArrayInputStream(utf8Bytes(rest)),
                first, offset, offset + b.length);
    }
}

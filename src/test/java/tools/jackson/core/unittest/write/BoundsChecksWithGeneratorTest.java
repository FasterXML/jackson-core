package tools.jackson.core.unittest.write;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.fail;

class BoundsChecksWithGeneratorTest
    extends JacksonCoreTestBase
{
    interface ByteBackedOperation {
        void call(JsonGenerator g, byte[] data, int offset, int len) throws Exception;
    }

    interface CharBackedOperation {
        void call(JsonGenerator g, char[] data, int offset, int len) throws Exception;
    }

    interface StringBackedOperation {
        void call(JsonGenerator g, String data, int offset, int len) throws Exception;
    }

    // Invalid offset/length combinations (incl. integer overflow) for content of length 10
    private final static int[][] INVALID_BOUNDS = {
            { -1, 1 }, { 4, -1 }, { 4, -6 }, { 9, 5 },
            { Integer.MAX_VALUE, 4 }, { Integer.MAX_VALUE, Integer.MAX_VALUE }
    };

    private JsonGenerator _generator(boolean byteBacked) {
        return byteBacked
                ? JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new ByteArrayOutputStream())
                : JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new StringWriter());
    }

    /*
    /**********************************************************************
    /* Test methods, byte[] backed
    /**********************************************************************
     */

    @Test
    void boundsWithByteArrayInput() throws Exception {
        for (boolean byteBacked : new boolean[] { true, false }) {
            _testBoundsWithByteArrayInput(byteBacked, (g, data, offset, len) -> g.writeBinary(data, offset, len));
            // NOTE: byte[] writes of pre-encoded UTF-8 not supported for Writer-backed
            // generator, so:
            if (byteBacked) {
                _testBoundsWithByteArrayInput(byteBacked,
                        (g, data, offset, len) -> g.writeRawUTF8String(data, offset, len));
                _testBoundsWithByteArrayInput(byteBacked,
                        (g, data, offset, len) -> g.writeUTF8String(data, offset, len));
            }
        }
    }

    private void _testBoundsWithByteArrayInput(boolean byteBacked,
            ByteBackedOperation oper) throws Exception {
        final byte[] BYTES10 = new byte[10];
        for (int[] bounds : INVALID_BOUNDS) {
            _testBoundsWithByteArrayInput(byteBacked, oper, BYTES10, bounds[0], bounds[1]);
        }
        // and null checks too
        _testBoundsWithByteArrayInput(byteBacked, oper, null, 0, 3);
    }

    private void _testBoundsWithByteArrayInput(boolean byteBacked,
            ByteBackedOperation oper,
            byte[] data, int offset, int len) throws Exception
    {
        try (JsonGenerator gen = _generator(byteBacked)) {
            try {
                oper.call(gen, data, offset, len);
                fail("Should not pass");
            } catch (StreamWriteException e) {
                if (data == null) {
                    verifyException(e, "Invalid `byte[]` argument: `null`");
                } else {
                    verifyException(e, "Invalid 'offset'");
                    verifyException(e, "'len'");
                    verifyException(e, "arguments for `byte[]` of length "+data.length);
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Test methods, char[] backed
    /**********************************************************************
     */

    @Test
    void boundsWithCharArrayInput() throws Exception {
        for (boolean byteBacked : new boolean[] { true, false }) {
            _testBoundsWithCharArrayInput(byteBacked, (g, data, offset, len) -> g.writeNumber(data, offset, len));
            _testBoundsWithCharArrayInput(byteBacked, (g, data, offset, len) -> g.writeRaw(data, offset, len));
            _testBoundsWithCharArrayInput(byteBacked, (g, data, offset, len) -> g.writeRawValue(data, offset, len));
        }
    }

    private void _testBoundsWithCharArrayInput(boolean byteBacked,
            CharBackedOperation oper) throws Exception {
        final char[] CHARS10 = new char[10];
        for (int[] bounds : INVALID_BOUNDS) {
            _testBoundsWithCharArrayInput(byteBacked, oper, CHARS10, bounds[0], bounds[1]);
        }
        _testBoundsWithCharArrayInput(byteBacked, oper, null, 0, 3);
    }

    private void _testBoundsWithCharArrayInput(boolean byteBacked,
            CharBackedOperation oper,
            char[] data, int offset, int len) throws Exception
    {
        try (JsonGenerator gen = _generator(byteBacked)) {
            try {
                oper.call(gen, data, offset, len);
                fail("Should not pass");
            } catch (StreamWriteException e) {
                if (data == null) {
                    verifyException(e, "Invalid `char[]` argument: `null`");
                } else {
                    verifyException(e, "Invalid 'offset'");
                    verifyException(e, "'len'");
                    verifyException(e, "arguments for `char[]` of length "+data.length);
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Test methods, String backed
    /**********************************************************************
     */

    // Only two methods (and one seems to delegate to the other)
    @Test
    void boundsWithStringInput() throws Exception {
        for (boolean byteBacked : new boolean[] { true, false }) {
            _testBoundsWithStringInput(byteBacked, (g, data, offset, len) -> g.writeRaw(data, offset, len));
            _testBoundsWithStringInput(byteBacked, (g, data, offset, len) -> g.writeRawValue(data, offset, len));
        }
    }

    private void _testBoundsWithStringInput(boolean byteBacked,
            StringBackedOperation oper) throws Exception {
        final String STRING10 = new String(new char[10]);
        for (int[] bounds : INVALID_BOUNDS) {
            _testBoundsWithStringInput(byteBacked, oper, STRING10, bounds[0], bounds[1]);
        }
        _testBoundsWithStringInput(byteBacked, oper, null, 0, 3);
    }

    private void _testBoundsWithStringInput(boolean byteBacked,
            StringBackedOperation oper,
            String data, int offset, int len) throws Exception
    {
        try (JsonGenerator gen = _generator(byteBacked)) {
            try {
                oper.call(gen, data, offset, len);
                fail("Should not pass");
            } catch (StreamWriteException e) {
                if (data == null) {
                    verifyException(e, "Invalid `String` argument: `null`");
                } else {
                    verifyException(e, "Invalid 'offset'");
                    verifyException(e, "'len'");
                    verifyException(e, "arguments for `String` of length "+data.length());
                }
            }
        }
    }
}

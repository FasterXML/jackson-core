package tools.jackson.core.unittest.json;

import org.junit.jupiter.api.Test;

import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.fail;

class BoundsChecksWithJsonFactoryTest
    extends JacksonCoreTestBase
{
    interface ParserCreation {
        // with `null` data if `nullData` true; otherwise array of length 10
        void call(boolean nullData, int offset, int len) throws Exception;
    }

    @Test
    void boundsWithByteArrayInput() throws Exception {
        final byte[] DATA = new byte[10];
        _testBounds("byte[]", (nullData, offset, len) -> JSON_FACTORY.createParser(ObjectReadContext.empty(),
                nullData ? null : DATA, offset, len));
    }

    @Test
    void boundsWithCharArrayInput() throws Exception {
        final char[] DATA = new char[10];
        _testBounds("char[]", (nullData, offset, len) -> JSON_FACTORY.createParser(ObjectReadContext.empty(),
                nullData ? null : DATA, offset, len));
    }

    private void _testBounds(String type, ParserCreation creator) throws Exception
    {
        _testBounds(type, creator, false, -1, 1);
        _testBounds(type, creator, false, 4, -1);
        _testBounds(type, creator, false, 4, -6);
        _testBounds(type, creator, false, 9, 5);
        // and the integer overflow, too
        _testBounds(type, creator, false, Integer.MAX_VALUE, 4);
        _testBounds(type, creator, false, Integer.MAX_VALUE, Integer.MAX_VALUE);
        // and null checks too
        _testBounds(type, creator, true, 0, 3);
    }

    private void _testBounds(String type, ParserCreation creator,
            boolean nullData, int offset, int len) throws Exception
    {
        try {
            creator.call(nullData, offset, len);
            fail("Should not pass");
        } catch (StreamReadException e) {
            if (nullData) {
                verifyException(e, "Invalid `"+type+"` argument: `null`");
            } else {
                verifyException(e, "Invalid 'offset'");
                verifyException(e, "'len'");
                verifyException(e, "arguments for `"+type+"` of length 10");
            }
        }
    }
}

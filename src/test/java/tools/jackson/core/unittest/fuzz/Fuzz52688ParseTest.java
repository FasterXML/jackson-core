package tools.jackson.core.unittest.fuzz;

import java.io.*;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.testutil.ThrottledInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

// Reproducing: https://bugs.chromium.org/p/oss-fuzz/issues/detail?id=52688
// (reported as [core#834]
class Fuzz52688ParseTest extends JacksonCoreTestBase
{
    private final static BigInteger BIG_NUMBER = new BigInteger("3222"
            +"2222"
            +"2222"
            +"2222"
            +"222");

    @Test
    void bigNumberUTF16Parse() throws Exception
    {
        // 41 bytes as UTF16-LE; becomes 21 characters (last broken)
        final byte[] DOC = {
                0x33, 0, 0x32, 0, 0x32, 0, 0x32, 0,
                0x32, 0, 0x32, 0, 0x32, 0, 0x32, 0,
                0x32, 0, 0x32, 0, 0x32, 0, 0x32, 0,
                0x32, 0, 0x32, 0, 0x32, 0, 0x32, 0,
                0x32, 0, 0x32, 0, 0x32, 0, 0xd, 0,
                0x32
        };

        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                new ByteArrayInputStream(DOC))) {
            _verifyBigNumberThenFail(p);
        }
    }

    @Test
    void bigNumberUTF8Parse() throws Exception
    {
        // Similar to UTF-16 case
        final byte[] DOC = {
                0x33, 0x32, 0x32, 0x32,
                0x32, 0x32, 0x32, 0x32,
                0x32, 0x32, 0x32, 0x32,
                0x32, 0x32, 0x32, 0x32,
                0x32, 0x32, 0x32, 0xd,
                (byte) '@'
        };

        // Try to force buffer condition
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(),
                new ThrottledInputStream(DOC, 1))) {
            _verifyBigNumberThenFail(p);
        }
    }

    private void _verifyBigNumberThenFail(JsonParser p)
    {
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(BIG_NUMBER, p.getBigIntegerValue());
        assertEquals(1, p.currentLocation().getLineNr());

        // and now we should fail for the weird character
        try {
            JsonToken t = p.nextToken();
            fail("Should not pass, next token = "+t);
        } catch (StreamReadException e) {
            verifyException(e, "Unexpected character");
            assertEquals(2, p.currentLocation().getLineNr());
            assertEquals(2, e.getLocation().getLineNr());
        }
    }
}

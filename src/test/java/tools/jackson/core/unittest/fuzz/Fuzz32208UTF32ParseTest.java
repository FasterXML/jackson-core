package tools.jackson.core.unittest.fuzz;

import java.io.ByteArrayInputStream;
import java.io.CharConversionException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.core.io.UTF32Reader;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.testutil.ThrottledInputStream;

import static org.junit.jupiter.api.Assertions.fail;

// Trying to repro: https://bugs.chromium.org/p/oss-fuzz/issues/detail?id=32216
// but so far without success (fails on seemingly legit validation problem)
class Fuzz32208UTF32ParseTest extends JacksonCoreTestBase
{
    private final byte[] DOC = readResource("/data/fuzz-json-utf32-32208.json");

    @Test
    void fuzz32208ViaParser() throws Exception
    {
        JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), DOC);
        try {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            String text = p.getString();
            fail("Should not have passed; got text with length of: "+text.length());
        } catch (JacksonIOException e) {
            verifyException(e, "Invalid UTF-32 character ");
        }
        p.close();
    }

    // How about through UTF32Reader itself? Both single-char and chunked reads
    @Test
    void fuzz32208Direct() throws Exception
    {
        UTF32Reader r = new UTF32Reader(null, new ByteArrayInputStream(DOC), true,
                new byte[500], 0, 0, false);

        int count = 0;
        try {
            int ch;
            while ((ch = r.read()) >= 0) {
                count += ch;
            }
            fail("Should have failed, got all "+count+" characters, last 0x"+Integer.toHexString(ch));
        } catch (CharConversionException e) {
            verifyException(e, "Invalid UTF-32 character ");
        }
        r.close();

        for (int readSize : new int[] { 1, 2, 3, 7, 13, 67, 111, 337, 991 }) {
            _testFuzz32208Direct(readSize);
        }
    }

    private void _testFuzz32208Direct(int readSize) throws Exception
    {
        InputStream in = new ThrottledInputStream(DOC, readSize);
        // apparently input is NOT big-endian so:
        UTF32Reader r = new UTF32Reader(null, in, true,
                new byte[500], 0, 0, false);

        int count = 0;
        int ch;

        try {
            final char[] chunkBuffer = new char[19];

            while (true) {
                ch = r.read(chunkBuffer);
                if (ch == -1) {
                    break;
                }
                if (ch == 0) {
                    fail("Received 0 chars; broken reader");
                }
                count += ch;
            }
            fail("Should have failed, got all "+count+" characters, last 0x"+Integer.toHexString(ch));
        } catch (CharConversionException e) {
            verifyException(e, "Invalid UTF-32 character ");
        }
        r.close();
    }
}

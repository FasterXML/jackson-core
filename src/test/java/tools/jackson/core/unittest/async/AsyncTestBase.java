package tools.jackson.core.unittest.async;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapperForByteArray;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapperForByteBuffer;

import static org.junit.jupiter.api.Assertions.fail;

public abstract class AsyncTestBase extends JacksonCoreTestBase
{
    final static String SPACES = "                ";

    protected final static char UNICODE_2BYTES = (char) 167; // law symbol
    protected final static char UNICODE_3BYTES = (char) 0x4567;

    protected final static String UNICODE_SEGMENT = "["+UNICODE_2BYTES+"/"+UNICODE_3BYTES+"]";

    /**
     * Non-blocking input variants, for parameterized tests.
     */
    public enum AsyncInput {
        BYTE_ARRAY, BYTE_BUFFER;

        public AsyncReaderWrapper wrap(JsonFactory f, int bytesPerRead, byte[] data) {
            return (this == BYTE_ARRAY) ? asyncForBytes(f, bytesPerRead, data, 0)
                    : asyncForByteBuffer(f, bytesPerRead, data, 0);
        }
    }

    public static AsyncReaderWrapper asyncForBytes(TokenStreamFactory f,
            int bytesPerRead,
            byte[] bytes, int padding)
    {
        return new AsyncReaderWrapperForByteArray(f.createNonBlockingByteArrayParser(ObjectReadContext.empty()),
                bytesPerRead, bytes, padding);
    }

    public static AsyncReaderWrapper asyncForByteBuffer(JsonFactory f,
            int bytesPerRead,
            byte[] bytes, int padding) throws JacksonException
    {
        return new AsyncReaderWrapperForByteBuffer(f.createNonBlockingByteBufferParser(ObjectReadContext.empty()),
                bytesPerRead, bytes, padding);
    }

    protected static String spaces(int count)
    {
        return SPACES.substring(0, Math.min(SPACES.length(), count));
    }

    protected final JsonToken verifyStart(AsyncReaderWrapper reader)
    {
        assertToken(JsonToken.NOT_AVAILABLE, reader.currentToken());
        return reader.nextToken();
    }

    /**
     * Feeds given document in chunks of every size from 1 byte to whole document,
     * verifying that each fails with given message.
     */
    protected void verifyFailsForAllSplits(AsyncInput in, JsonFactory f, byte[] doc,
            String expMsg)
    {
        for (int bytesPerRead = 1; bytesPerRead <= doc.length; ++bytesPerRead) {
            try (AsyncReaderWrapper r = in.wrap(f, bytesPerRead, doc)) {
                while (r.nextToken() != null) {
                    r.currentText();
                }
                fail("Should not pass with bytesPerRead=" + bytesPerRead);
            } catch (StreamReadException e) {
                try {
                    verifyException(e, expMsg);
                } catch (AssertionError ae) {
                    throw new AssertionError("bytesPerRead=" + bytesPerRead + ": " + ae.getMessage(), e);
                }
            }
        }
    }

    protected final byte[] _jsonDoc(String doc) {
        return utf8Bytes(doc);
    }
}

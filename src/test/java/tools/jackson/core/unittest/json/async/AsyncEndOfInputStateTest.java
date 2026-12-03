package tools.jackson.core.unittest.json.async;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.async.NonBlockingInputFeeder;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

// Once `endOfInput()` has been called `needMoreInput()` returns `false`, so
// `NOT_AVAILABLE` asks for input that can never be fed; verify the non-blocking
// parsers do not return it in that state, for content that ends mid-token too.
class AsyncEndOfInputStateTest extends AsyncTestBase
{
    private final JsonFactory F = new JsonFactory();

    private final static String[] TRUNCATED = new String[] {
        "[\"abc", "{\"a\":\"abc", "\"abc", "{\"abc", "[tru", "[123", "[1.5",
        "{\"a\":", "[1,", "[\"abc\\", "[\"abc\\u00", "[\"abcé"
    };

    private final static String[] COMPLETE = new String[] {
        "[\"abc\"]", "{\"a\":\"abc\"}", "\"abc\"", "123", "1.5", "true", "[]", "{}", "  "
    };

    @Test
    void truncatedContentFailsWithoutNotAvailable() throws Exception
    {
        for (String doc : TRUNCATED) {
            for (boolean byteBuffer : new boolean[] { false, true }) {
                try {
                    _drain(doc, byteBuffer);
                    fail("Should not pass for '"+doc+"', byteBuffer="+byteBuffer);
                } catch (StreamReadException e) {
                    ; // expected: truncated content must be reported
                }
            }
        }
    }

    @Test
    void completeContentEndsWithoutNotAvailable() throws Exception
    {
        for (String doc : COMPLETE) {
            for (boolean byteBuffer : new boolean[] { false, true }) {
                _drain(doc, byteBuffer);
            }
        }
    }

    // Feeds the whole document, marks end-of-input and then reads to the end,
    // failing if `NOT_AVAILABLE` is returned once no more input can be fed
    private void _drain(String doc, boolean byteBuffer) throws Exception
    {
        final byte[] b = utf8Bytes(doc);
        try (JsonParser p = byteBuffer
                ? F.createNonBlockingByteBufferParser(ObjectReadContext.empty())
                : F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            NonBlockingInputFeeder feeder = p.nonBlockingInputFeeder();
            if (byteBuffer) {
                ((ByteBufferFeeder) feeder).feedInput(ByteBuffer.wrap(b));
            } else {
                ((ByteArrayFeeder) feeder).feedInput(b, 0, b.length);
            }
            feeder.endOfInput();
            assertFalse(feeder.needMoreInput());
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                assertNotEquals(JsonToken.NOT_AVAILABLE, t,
                        "Got NOT_AVAILABLE after endOfInput() for '"+doc
                        +"', byteBuffer="+byteBuffer);
            }
            assertNull(p.nextToken());
        }
    }
}

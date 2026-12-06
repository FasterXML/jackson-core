package tools.jackson.core.unittest.json.async;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.async.NonBlockingInputFeeder;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    // Bytes per feed: whole document, and small chunks so that a token is
    // already suspended across feeds when `endOfInput()` arrives
    private final static int[] CHUNK_SIZES = new int[] { Integer.MAX_VALUE, 1, 2, 3 };

    private final static String EMOJI = new String(Character.toChars(0x1F600));

    private final byte[][] TRUNCATED = new byte[][] {
        utf8Bytes("[\"abc"), utf8Bytes("{\"a\":\"abc"), utf8Bytes("\"abc"),
        utf8Bytes("{\"abc"), utf8Bytes("[tru"), utf8Bytes("[123"), utf8Bytes("[1.5"),
        utf8Bytes("{\"a\":"), utf8Bytes("[1,"), utf8Bytes("[\"abc\\"),
        utf8Bytes("[\"abc\\u00"), utf8Bytes("[\"abc"+UNICODE_2BYTES),
        // Content ending in the middle of a multi-byte UTF-8 character
        _truncatedChar("[\"abc", UNICODE_2BYTES, 1),
        _truncatedChar("[\"abc", UNICODE_3BYTES, 1),
        _truncatedChar("[\"abc", UNICODE_3BYTES, 2),
        _truncatedChar("[\"abc", EMOJI, 1),
        _truncatedChar("[\"abc", EMOJI, 2),
        _truncatedChar("[\"abc", EMOJI, 3),
        _truncatedChar("\"abc", UNICODE_3BYTES, 2),
        _truncatedChar("{\"abc", UNICODE_2BYTES, 1),
        _truncatedChar("{\"abc", UNICODE_3BYTES, 2),
        _truncatedChar("{\"abc", EMOJI, 3)
    };

    private final static String[] COMPLETE = new String[] {
        "[\"abc\"]", "{\"a\":\"abc\"}", "\"abc\"", "123", "-12", "1.5", "1e5", "true",
        "false", "null", "[]", "{}", "  ", "[true,false,null,-12,1.5e3]",
        "[\"a\\u00e9\\n\"]", "123 \"abc\" true",
        "{\"a"+UNICODE_2BYTES+"\":\"b"+UNICODE_3BYTES+EMOJI+"\"}"
    };

    @Test
    void truncatedContentFailsWithoutNotAvailable() throws Exception
    {
        for (byte[] doc : TRUNCATED) {
            for (boolean byteBuffer : new boolean[] { false, true }) {
                for (int chunk : CHUNK_SIZES) {
                    try {
                        _drain(doc, byteBuffer, chunk);
                        fail("Should not pass for "+_desc(doc, byteBuffer, chunk));
                    } catch (StreamReadException e) {
                        ; // expected: truncated content must be reported
                    }
                }
            }
        }
    }

    @Test
    void completeContentEndsWithoutNotAvailable() throws Exception
    {
        for (String docStr : COMPLETE) {
            final byte[] doc = utf8Bytes(docStr);
            final List<String> expected = _blockingTokens(doc);
            for (boolean byteBuffer : new boolean[] { false, true }) {
                for (int chunk : CHUNK_SIZES) {
                    assertEquals(expected, _drain(doc, byteBuffer, chunk),
                            "Wrong tokens for "+_desc(doc, byteBuffer, chunk));
                }
            }
        }
    }

    // Feeds the document in chunks, marks end-of-input and then reads to the end,
    // failing if `NOT_AVAILABLE` is returned once no more input can be fed.
    // Returns the tokens read, with their text for names and scalar values.
    private List<String> _drain(byte[] doc, boolean byteBuffer, int chunk) throws Exception
    {
        final String desc = _desc(doc, byteBuffer, chunk);
        final List<String> tokens = new ArrayList<>();
        try (JsonParser p = byteBuffer
                ? F.createNonBlockingByteBufferParser(ObjectReadContext.empty())
                : F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            NonBlockingInputFeeder feeder = p.nonBlockingInputFeeder();
            JsonToken t;
            int offset = 0;
            while (true) {
                final int len = Math.min(chunk, doc.length - offset);
                if (byteBuffer) {
                    ((ByteBufferFeeder) feeder).feedInput(ByteBuffer.wrap(doc, offset, len));
                } else {
                    ((ByteArrayFeeder) feeder).feedInput(doc, offset, offset + len);
                }
                offset += len;
                // Mark end-of-input right after the last chunk, before it is parsed:
                // parser then runs out of input with `endOfInput()` already called
                if (offset >= doc.length) {
                    break;
                }
                while ((t = p.nextToken()) != JsonToken.NOT_AVAILABLE) {
                    if (t == null) {
                        fail("Got null before endOfInput() for "+desc);
                    }
                    tokens.add(_token(p, t));
                }
            }
            feeder.endOfInput();
            assertFalse(feeder.needMoreInput());
            while ((t = p.nextToken()) != null) {
                assertNotEquals(JsonToken.NOT_AVAILABLE, t,
                        "Got NOT_AVAILABLE after endOfInput() for "+desc);
                tokens.add(_token(p, t));
            }
            assertNull(p.nextToken());
        }
        return tokens;
    }

    private List<String> _blockingTokens(byte[] doc) throws Exception
    {
        final List<String> tokens = new ArrayList<>();
        try (JsonParser p = F.createParser(ObjectReadContext.empty(), doc)) {
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                tokens.add(_token(p, t));
            }
        }
        return tokens;
    }

    private static String _token(JsonParser p, JsonToken t) {
        if (t.isScalarValue() || t == JsonToken.PROPERTY_NAME) {
            return t + ":" + p.getString();
        }
        return t.toString();
    }

    // Prefix followed by only the first `byteCount` bytes of the UTF-8 encoding of `ch`
    private static byte[] _truncatedChar(String prefix, Object ch, int byteCount) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes(utf8Bytes(prefix));
        bytes.write(utf8Bytes(String.valueOf(ch)), 0, byteCount);
        return bytes.toByteArray();
    }

    private static String _desc(byte[] doc, boolean byteBuffer, int chunk) {
        StringBuilder sb = new StringBuilder("[");
        for (byte b : doc) {
            sb.append(String.format(" %02X", b & 0xFF));
        }
        return sb.append(" ], byteBuffer=").append(byteBuffer)
                .append(", chunk=").append(chunk).toString();
    }
}

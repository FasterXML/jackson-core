package tools.jackson.core.unittest.json.async;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.async.NonBlockingInputFeeder;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;

import static org.junit.jupiter.api.Assertions.*;

// [core#1861]: once `endOfInput()` has been called `needMoreInput()` returns `false`,
// so `NOT_AVAILABLE` asks for input that can never be fed; verify the non-blocking
// parsers do not return it in that state, for content that ends mid-token too.
class AsyncEndOfInputStateTest extends AsyncTestBase
{
    private final JsonFactory F = new JsonFactory();

    // Bytes per feed: small ones leave a token suspended across feeds; 1000 feeds all
    private final static int[] CHUNK_SIZES = { 1, 2, 3, 1000 };

    private final static String EMOJI = new String(Character.toChars(0x1F600));

    private final static byte[][] TRUNCATED = {
        utf8Bytes("[\"abc"), utf8Bytes("{\"a\":\"abc"), utf8Bytes("\"abc"),
        utf8Bytes("{\"abc"), utf8Bytes("[tru"), utf8Bytes("[123"), utf8Bytes("[1.5"),
        utf8Bytes("{\"a\":"), utf8Bytes("[1,"), utf8Bytes("[\"abc\\"),
        utf8Bytes("[\"abc\\u00"),
        // ends in the middle of a multi-byte UTF-8 character
        _dropLast("[\"abc"+UNICODE_2BYTES, 1),
        _dropLast("[\"abc"+UNICODE_3BYTES, 1),
        _dropLast("[\"abc"+UNICODE_3BYTES, 2),
        _dropLast("[\"abc"+EMOJI, 1),
        _dropLast("[\"abc"+EMOJI, 3),
        _dropLast("\"abc"+UNICODE_3BYTES, 1),
        _dropLast("{\"abc"+UNICODE_2BYTES, 1),
        _dropLast("{\"abc"+EMOJI, 1)
    };

    private final static String[] COMPLETE = {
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
                    assertThrows(StreamReadException.class,
                            () -> _readAll(doc, byteBuffer, chunk),
                            _desc(doc, byteBuffer, chunk));
                }
            }
        }
    }

    @Test
    void completeContentEndsWithoutNotAvailable() throws Exception
    {
        for (String str : COMPLETE) {
            final byte[] doc = utf8Bytes(str);
            final List<String> expected = _blockingTokens(doc);
            for (boolean byteBuffer : new boolean[] { false, true }) {
                for (int chunk : CHUNK_SIZES) {
                    assertEquals(expected, _readAll(doc, byteBuffer, chunk),
                            _desc(doc, byteBuffer, chunk));
                }
            }
        }
    }

    // Feeds the document in chunks, reading tokens after each one. `endOfInput()` is
    // called right after the last chunk is fed, before it is parsed, so the parser
    // runs out of input with `endOfInput()` already called.
    private List<String> _readAll(byte[] doc, boolean byteBuffer, int chunk)
    {
        final List<String> tokens = new ArrayList<>();
        try (JsonParser p = byteBuffer
                ? F.createNonBlockingByteBufferParser(ObjectReadContext.empty())
                : F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            NonBlockingInputFeeder feeder = p.nonBlockingInputFeeder();
            for (int offset = 0; ; offset += chunk) {
                final int end = Math.min(offset + chunk, doc.length);
                if (byteBuffer) {
                    ((ByteBufferFeeder) feeder).feedInput(ByteBuffer.wrap(doc, offset, end - offset));
                } else {
                    ((ByteArrayFeeder) feeder).feedInput(doc, offset, end);
                }
                final boolean last = (end == doc.length);
                if (last) {
                    feeder.endOfInput();
                }
                JsonToken t;
                while ((t = p.nextToken()) != JsonToken.NOT_AVAILABLE) {
                    if (t == null) {
                        assertTrue(last, () -> "Got null before endOfInput() for "+_desc(doc, byteBuffer, chunk));
                        return tokens;
                    }
                    tokens.add(_token(p, t));
                }
                assertFalse(last, () -> "Got NOT_AVAILABLE after endOfInput() for "+_desc(doc, byteBuffer, chunk));
            }
        }
    }

    private List<String> _blockingTokens(byte[] doc)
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

    // Token, with text for names and scalar values
    private static String _token(JsonParser p, JsonToken t) {
        return (t.isScalarValue() || t == JsonToken.PROPERTY_NAME)
                ? t + ":" + p.getString() : t.toString();
    }

    private static byte[] _dropLast(String doc, int byteCount) {
        byte[] b = utf8Bytes(doc);
        return Arrays.copyOf(b, b.length - byteCount);
    }

    private static String _desc(byte[] doc, boolean byteBuffer, int chunk) {
        return "'"+new String(doc, StandardCharsets.UTF_8)+"', byteBuffer="+byteBuffer+", chunk="+chunk;
    }
}

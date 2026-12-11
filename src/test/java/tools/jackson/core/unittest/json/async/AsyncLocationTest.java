package tools.jackson.core.unittest.json.async;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class AsyncLocationTest extends AsyncTestBase
{
    private final static JsonFactory DEFAULT_F = new JsonFactory();

    // for [core#531]
    @Test
    public void testLocationOffsets() throws Exception
    {
        JsonParser parser = DEFAULT_F.createNonBlockingByteArrayParser(ObjectReadContext.empty());
        ByteArrayFeeder feeder = (ByteArrayFeeder) parser.nonBlockingInputFeeder();

        byte[] input = utf8Bytes("[[[");

        feeder.feedInput(input, 2, 3);
        assertEquals(JsonToken.START_ARRAY, parser.nextToken());
        assertEquals(1, parser.currentLocation().getByteOffset());
        assertEquals(1, parser.currentTokenLocation().getByteOffset());
        assertEquals(1, parser.currentLocation().getLineNr());
        assertEquals(1, parser.currentTokenLocation().getLineNr());
        assertEquals(2, parser.currentLocation().getColumnNr());
        assertEquals(1, parser.currentTokenLocation().getColumnNr());

        feeder.feedInput(input, 0, 1);
        assertEquals(JsonToken.START_ARRAY, parser.nextToken());
        assertEquals(2, parser.currentLocation().getByteOffset());
        assertEquals(2, parser.currentTokenLocation().getByteOffset());
        assertEquals(1, parser.currentLocation().getLineNr());
        assertEquals(1, parser.currentTokenLocation().getLineNr());
        assertEquals(3, parser.currentLocation().getColumnNr());
        assertEquals(2, parser.currentTokenLocation().getColumnNr());
        parser.close();
    }

    /*
    /**********************************************************************
    /* [core#1412]: byte offsets must not depend on array offset of fed chunks
    /**********************************************************************
     */

    private static final byte[] JSON_1412 = utf8Bytes("[true]");

    record TokenAndByteOffsets(JsonToken token, long tokenByteOffset, long parserByteOffset) { }

    @Test
    void byteOffsetsIndependentOfFeeding() throws Exception
    {
        // Feed whole document at once from array offset zero
        final List<TokenAndByteOffsets> expected = _readFed(JSON_1412, 0, JSON_1412.length, false);
        // Feed one byte at a time from array offset zero (separate array per byte)
        assertEquals(expected, _readFed(JSON_1412, 0, 1, true));
        // Feed one byte at a time from non-zero array offset
        assertEquals(expected, _readFed(JSON_1412, 0, 1, false));
        // Feed whole document at once from non-zero array offset (preceded by a 0 byte)
        byte[] offsetByOne = new byte[JSON_1412.length + 1];
        System.arraycopy(JSON_1412, 0, offsetByOne, 1, JSON_1412.length);
        assertEquals(expected, _readFed(offsetByOne, 1, JSON_1412.length, false));
    }

    // Feeds content starting at `start` in chunks of `chunk` bytes (optionally
    // copied to separate arrays), reading available tokens after each chunk
    private static List<TokenAndByteOffsets> _readFed(byte[] doc, int start, int chunk,
            boolean copyArrays) throws Exception
    {
        List<TokenAndByteOffsets> result = new ArrayList<>();
        try (JsonParser parser = DEFAULT_F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            ByteArrayFeeder feeder = (ByteArrayFeeder) parser.nonBlockingInputFeeder();
            for (int i = start; i < doc.length; i += chunk) {
                final int end = Math.min(i + chunk, doc.length);
                if (copyArrays) {
                    byte[] temp = Arrays.copyOfRange(doc, i, end);
                    feeder.feedInput(temp, 0, temp.length);
                } else {
                    feeder.feedInput(doc, i, end);
                }
                if (end == doc.length) {
                    feeder.endOfInput();
                }
                JsonToken token;
                while ((token = parser.nextToken()) != JsonToken.NOT_AVAILABLE && token != null) {
                    result.add(new TokenAndByteOffsets(token,
                            parser.currentTokenLocation().getByteOffset(),
                            parser.currentLocation().getByteOffset()));
                }
            }
        }
        return result;
    }
}

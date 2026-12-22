package tools.jackson.core.unittest.json.async;

import java.io.*;
import java.util.Arrays;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncBinaryParseTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    private final static int[] SIZES = new int[] {
        1, 2, 3, 4, 5, 7, 11,
        90, 350, 1900, 6000, 19000, 65000,
        139000
    };

    // 10-Dec-2026, tatu: Sizes past 6000 (8000 chars, spanning multiple text buffer
    //   segments) exercise no new code paths with small reads: skip those for faster runs
    private final static int MAX_SIZE_FOR_SMALL_READS = 6000;

    // {padding, bytesPerRead}
    private final static int[][] READ_MODES = { { 1, Integer.MAX_VALUE }, { 0, 3 }, { 1, 1 } };

    @Test
    void rawAsRootValue() throws IOException
    {
        for (int[] mode : READ_MODES) {
            for (int size : _sizes(mode[1])) {
                byte[] binary = _generateData(size);
                byte[] doc = _generate(g -> g.writeBinary(binary), size);

                AsyncReaderWrapper p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                // JSON has no native binary type so
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(binary, p.getBinaryValue());
                assertNull(p.nextToken());
                p.close();

                // and second time around, skipping
                p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertNull(p.nextToken());
                p.close();
            }
        }
    }

    @Test
    void rawAsArray() throws IOException
    {
        for (int[] mode : READ_MODES) {
            for (int size : _sizes(mode[1])) {
                byte[] binary = _generateData(size);
                byte[] doc = _generate(g -> {
                    g.writeStartArray();
                    g.writeBinary(binary);
                    g.writeNumber(1); // just to verify there's no overrun
                    g.writeEndArray();
                }, size);

                AsyncReaderWrapper p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(binary, p.getBinaryValue());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(1, p.getIntValue());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
                p.close();

                // and second time around, skipping
                p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
                p.close();
            }
        }
    }

    @Test
    void rawAsObject() throws IOException
    {
        for (int[] mode : READ_MODES) {
            for (int size : _sizes(mode[1])) {
                byte[] data = _generateData(size);
                byte[] doc = _generate(g -> {
                    g.writeStartObject();
                    g.writeName("binary");
                    g.writeBinary(data);
                    g.writeEndObject();
                }, size);

                AsyncReaderWrapper p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals("binary", p.currentName());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                byte[] result = p.getBinaryValue();
                assertArrayEquals(data, result);

                // also, via different accessor
                ByteArrayOutputStream bytes = new ByteArrayOutputStream(result.length);
                assertEquals(result.length, p.parser().readBinaryValue(bytes));
                assertArrayEquals(data, bytes.toByteArray());

                assertToken(JsonToken.END_OBJECT, p.nextToken());
                assertNull(p.nextToken());
                p.close();

                // and second time around, skipping
                p = asyncForBytes(JSON_F, mode[1], doc, mode[0]);
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
                assertNull(p.nextToken());
                p.close();
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private static int[] _sizes(int bytesPerRead)
    {
        if (bytesPerRead > MAX_SIZE_FOR_SMALL_READS) {
            return SIZES;
        }
        return Arrays.stream(SIZES).filter(s -> s <= MAX_SIZE_FOR_SMALL_READS).toArray();
    }

    private static byte[] _generate(Consumer<JsonGenerator> writer, int size)
    {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(size+10);
        try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), bo)) {
            writer.accept(g);
        }
        return bo.toByteArray();
    }

    private static byte[] _generateData(int size)
    {
        byte[] result = new byte[size];
        for (int i = 0; i < size; ++i) {
            result[i] = (byte) (i % 255);
        }
        return result;
    }
}

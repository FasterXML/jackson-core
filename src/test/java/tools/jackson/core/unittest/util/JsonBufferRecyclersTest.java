package tools.jackson.core.unittest.util;

import java.io.StringWriter;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.JsonRecyclerPools;
import tools.jackson.core.util.RecyclerPool;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Basic testing for [core#1064] wrt usage by `JsonParser` / `JsonGenerator`
// (wrt simple reads/writes working without issues)
class JsonBufferRecyclersTest extends JacksonCoreTestBase
{
    static Stream<Arguments> pools() {
        return Stream.of(
                _pool("threadLocal", JsonRecyclerPools::threadLocalPool, null, -1, -1),
                _pool("nonRecycling", JsonRecyclerPools::nonRecyclingPool, null, 0, 0),
                _pool("concurrentDeque", JsonRecyclerPools::newConcurrentDequePool,
                        JsonRecyclerPools.sharedConcurrentDequePool(), 0, 1),
                _pool("bounded", () -> JsonRecyclerPools.newBoundedPool(5),
                        JsonRecyclerPools.sharedBoundedPool(), 0, 1),
                _pool("stripedArray", () -> JsonRecyclerPools.newStripedArrayPool(5),
                        JsonRecyclerPools.sharedStripedArrayPool(), 0, 1),
                // Platform threads use per-thread leave-in, not the shared slots
                _pool("hybrid", () -> JsonRecyclerPools.newHybridPool(5),
                        JsonRecyclerPools.sharedHybridPool(), 0, 0)
        );
    }

    // Expected pooled counts are for the new pool, before and after use
    private static Arguments _pool(String name, Supplier<RecyclerPool<BufferRecycler>> newPool,
            RecyclerPool<BufferRecycler> sharedPool, int expSizeBefore, int expSizeAfter) {
        return Arguments.of(name, newPool, sharedPool, expSizeBefore, expSizeAfter);
    }

    // Each of parser, generator and copy gets a fresh pool, to check pooled counts
    @ParameterizedTest(name = "{0}")
    @MethodSource("pools")
    void readAndWriteWithPool(String name, Supplier<RecyclerPool<BufferRecycler>> newPool,
            RecyclerPool<BufferRecycler> sharedPool, int expSizeBefore, int expSizeAfter)
        throws Exception
    {
        _testParser(newPool.get(), expSizeBefore, expSizeAfter);
        _testGenerator(newPool.get(), expSizeBefore, expSizeAfter);
        _testCopy(newPool.get());
        if (sharedPool != null) {
            _testParser(sharedPool, null, null);
            _testGenerator(sharedPool, null, null);
            _testCopy(sharedPool);
        }
    }

    private void _testParser(RecyclerPool<BufferRecycler> pool,
            Integer expSizeBefore, Integer expSizeAfter) throws Exception
    {
        JsonFactory jsonF = JsonFactory.builder()
                .recyclerPool(pool)
                .build();
        if (expSizeBefore != null) {
            assertEquals(expSizeBefore, pool.pooledCount());
        }

        JsonParser p = jsonF.createParser(ObjectReadContext.empty(),
                """
                        {"a":123,"b":"foobar"}""");

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(123, p.getIntValue());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("foobar", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        p.close();

        if (expSizeAfter != null) {
            assertEquals(expSizeAfter, pool.pooledCount());
        }

        // Second close() must not release the recycler again
        p.close();

        if (expSizeAfter != null) {
            assertEquals(expSizeAfter, pool.pooledCount());
        }
    }

    private void _testGenerator(RecyclerPool<BufferRecycler> pool,
            Integer expSizeBefore, Integer expSizeAfter) throws Exception
    {
        JsonFactory jsonF = JsonFactory.builder()
                .recyclerPool(pool)
                .build();

        if (expSizeBefore != null) {
            assertEquals(expSizeBefore, pool.pooledCount());
        }

        StringWriter w = new StringWriter();
        JsonGenerator g = jsonF.createGenerator(ObjectWriteContext.empty(), w);
        try (g) {
            g.writeStartObject();
            g.writeNumberProperty("a", -42);
            g.writeStringProperty("b", "barfoo");
            g.writeEndObject();
        }

        if (expSizeAfter != null) {
            assertEquals(expSizeAfter, pool.pooledCount());
        }

        // Second close() must not release the recycler again
        g.close();

        if (expSizeAfter != null) {
            assertEquals(expSizeAfter, pool.pooledCount());
        }

        assertEquals("""
                {"a":-42,"b":"barfoo"}""", w.toString());
    }

    private void _testCopy(RecyclerPool<BufferRecycler> pool) throws Exception
    {
        JsonFactory jsonF = JsonFactory.builder()
                .recyclerPool(pool)
                .build();

        final String DOC = """
                {"a":123,"b":"foobar"}""";
        JsonParser p = jsonF.createParser(ObjectReadContext.empty(), DOC);
        StringWriter w = new StringWriter();
        JsonGenerator g = jsonF.createGenerator(ObjectWriteContext.empty(), w);

        while (p.nextToken() != null) {
            g.copyCurrentEvent(p);
        }

        p.close();
        g.close();

        assertEquals(DOC, w.toString());
    }
}

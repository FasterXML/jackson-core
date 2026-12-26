package com.fasterxml.jackson.core.sym;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.sym.SymbolTableSpilloverMergeTest.SymbolCountingJsonFactory;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Some unit tests to try to exercise part of parser code that
 * deals with symbol (table) management.
 *<p>
 * Note that the problem does not necessarily affect code at or
 * after Jackson 2.6, since hash calculation algorithm has been
 * completely changed. It may still be relevant for character-backed
 * sources, however.
 */
public class TestHashCollisionChars
    extends JUnit5TestBase
{
    @Test
    void readerCollisions() throws Exception
    {
        // First: attempt with exceptions turned on; should catch an exception
        SymbolCountingJsonFactory f = new SymbolCountingJsonFactory(
                (JsonFactoryBuilder) JsonFactory.builder()
                    .enable(JsonFactory.Feature.FAIL_ON_SYMBOL_HASH_OVERFLOW));
        // 25-Dec-2026, pjfanning: [core#1937] colliding names now differ by seed
        try (JsonParser p = f.createParser(_collidingDoc(f.charSymbolSeed()))) {
            while (p.nextToken() != null) {
                ;
            }
            fail("Should have failed");
        } catch (IOException e) {
            verifyException(e, "hash collision");
        }

        // but then without feature, should pass
        f = new SymbolCountingJsonFactory(
                (JsonFactoryBuilder) JsonFactory.builder()
                    .disable(JsonFactory.Feature.FAIL_ON_SYMBOL_HASH_OVERFLOW));
        try (JsonParser p = f.createParser(_collidingDoc(f.charSymbolSeed()))) {
            while (p.nextToken() != null) {
                ;
            }
        }
    }

    private String _collidingDoc(int seed)
    {
        return new String(SymbolTableSpilloverMergeTest._doc(
                SymbolTableSpilloverMergeTest.charCollidingNames(seed, "x", 1296)),
                StandardCharsets.UTF_8);
    }
}

package com.fasterxml.jackson.core.sym;

import java.io.IOException;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.sym.SymbolTableSpilloverMergeTest.SymbolCountingJsonFactory;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests handling of symbol table hash collision overflow for char-backed sources.
 */
public class TestHashCollisionChars
    extends JUnit5TestBase
{
    @Test
    void readerCollisions() throws Exception
    {
        // First: attempt with exceptions turned on; should catch an exception
        try {
            _parseColliding(true);
            fail("Should have failed");
        } catch (IOException e) {
            verifyException(e, "hash collision");
        }
        // but then without feature, should pass
        _parseColliding(false);
    }

    private void _parseColliding(boolean failOnOverflow) throws IOException
    {
        final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory(new JsonFactoryBuilder()
                .configure(JsonFactory.Feature.FAIL_ON_SYMBOL_HASH_OVERFLOW, failOnOverflow));
        final byte[] doc = SymbolTableSpilloverMergeTest._doc(
                SymbolTableSpilloverMergeTest.charCollidingNames(f.charSymbolSeed(), "x", 1296));
        try (JsonParser p = createParser(f, MODE_READER, doc)) {
            while (p.nextToken() != null) {
                ;
            }
        }
    }
}

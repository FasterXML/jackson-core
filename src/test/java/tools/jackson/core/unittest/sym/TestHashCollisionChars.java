package tools.jackson.core.unittest.sym;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.sym.SymbolTableSpilloverMergeTest.SymbolCountingJsonFactory;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests handling of symbol table hash collision overflow for char-backed sources.
 */
public class TestHashCollisionChars
    extends JacksonCoreTestBase
{
    @Test
    void readerCollisions() throws Exception
    {
        // First: attempt with exceptions turned on; should catch an exception
        try {
            _parseColliding(true);
            fail("Should have failed");
        } catch (JacksonException e) {
            verifyException(e, "Longest collision chain in symbol table");
            verifyException(e, "suspect a DoS attack");
        }
        // but then without feature, should pass
        _parseColliding(false);
    }

    private void _parseColliding(boolean failOnOverflow)
    {
        final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory(JsonFactory.builder()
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

package tools.jackson.core.unittest.constraints;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.exc.StreamConstraintsException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

// Overrides JVM-wide defaults: must not run concurrently with other tests
@Isolated
class StreamConstraintsDefaultsTest
{
    @Test
    void overrideReadDefaults() {
        final long maxDocLen = 10_000_000L;
        final int numLen = 1234;
        final int strLen = 12345;
        final int depth = 123;
        final int nameLen = 2000;
        final int bigDecimalScale = 500;
        StreamReadConstraints constraints = StreamReadConstraints.builder()
                .maxDocumentLength(maxDocLen)
                .maxNumberLength(numLen)
                .maxStringLength(strLen)
                .maxNameLength(nameLen)
                .maxNestingDepth(depth)
                .maxBigDecimalScale(bigDecimalScale)
                .build();
        try {
            StreamReadConstraints.overrideDefaultStreamReadConstraints(constraints);
            assertEquals(maxDocLen, StreamReadConstraints.defaults().getMaxDocumentLength());
            assertEquals(depth, StreamReadConstraints.defaults().getMaxNestingDepth());
            assertEquals(strLen, StreamReadConstraints.defaults().getMaxStringLength());
            assertEquals(nameLen, StreamReadConstraints.defaults().getMaxNameLength());
            assertEquals(numLen, StreamReadConstraints.defaults().getMaxNumberLength());
            assertEquals(bigDecimalScale, StreamReadConstraints.defaults().getMaxBigDecimalScale());
        } finally {
            StreamReadConstraints.overrideDefaultStreamReadConstraints(null);
            assertEquals(StreamReadConstraints.DEFAULT_MAX_DOC_LEN,
                    StreamReadConstraints.defaults().getMaxDocumentLength());
            assertEquals(StreamReadConstraints.DEFAULT_MAX_DEPTH,
                    StreamReadConstraints.defaults().getMaxNestingDepth());
            assertEquals(StreamReadConstraints.DEFAULT_MAX_STRING_LEN,
                    StreamReadConstraints.defaults().getMaxStringLength());
            assertEquals(StreamReadConstraints.DEFAULT_MAX_NAME_LEN,
                    StreamReadConstraints.defaults().getMaxNameLength());
            assertEquals(StreamReadConstraints.DEFAULT_MAX_NUM_LEN,
                    StreamReadConstraints.defaults().getMaxNumberLength());
            assertEquals(StreamReadConstraints.DEFAULT_MAX_BIG_DECIMAL_SCALE,
                    StreamReadConstraints.defaults().getMaxBigDecimalScale());
        }
    }

    @Test
    void overrideWriteDefaults() {
        final int depth = 123;
        StreamWriteConstraints constraints = StreamWriteConstraints.builder()
                .maxNestingDepth(depth)
                .build();
        try {
            StreamWriteConstraints.overrideDefaultStreamWriteConstraints(constraints);
            assertEquals(depth, StreamWriteConstraints.defaults().getMaxNestingDepth());
        } finally {
            StreamWriteConstraints.overrideDefaultStreamWriteConstraints(null);
            assertEquals(StreamWriteConstraints.DEFAULT_MAX_DEPTH,
                    StreamWriteConstraints.defaults().getMaxNestingDepth());
        }
    }

    // [core#1715]: accessor for maximum BigInteger (BigDecimal) scale magnitude
    @Test
    void maxBigIntegerScale() throws Exception
    {
        final StreamReadConstraints constraints = StreamReadConstraints.defaults();
        final int limit = constraints.getMaxBigIntegerScale();

        assertEquals(100_000, limit);

        // Within limit (both signs) must pass:
        constraints.validateBigIntegerScale(limit);
        constraints.validateBigIntegerScale(-limit);

        // But just past it must fail, and message should refer to the accessor.
        // Note: `Integer.MIN_VALUE` included since `Math.abs()` of it is negative
        for (int scale : new int[] { limit + 1, -(limit + 1),
                Integer.MAX_VALUE, Integer.MIN_VALUE }) {
            try {
                constraints.validateBigIntegerScale(scale);
                fail("Should not pass, scale "+scale);
            } catch (StreamConstraintsException e) {
                final String msg = e.getMessage();
                assertTrue(msg.contains("BigDecimal scale ("+scale+")"),
                        "Unexpected message: "+msg);
                assertTrue(msg.contains("StreamReadConstraints.getMaxBigIntegerScale()"),
                        "Unexpected message: "+msg);
            }
        }
    }
}

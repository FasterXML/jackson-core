package tools.jackson.core.unittest.constraints;

import org.junit.jupiter.api.Test;
import tools.jackson.core.JsonParser;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.unittest.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Unit test(s) for verifying handling of new (in 2.15) StreamReadConstraints
 * wrt maximum nesting depth.
 */
class DeeplyNestedContentReadTest
    extends JacksonCoreTestBase
{
    private final static int MAX_NESTING = StreamReadConstraints.DEFAULT_MAX_DEPTH;

    // [core#1553]: also via DataInput
    @Test
    void deepNesting() throws Exception
    {
        // only needs to be one more
        final String[] docs = { createDeepNestedDoc(MAX_NESTING + 1),
                "[".repeat(MAX_NESTING + 1) + "]".repeat(MAX_NESTING + 1) };
        for (String doc : docs) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(mode, doc)) {
                    _testDeepNesting(p);
                }
            }
        }
    }

    private void _testDeepNesting(JsonParser p) throws Exception
    {
        try {
            while (p.nextToken() != null) { }
            fail("expected StreamConstraintsException");
        } catch (StreamConstraintsException e) {
            assertThat(e.getMessage())
                .startsWith("Document nesting depth ("+
                        (MAX_NESTING+1)+") exceeds the maximum allowed ("+
                        MAX_NESTING+", from `StreamReadConstraints.getMaxNestingDepth()`)");
        }
    }

    private String createDeepNestedDoc(final int depth) {
        StringBuilder sb = new StringBuilder();
        sb.append("[");
        for (int i = 0; i < depth; i++) {
            sb.append("{ \"a\": [");
        }
        sb.append(" \"val\" ");
        for (int i = 0; i < depth; i++) {
            sb.append("]}");
        }
        sb.append("]");
        return sb.toString();
    }
}

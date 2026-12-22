package tools.jackson.core.unittest.write;

import java.io.StringWriter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.JsonGeneratorDelegate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonGenerator#writeComment(String)} and
 * {@link JsonGenerator#canWriteComments()} default implementations
 * and delegation.
 */
class WriteCommentTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory JSON_F = sharedStreamFactory();

    // Verify that JSON generator does not support comments, nor does
    // delegate (which forwards calls to underlying generator); also for null comment
    @Test
    void noCommentSupportForJson() throws Exception
    {
        try (JsonGenerator g0 = JSON_F.createGenerator(ObjectWriteContext.empty(), new StringWriter())) {
            assertFalse(g0.canWriteComments());
            JsonGeneratorDelegate del = new JsonGeneratorDelegate(g0);
            assertFalse(del.canWriteComments());
            for (JsonGenerator gen : new JsonGenerator[] { g0, del }) {
                for (String comment : new String[] { "a comment", null }) {
                    try {
                        gen.writeComment(comment);
                        fail("Should not pass");
                    } catch (UnsupportedOperationException e) {
                        verifyException(e, "does not support writing Comments");
                    }
                }
            }
        }
    }

    // Verify writeComment returns delegate itself (not the underlying generator)
    @Test
    void delegateWriteCommentReturnValue() throws Exception
    {
        // Use a custom delegate that overrides to succeed
        StringWriter sw = new StringWriter();
        try (JsonGenerator g0 = JSON_F.createGenerator(ObjectWriteContext.empty(), sw)) {
            JsonGeneratorDelegate del = new JsonGeneratorDelegate(g0) {
                @Override
                public JsonGenerator writeComment(String comment) {
                    // no-op: just test return value
                    return this;
                }
            };
            assertSame(del, del.writeComment("test"));
            del.close();
        }
    }
}

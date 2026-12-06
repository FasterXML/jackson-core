package tools.jackson.core.unittest.read;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.json.async.NonBlockingByteArrayJsonParser;
import tools.jackson.core.unittest.JacksonCoreTestBase;

// for [core#633]: optionally allow Record-Separator ctrl char
class NonStandardAllowRSTest
    extends JacksonCoreTestBase
{
    @Test
    void recordSeparatorEnabled() throws Exception {
        doRecordSeparationTest(true);
    }

    @Test
    void recordSeparatorDisabled() throws Exception {
        doRecordSeparationTest(false);
    }

    // Testing record separation for all parser implementations
    private void doRecordSeparationTest(boolean recordSeparation) throws Exception {
        String contents = "{\"key\":true}\u001E";
        JsonFactory factory = JsonFactory.builder()
                .configure(JsonReadFeature.ALLOW_RS_CONTROL_CHAR, recordSeparation)
                .build();
        try (JsonParser parser = factory.createParser(ObjectReadContext.empty(), contents)) {
            verifyRecordSeparation(parser, recordSeparation);
        }
        try (JsonParser parser = factory.createParser(ObjectReadContext.empty(), new StringReader(contents))) {
            verifyRecordSeparation(parser, recordSeparation);
        }
        try (JsonParser parser = factory.createParser(ObjectReadContext.empty(), contents.getBytes(StandardCharsets.UTF_8))) {
            verifyRecordSeparation(parser, recordSeparation);
        }
        try (NonBlockingByteArrayJsonParser parser = (NonBlockingByteArrayJsonParser)
                factory.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            byte[] data = contents.getBytes(StandardCharsets.UTF_8);
            parser.feedInput(data, 0, data.length);
            parser.endOfInput();
            verifyRecordSeparation(parser, recordSeparation);
        }
    }

    // Record Separator that only gets read after the leading white space run has
    // already filled (and exhausted) the input buffer
    @Test
    void recordSeparatorAcrossBufferBoundary() throws Exception {
        final JsonFactory factory = JsonFactory.builder()
                .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
                .build();
        // Long enough to span the default 8000 char/byte input buffer
        final String contents = "{\"a\":1}" + " ".repeat(9000) + "\u001E{\"b\":2}";

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(factory, mode, contents)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertEquals("a", p.nextName());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertToken(JsonToken.END_OBJECT, p.nextToken());

                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertEquals("b", p.nextName());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    // Record Separator preceded by other white space, split by a buffer boundary
    @Test
    void recordSeparatorAfterSplitWhitespace() throws Exception {
        final JsonFactory factory = JsonFactory.builder()
                .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
                .build();

        for (String ws : new String[] { " ", "\n", "\t", "\u001E" }) {
            final String contents = "{}" + ws + "\u001E";
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(factory, mode, contents)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    assertNull(p.nextToken());
                }
            }
        }
    }

    // ... but Record Separator directly after a comment is still not accepted,
    // same as before (see [core#1795]); also when the comment itself is only
    // reached past a buffer boundary [core#1862]
    @Test
    void recordSeparatorAfterCommentFails() throws Exception {
        final JsonFactory factory = JsonFactory.builder()
                .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
                .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
                .build();

        for (String ws : new String[] { "", " ".repeat(9000) }) {
            final String contents = "{}" + ws + "/*comment*/\u001E";
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(factory, mode, contents)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    p.nextToken();
                    fail("Should have thrown an exception (ws length "+ws.length()+", mode "+mode+")");
                } catch (StreamReadException e) {
                    verifyException(e, "Illegal character ((CTRL-CHAR");
                }
            }
        }
    }

    private void verifyRecordSeparation(JsonParser parser, boolean recordSeparation) throws Exception {
        try {
            assertToken(JsonToken.START_OBJECT, parser.nextToken());
            String field1 = parser.nextName();
            assertEquals("key", field1);
            assertToken(JsonToken.VALUE_TRUE, parser.nextToken());
            assertToken(JsonToken.END_OBJECT, parser.nextToken());
            parser.nextToken(); // RS token
            if (!recordSeparation) {
                fail("Should have thrown an exception");
            }
        } catch (StreamReadException e) {
            if (!recordSeparation) {
                verifyException(e, "Illegal character ((CTRL-CHAR");
                verifyException(e, "consider enabling `JsonReadFeature.ALLOW_RS_CONTROL_CHAR`");
            } else {
                throw e;
            }
        }
    }    
}

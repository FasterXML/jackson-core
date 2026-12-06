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
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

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

    // [core#1862]: Record Separator, if enabled, is accepted wherever TAB is: in
    // white space within Arrays/Objects, after root-level numbers, in and after
    // comments; also when reached only past an input buffer boundary
    private final static String[] RS_IN_WS_DOCS = {
        "\u001E[\u001E1\u001E,\u001E{\u001E\"a\"\u001E:\u001E2\u001E}\u001E]\u001E",
        "1\u001E2\u001E",
        "[1]/*c*/\u001E[2]/*c*/\u001E",
        "[1,/*c*/\u001E{\"a\"/*c*/\u001E:/*c*/\u001E2}]",
        "[1]#c\n\u001E[2]",
        "[1/*\u001E*/,2//\u001E\n]#\u001E\n",
    };

    private final JsonFactory RS_COMMENTS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_YAML_COMMENTS)
            .build();

    private final JsonFactory COMMENTS_F = RS_COMMENTS_F.rebuild()
            .disable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
            .build();

    @Test
    void recordSeparatorAllowedInAnyWhitespace() throws Exception {
        for (String pad : new String[] { "", " ".repeat(9000) }) {
            for (String doc : RS_IN_WS_DOCS) {
                final String contents = doc.replace("\u001E", pad + "\u001E");
                final String expTokens = _tokens(COMMENTS_F, MODE_READER, contents.replace('\u001E', ' '));
                for (int mode : ALL_MODES) {
                    assertEquals(expTokens, _tokens(RS_COMMENTS_F, mode, contents),
                            "mode " + mode + ", doc: " + doc);
                }
                // also with RS (in white space and in comments) split across feed boundaries
                for (int bytesPerFeed : new int[] { 1, 3, Integer.MAX_VALUE }) {
                    assertEquals(expTokens, _asyncTokens(RS_COMMENTS_F, contents, bytesPerFeed),
                            "async (" + bytesPerFeed + " bytes per feed), doc: " + doc);
                }
            }
        }
    }

    @Test
    void recordSeparatorRejectedInAnyWhitespaceIfDisabled() throws Exception {
        for (String doc : RS_IN_WS_DOCS) {
            for (int mode : ALL_MODES) {
                try {
                    _tokens(COMMENTS_F, mode, doc);
                    fail("Should have thrown an exception (mode " + mode + ", doc: " + doc + ")");
                } catch (StreamReadException e) {
                    verifyException(e, "(CTRL-CHAR, code 30)");
                }
            }
            try {
                _asyncTokens(COMMENTS_F, doc, 1);
                fail("Should have thrown an exception (async, doc: " + doc + ")");
            } catch (StreamReadException e) {
                verifyException(e, "(CTRL-CHAR, code 30)");
            }
        }
    }

    private String _tokens(JsonFactory f, int mode, String doc) throws Exception {
        try (JsonParser p = createParser(f, mode, doc)) {
            return _tokens(p);
        }
    }

    private String _asyncTokens(JsonFactory f, String doc, int bytesPerFeed) throws Exception {
        try (AsyncReaderWrapper r = AsyncTestBase.asyncForBytes(f, bytesPerFeed,
                doc.getBytes(StandardCharsets.UTF_8), 0)) {
            StringBuilder sb = new StringBuilder();
            JsonToken t;
            while ((t = r.nextToken()) != null) {
                sb.append(t).append(':').append(r.currentText()).append(' ');
            }
            return sb.toString();
        }
    }

    private String _tokens(JsonParser p) throws Exception {
        StringBuilder sb = new StringBuilder();
        JsonToken t;
        while ((t = p.nextToken()) != null) {
            sb.append(t).append(':').append(p.getString()).append(' ');
        }
        return sb.toString();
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

package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for verifying that support for (non-standard) comments
 * works as expected.
 */
class AsyncCommentParsingTest extends AsyncTestBase
{
    private final static JsonFactory DEFAULT_F = new JsonFactory();

    private final static JsonFactory JAVA_COMMENTS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .build();

    private final static JsonFactory YAML_COMMENTS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_YAML_COMMENTS)
            .build();

    private final static JsonFactory ALL_COMMENTS_F = JAVA_COMMENTS_F.rebuild()
            .enable(JsonReadFeature.ALLOW_YAML_COMMENTS)
            .build();

    private final static int[] BYTES_PER_READ = { 99, 3, 1 };

    final static String DOC_WITH_SLASHSTAR_COMMENT =
        "[ /* comment:\n ends here */ 1 /* one more ok to have \"unquoted\"  */ ]"
        ;

    final static String DOC_WITH_SLASHSLASH_COMMENT =
        "[ // comment...\n 1 \r  // one more, not array: []   \n ]"
        ;

    @Test
    void commentsDisabled() throws Exception
    {
        for (String doc : new String[] { DOC_WITH_SLASHSTAR_COMMENT, DOC_WITH_SLASHSLASH_COMMENT }) {
            try (AsyncReaderWrapper p = _createParser(DEFAULT_F, doc, 3)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                p.nextToken();
                fail("Expected exception for unrecognized comment");
            } catch (StreamReadException je) {
                // Should have something denoting that user may want to enable 'ALLOW_COMMENTS'
                verifyException(je, "ALLOW_COMMENTS");
            }
        }
    }

    @Test
    void commentsEnabled() throws Exception
    {
        for (String doc : new String[] { DOC_WITH_SLASHSTAR_COMMENT, DOC_WITH_SLASHSLASH_COMMENT }) {
            for (int bytesPerRead : BYTES_PER_READ) {
                try (AsyncReaderWrapper p = _createParser(JAVA_COMMENTS_F, doc, bytesPerRead)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(1, p.getIntValue());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                }
            }
        }
    }

    @Test
    void cCommentsWithUTF8() throws Exception
    {
        final String JSON = "/* \u00a9 2099 Yoyodyne Inc. */\n [ \"bar? \u00a9\" ]\n";

        for (int bytesPerRead : new int[] { 99, 5, 3, 2, 1 }) {
            // should basically just stream through
            try (AsyncReaderWrapper p = _createParser(JAVA_COMMENTS_F, JSON, bytesPerRead)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    @Test
    void yamlCommentsEnabled() throws Exception
    {
        for (int bytesPerRead : BYTES_PER_READ) {
            _testYAMLComments(YAML_COMMENTS_F, bytesPerRead);
            _testCommentsBeforePropValue(YAML_COMMENTS_F, "# foo\n", bytesPerRead);
            _testCommentsBetweenArrayValues(YAML_COMMENTS_F, "# foo\n", bytesPerRead);
        }
    }

    @Test
    void javaCommentsEnabled() throws Exception {
        for (int bytesPerRead : BYTES_PER_READ) {
            _testCommentsBeforePropValue(JAVA_COMMENTS_F, "/* foo */\n", bytesPerRead);
            _testCommentsBeforePropValue(JAVA_COMMENTS_F, "// foo\n", bytesPerRead);
        }
    }

    // 09-Oct-2026, tatu: consecutive comments used to lead to excessive recursion
    //   (only possible with all of them available, i.e. when fed all at once)
    @Test
    void manyConsecutiveComments() throws Exception
    {
        for (String comment : new String[] { "/**/", "/* x */ ", "//\n", "#\n" }) {
            // 10-Dec-2026, tatu: Small feeds can not recurse deeply; fewer comments
            //   suffice to cover resuming at all offsets, for faster test runs
            for (int[] params : new int[][] { { 7, 100 }, { Integer.MAX_VALUE, 100_000 } }) {
                final String c = comment.repeat(params[1]);
                final String doc = c+"{"+c+"\"a\""+c+":"+c+"["+c+"1"+c+","+c+"2"+c+"]"+c+"}"+c;
                try (AsyncReaderWrapper p = _createParser(ALL_COMMENTS_F, doc, params[0])) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals("a", p.currentName());
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(1, p.getIntValue());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(2, p.getIntValue());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    assertNull(p.nextToken());
                }
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _testCommentsBeforePropValue(JsonFactory f,
            String comment, int bytesPerRead) throws Exception
    {
        for (String arg : new String[] {
                ":%s123",
                " :%s123",
                "\t:%s123",
                ": %s123",
                ":\t%s123",
        }) {
            final String DOC = "{\"abc\"" + String.format(arg, comment) + "}";
            try (AsyncReaderWrapper p = _createParser(f, DOC, bytesPerRead)) {
                assertEquals(JsonToken.START_OBJECT, p.nextToken());
                assertEquals(JsonToken.PROPERTY_NAME, p.nextToken(), DOC);
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken(), DOC);
                assertEquals(123, p.getIntValue());
                assertEquals(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    private void _testCommentsBetweenArrayValues(JsonFactory f,
            String comment, int bytesPerRead) throws Exception
    {
        for (String tmpl : new String[] {
                "%s,",
                " %s,",
                "\t%s,",
                "%s ,",
                "%s\t,",
                " %s ,",
                "\t%s\t,",
                "\n%s,",
                "%s\n,",
        }) {
            final String DOC = "[1" + String.format(tmpl, comment) + "2]";
            try (AsyncReaderWrapper p = _createParser(f, DOC, bytesPerRead)) {
                assertEquals(JsonToken.START_ARRAY, p.nextToken());
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken(), DOC);
                assertEquals(1, p.getIntValue());
                assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken(), DOC);
                assertEquals(2, p.getIntValue());
                assertEquals(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    private void _testYAMLComments(JsonFactory f, int bytesPerRead) throws Exception
    {
        final String DOC = "# foo\n"
                +" {\"a\" # xyz\n"
                +" : # foo\n"
                +" 1, # more\n"
                +"\"b\": [ \n"
                +" #all!\n"
                +" 3 #yay!\n"
                +"] # foobar\n"
                +"} # x"
                ;
        try (AsyncReaderWrapper p = _createParser(f, DOC, bytesPerRead)) {
            assertEquals(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("a", p.currentName());
            assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(1, p.getIntValue());
            assertEquals(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("b", p.currentName());
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(3, p.getIntValue());
            assertEquals(JsonToken.END_ARRAY, p.nextToken());
            assertEquals(JsonToken.END_OBJECT, p.nextToken());
            assertNull(p.nextToken());
        }
    }

    private AsyncReaderWrapper _createParser(JsonFactory f, String doc, int bytesPerRead)
    {
        return asyncForBytes(f, bytesPerRead, _jsonDoc(doc), 0);
    }
}

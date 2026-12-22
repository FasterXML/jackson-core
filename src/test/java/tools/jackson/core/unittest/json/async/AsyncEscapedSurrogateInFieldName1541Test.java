package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Async parser tests for [jackson-core#1541]: JSON-escaped surrogate pairs
 * in field names; and [jackson-core#1581]: same for ByteBuffer-backed parser.
 */
class AsyncEscapedSurrogateInFieldName1541Test extends AsyncTestBase
{
    private final static JsonFactory FACTORY = new JsonFactory();

    private final static JsonFactory APOS_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    // U+1F44D THUMBS UP SIGN (UTF-8: F0 9F 91 8D)
    private static final String THUMBS_UP = "\uD83D\uDC4D";

    // U+1D11E MUSICAL SYMBOL G CLEF (UTF-8: F0 9D 84 9E)
    private static final String G_CLEF = "\uD834\uDD1E";

    // Escaped form of surrogate pairs for use in JSON
    private static final String ESC_THUMBS = "\\ud83d\\udc4d";
    private static final String ESC_GCLEF = "\\ud834\\udd1e";

    // 1-byte-at-a-time exercises the slow (split escape) path;
    // 100-byte reads exercise the fast (inline) path
    @ParameterizedTest
    @EnumSource(AsyncInput.class)
    void nameVariations(AsyncInput in) throws Exception
    {
        for (int bytesPerRead : new int[] { 1, 2, 3, 7, 100 }) {
            // Prefix lengths 0-5 (varying quad offset when escape is hit)
            for (String prefix : new String[] { "", "a", "ab", "abc", "abcd", "abcde" }) {
                _testFieldName(in, FACTORY, '"', bytesPerRead, prefix + ESC_THUMBS, prefix + THUMBS_UP);
            }
            // Suffix after surrogate pair
            _testFieldName(in, FACTORY, '"', bytesPerRead, ESC_THUMBS + "z", THUMBS_UP + "z");
            // Sandwiched: ASCII + surrogate + ASCII
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    "x" + ESC_THUMBS + "y", "x" + THUMBS_UP + "y");
            // Two consecutive surrogate pairs
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    ESC_THUMBS + ESC_THUMBS, THUMBS_UP + THUMBS_UP);
            // Two different supplementary characters
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    ESC_THUMBS + ESC_GCLEF, THUMBS_UP + G_CLEF);
            // Different supplementary character alone
            _testFieldName(in, FACTORY, '"', bytesPerRead, ESC_GCLEF, G_CLEF);
            // Long prefix (>12 bytes)
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    "abcdefghijklm" + ESC_THUMBS, "abcdefghijklm" + THUMBS_UP);
            // Long prefix + suffix
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    "abcdefghijklm" + ESC_THUMBS + "n", "abcdefghijklm" + THUMBS_UP + "n");
            // Long name with surrogate in the middle and more ASCII after
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    "abcdefgh" + ESC_THUMBS + "ijklmnop", "abcdefgh" + THUMBS_UP + "ijklmnop");
            // Long name with multiple different surrogates
            _testFieldName(in, FACTORY, '"', bytesPerRead,
                    "abcdefgh" + ESC_THUMBS + "ij" + ESC_GCLEF + "klmn",
                    "abcdefgh" + THUMBS_UP + "ij" + G_CLEF + "klmn");
        }
    }

    // Apostrophe-quoted field names
    @ParameterizedTest
    @EnumSource(AsyncInput.class)
    void nameVariationsApos(AsyncInput in) throws Exception
    {
        for (int bytesPerRead : new int[] { 1, 3, 100 }) {
            // Prefix lengths 0-4
            for (String prefix : new String[] { "", "a", "ab", "abc", "abcd" }) {
                _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead, prefix + ESC_THUMBS, prefix + THUMBS_UP);
            }
            // Suffix, sandwiched, multiple
            _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead, ESC_THUMBS + "z", THUMBS_UP + "z");
            _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead,
                    "x" + ESC_THUMBS + "y", "x" + THUMBS_UP + "y");
            _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead,
                    ESC_THUMBS + ESC_GCLEF, THUMBS_UP + G_CLEF);
            // Long prefix
            _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead,
                    "abcdefghijklm" + ESC_THUMBS, "abcdefghijklm" + THUMBS_UP);
            // Long with mixed surrogates
            _testFieldName(in, APOS_FACTORY, '\'', bytesPerRead,
                    "abcdefgh" + ESC_THUMBS + "ij" + ESC_GCLEF + "klmn",
                    "abcdefgh" + THUMBS_UP + "ij" + G_CLEF + "klmn");
        }
    }

    // Lone high and low surrogates
    @ParameterizedTest
    @EnumSource(AsyncInput.class)
    void loneSurrogateInFieldName(AsyncInput in) throws Exception
    {
        for (String doc : new String[] { "{\"\\ud83d\":\"value\"}", "{\"\\udc4d\":\"value\"}" }) {
            try (AsyncReaderWrapper r = in.wrap(FACTORY, 1, _jsonDoc(doc))) {
                assertToken(JsonToken.START_OBJECT, r.nextToken());
                r.nextToken();
                fail("Should have thrown for lone surrogate in field name: " + doc);
            } catch (StreamReadException e) {
                verifyException(e, "surrogate");
            }
        }
    }

    private void _testFieldName(AsyncInput in, JsonFactory f, char quote, int bytesPerRead,
            String escapedName, String expectedName) throws Exception
    {
        String doc = "{" + quote + escapedName + quote + ":" + quote + "value" + quote + "}";
        try (AsyncReaderWrapper r = in.wrap(f, bytesPerRead, _jsonDoc(doc))) {
            assertToken(JsonToken.START_OBJECT, r.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals(expectedName, r.currentName());
            assertToken(JsonToken.VALUE_STRING, r.nextToken());
            assertEquals("value", r.currentText());
            assertToken(JsonToken.END_OBJECT, r.nextToken());
        }
    }
}

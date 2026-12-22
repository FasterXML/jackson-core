package tools.jackson.core.unittest.json.async;

import java.io.IOException;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AsyncPropertyNamesTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    private final static JsonFactory JSON_APOS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    // Mainly to test "fast" parse for shortish names
    @Test
    void simpleFieldNames() throws IOException
    {
        for (String name : new String[] { "", "a", "ab", "abc", "abcd",
                "abcd1", "abcd12", "abcd123", "abcd1234",
                "abcd1234a",  "abcd1234ab",  "abcd1234abc",  "abcd1234abcd",
                "abcd1234abcd1"
            }) {
            _testSimpleName(name);
        }
    }

    private void _testSimpleName(String fieldName) throws IOException
    {
        // use long buffer to ensure fast decoding may be used
        AsyncReaderWrapper r = asyncForBytes(JSON_F, 99,
                _jsonDoc(String.format("{\"%s\":true}                     \r", fieldName)),
                0);
        assertNull(r.currentToken());
        assertToken(JsonToken.START_OBJECT, r.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
        assertEquals(fieldName, r.currentName());
        assertToken(JsonToken.VALUE_TRUE, r.nextToken());
        assertToken(JsonToken.END_OBJECT, r.nextToken());
        assertNull(r.nextToken());
        TokenStreamLocation loc = r.parser().currentLocation();
        assertEquals(2, loc.getLineNr());
        assertEquals(1, loc.getColumnNr());
    }

    @Test
    void escapedFieldNames() throws IOException
    {
        _testEscapedNames("\\'foo\\'", "'foo'");
        _testEscapedNames("\\'foobar\\'", "'foobar'");
        _testEscapedNames("\\'foo \\u0026 bar\\'", "'foo & bar'");
        _testEscapedNames("Something \\'longer\\'?", "Something 'longer'?");
        _testEscapedNames("\\u00A7", "\u00A7");
        _testEscapedNames("\\u4567", "\u4567");
        _testEscapedNames("Unicode: \\u00A7 and \\u4567?", "Unicode: \u00A7 and \u4567?");
    }

    private void _testEscapedNames(String nameEncoded, String nameExp) throws IOException
    {
        nameEncoded = a2q(nameEncoded);
        nameExp = a2q(nameExp);

        // with regular double quotes and apostrophes
        for (String quote : new String[] { "\"", "'" }) {
            final JsonFactory f = quote.equals("'") ? JSON_APOS_F : JSON_F;
            final byte[] doc = utf8Bytes("{" + quote + nameEncoded + quote + ":true}");
            for (int[] mode : new int[][] { { 0, 99 }, { 0, 5 }, { 0, 3 }, { 0, 2 }, { 0, 1 },
                    { 1, 99 }, { 1, 3 }, { 1, 1 } }) {
                AsyncReaderWrapper r = asyncForBytes(f, mode[1], doc, mode[0]);
                assertNull(r.currentToken());
                assertToken(JsonToken.START_OBJECT, r.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertEquals(nameExp, r.currentName());
                assertToken(JsonToken.VALUE_TRUE, r.nextToken());

                r.close();
                assertNull(r.nextToken());
            }
        }
    }
}

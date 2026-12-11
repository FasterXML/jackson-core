package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonPointer;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

public class AsyncPointerFromContext563Test extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    // Expected token, and path after it, for all but the last END_OBJECT
    private final static Object[][] EXPECTED = {
            { JsonToken.START_OBJECT, "" }, { JsonToken.PROPERTY_NAME, "/a" },
            { JsonToken.VALUE_NUMBER_INT, "/a" }, { JsonToken.PROPERTY_NAME, "/array" },
            { JsonToken.START_ARRAY, "/array" }, { JsonToken.VALUE_NUMBER_INT, "/array/0" },
            { JsonToken.VALUE_NUMBER_INT, "/array/1" }, { JsonToken.START_ARRAY, "/array/2" },
            { JsonToken.VALUE_NUMBER_INT, "/array/2/0" }, { JsonToken.END_ARRAY, "/array/2" },
            { JsonToken.VALUE_NUMBER_INT, "/array/3" }, { JsonToken.START_OBJECT, "/array/4" },
            { JsonToken.PROPERTY_NAME, "/array/4/obInArray" },
            { JsonToken.VALUE_NUMBER_INT, "/array/4/obInArray" }, { JsonToken.END_OBJECT, "/array/4" },
            { JsonToken.END_ARRAY, "/array" }, { JsonToken.PROPERTY_NAME, "/ob" },
            { JsonToken.START_OBJECT, "/ob" }, { JsonToken.PROPERTY_NAME, "/ob/first" },
            { JsonToken.START_ARRAY, "/ob/first" }, { JsonToken.VALUE_FALSE, "/ob/first/0" },
            { JsonToken.VALUE_TRUE, "/ob/first/1" }, { JsonToken.END_ARRAY, "/ob/first" },
            { JsonToken.PROPERTY_NAME, "/ob/second" }, { JsonToken.START_OBJECT, "/ob/second" },
            { JsonToken.PROPERTY_NAME, "/ob/second/sub" },
            { JsonToken.VALUE_NUMBER_INT, "/ob/second/sub" }, { JsonToken.END_OBJECT, "/ob/second" },
            { JsonToken.END_OBJECT, "/ob" }, { JsonToken.PROPERTY_NAME, "/b" },
            { JsonToken.VALUE_TRUE, "/b" }
    };

    // [core#563]
    @Test
    void pointerWithAsyncParser() throws Exception
    {
        final String SIMPLE = """
                {"a":123,"array":[1,2,[3],5,{"obInArray":4}],"ob":{"first":[false,true],"second":{"sub":37}},"b":true}""";
        byte[] SIMPLE_BYTES = utf8Bytes(SIMPLE);

        for (int[] mode : new int[][] { { 0, 1000 }, { 0, 7 }, { 0, 3 }, { 0, 2 }, { 0, 1 },
                { 20, 5 }, { 14, 1 } }) {
            _testPointerWithAsyncParser(SIMPLE_BYTES, mode[0], mode[1]);
        }
    }

    private void _testPointerWithAsyncParser(byte[] doc, int offset, int readSize) throws Exception
    {
        AsyncReaderWrapper p = asyncForBytes(JSON_F, readSize, doc, offset);

        // by default should just get "empty"
        assertSame(JsonPointer.empty(), p.getParsingContext().pathAsPointer());

        // let's just traverse, then:
        for (Object[] exp : EXPECTED) {
            assertToken((JsonToken) exp[0], p.nextToken());
            JsonPointer ptr = p.getParsingContext().pathAsPointer();
            assertEquals(exp[1], ptr.toString());
            if (ptr.toString().isEmpty()) {
                assertSame(JsonPointer.empty(), ptr);
            }
        }
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertSame(JsonPointer.empty(), p.getParsingContext().pathAsPointer());

        // note: wrapper maps to `null`, plain async-parser would give NOT_AVAILABLE
        assertNull(p.nextToken());
        p.close();
    }
}

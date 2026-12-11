package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for verifying that object mapping functionality can
 * be accessed using JsonParser.
 */
public class ParserWithObjectsTest
    extends JacksonCoreTestBase
{
    /*
    /**********************************************************
    /* Test for simple traversal with data mapping
    /**********************************************************
     */

    @Test
    void testNextValue() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            _testNextValueBasic(mode);
        }
    }

    // [JACKSON-395]
    @Test
    void testNextValueNested() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            _testNextValueNested(mode);
        }
    }

    @SuppressWarnings("resource")
    @Test
    void testIsClosed() throws Exception
    {
        for (int mode : ALL_STREAMING_MODES) {
            for (boolean partial : new boolean[] { true, false }) {
                JsonParser jp = createParser(mode, "[ 1, 2, 3 ]");

                assertFalse(jp.isClosed());
                assertToken(JsonToken.START_ARRAY, jp.nextToken());

                assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
                assertFalse(jp.isClosed());

                if (partial) {
                    jp.close();
                    assertTrue(jp.isClosed());
                } else {
                    assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
                    assertToken(JsonToken.END_ARRAY, jp.nextToken());
                    assertNull(jp.nextToken());
                    assertTrue(jp.isClosed());
                }
            }
        }
    }

    /*
    /**********************************************************
    /* Supporting methods
    /**********************************************************
     */

    private void _testNextValueBasic(int mode)
    {
        // first array, no change to default
        JsonParser jp = createParser(mode, "[ 1, 2, 3, 4 ]");
        assertToken(JsonToken.START_ARRAY, jp.nextValue());
        for (int i = 1; i <= 4; ++i) {
            assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextValue());
            assertEquals(i, jp.getIntValue());
        }
        assertToken(JsonToken.END_ARRAY, jp.nextValue());
        assertNull(jp.nextValue());
        jp.close();

        // then Object, is different
        jp = createParser(mode, "{ \"3\" :3, \"4\": 4, \"5\" : 5 }");
        assertToken(JsonToken.START_OBJECT, jp.nextValue());
        for (int i = 3; i <= 5; ++i) {
            assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextValue());
            assertEquals(String.valueOf(i), jp.currentName());
            assertEquals(i, jp.getIntValue());
        }
        assertToken(JsonToken.END_OBJECT, jp.nextValue());
        assertNull(jp.nextValue());
        jp.close();

        // and then mixed...
        jp = createParser(mode, "[ true, [ ], { \"a\" : 3 } ]");

        assertToken(JsonToken.START_ARRAY, jp.nextValue());
        assertToken(JsonToken.VALUE_TRUE, jp.nextValue());
        assertToken(JsonToken.START_ARRAY, jp.nextValue());
        assertToken(JsonToken.END_ARRAY, jp.nextValue());

        assertToken(JsonToken.START_OBJECT, jp.nextValue());
        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextValue());
        assertEquals("a", jp.currentName());
        assertToken(JsonToken.END_OBJECT, jp.nextValue());
        assertToken(JsonToken.END_ARRAY, jp.nextValue());

        assertNull(jp.nextValue());
        jp.close();
    }

    // [JACKSON-395]
    private void _testNextValueNested(int mode)
    {
        // first array, no change to default
        JsonParser jp;

        // then object with sub-objects...
        jp = createParser(mode, "{\"a\": { \"b\" : true, \"c\": false }, \"d\": 3 }");

        assertToken(JsonToken.START_OBJECT, jp.nextValue());
        assertNull(jp.currentName());
        assertToken(JsonToken.START_OBJECT, jp.nextValue());
        assertEquals("a", jp.currentName());
        assertToken(JsonToken.VALUE_TRUE, jp.nextValue());
        assertEquals("b", jp.currentName());
        assertToken(JsonToken.VALUE_FALSE, jp.nextValue());
        assertEquals("c", jp.currentName());
        assertToken(JsonToken.END_OBJECT, jp.nextValue());
        // ideally we should match closing marker with field, too:
        assertEquals("a", jp.currentName());

        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextValue());
        assertEquals("d", jp.currentName());
        assertToken(JsonToken.END_OBJECT, jp.nextValue());
        assertNull(jp.currentName());
        assertNull(jp.nextValue());
        jp.close();

        // and arrays
        jp = createParser(mode, "{\"a\": [ false ] }");

        assertToken(JsonToken.START_OBJECT, jp.nextValue());
        assertNull(jp.currentName());
        assertToken(JsonToken.START_ARRAY, jp.nextValue());
        assertEquals("a", jp.currentName());
        assertToken(JsonToken.VALUE_FALSE, jp.nextValue());
        assertNull(jp.currentName());
        assertToken(JsonToken.END_ARRAY, jp.nextValue());
        // ideally we should match closing marker with field, too:
        assertEquals("a", jp.currentName());
        assertToken(JsonToken.END_OBJECT, jp.nextValue());
        assertNull(jp.currentName());
        assertNull(jp.nextValue());
        jp.close();
    }
}

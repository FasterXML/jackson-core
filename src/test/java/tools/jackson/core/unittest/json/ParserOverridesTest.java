package tools.jackson.core.unittest.json;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

public class ParserOverridesTest extends JacksonCoreTestBase
{
    /*
    /**********************************************************
    /* Wrappers, to test stream and reader-based parsers
    /**********************************************************
     */

    @Test
    void testTokenAccess() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testTokenAccess(mode);
        }
    }

    @Test
    void testCurrentName() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testCurrentName(mode);
        }
    }

    /*
    /**********************************************************
    /* Actual test methods
    /**********************************************************
     */

    private void _testTokenAccess(int mode) throws Exception
    {
        JsonParser jp = createParser(mode, "[ ]");
        assertNull(jp.currentToken());
        jp.clearCurrentToken();
        assertNull(jp.currentToken());
        assertNull(jp.getEmbeddedObject());
        assertToken(JsonToken.START_ARRAY, jp.nextToken());
        assertToken(JsonToken.START_ARRAY, jp.currentToken());
        jp.clearCurrentToken();
        assertNull(jp.currentToken());
        // Also: no codec defined by default
        try {
            jp.readValueAsTree();
            fail("Should get exception without codec");
        } catch (UnsupportedOperationException e) {
            verifyException(e, "Operation not supported");
        }
        jp.close();
    }

    private void _testCurrentName(int mode) throws Exception
    {
        JsonParser jp = createParser(mode, "{\"first\":{\"second\":3, \"third\":false}}");
        assertNull(jp.currentToken());
        assertToken(JsonToken.START_OBJECT, jp.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, jp.nextToken());
        assertEquals("first", jp.currentName());
        assertToken(JsonToken.START_OBJECT, jp.nextToken());
        assertEquals("first", jp.currentName()); // still the same...
//        jp.overrideCurrentName("foobar");
//        assertEquals("foobar", jp.currentName()); // but not any more!

        assertToken(JsonToken.PROPERTY_NAME, jp.nextToken());
        assertEquals("second", jp.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
        assertEquals("second", jp.currentName());

        assertToken(JsonToken.PROPERTY_NAME, jp.nextToken());
        assertEquals("third", jp.currentName());
        assertToken(JsonToken.VALUE_FALSE, jp.nextToken());
        assertEquals("third", jp.currentName());

        assertToken(JsonToken.END_OBJECT, jp.nextToken());
        // should retain overrides, too
//        assertEquals("foobar", jp.currentName());

        assertToken(JsonToken.END_OBJECT, jp.nextToken());
        jp.clearCurrentToken();
        assertNull(jp.currentToken());
        jp.close();
    }
}

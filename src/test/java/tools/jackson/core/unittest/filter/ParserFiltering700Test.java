package tools.jackson.core.unittest.filter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("resource")
class ParserFiltering700Test extends JacksonCoreTestBase
{
    static class NoTypeFilter extends TokenFilter {
        @Override
        public TokenFilter includeProperty(String name) {
            if ("@type".equals(name)) {
                return null;
            }
            return this;
        }
    }

    /*
    /**********************************************************************
    /* Test methods, [core#700]
    /**********************************************************************
     */

    // [core#700], simplified
    @Test
    void skippingRootLevel() throws Exception
    {
        final String json = """
                {"@type":"yyy","value":12}""";
        // should become: {"value":12}
        JsonParser p = _filter(json);

        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("value", p.currentName());
        // 19-Jul-2021, tatu: while not ideal, existing contract is that "getText()"
        //    ought to return property name as well...
        assertEquals("value", p.getString());

        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(12, p.getIntValue());

        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        assertNull(p.nextToken());

        p.close();
    }

    // [core#700], full test
    @Test
    void skippingForSingleWithPath() throws Exception
    {
        _testSkippingForSingleWithPath(false);
        _testSkippingForSingleWithPath(true);
    }

    private void _testSkippingForSingleWithPath(boolean useNextName) throws Exception
    {
        final String json = """
                {"@type":"xxx","value":{"@type":"yyy","a":99}}""";
        // should become: {"value":{"a":99}}

        JsonParser p = _filter(json);

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertTrue(p.isExpectedStartObjectToken());

        if (useNextName) {
            assertEquals("value", p.nextName());
            // as earlier, this needs to hold true too
            assertEquals("value", p.getString());
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertTrue(p.isExpectedStartObjectToken());
            assertEquals("a", p.nextName());
            assertEquals("a", p.getString());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(99, p.getIntValue());
            assertNull(p.nextName());
            assertEquals(JsonToken.END_OBJECT, p.currentToken());
        } else {
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("value", p.currentName());
            assertEquals("value", p.getString());
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertTrue(p.isExpectedStartObjectToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("a", p.currentName());
            assertEquals("a", p.getString());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(99, p.getIntValue());
            assertEquals(JsonToken.END_OBJECT, p.nextToken());
        }

        assertEquals(JsonToken.END_OBJECT, p.nextToken());
        assertNull(p.nextToken());

        p.close();
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private JsonParser _filter(String json) {
        return new FilteringParserDelegate(JSON_FACTORY.createParser(ObjectReadContext.empty(), json),
                new NoTypeFilter(),
                Inclusion.INCLUDE_ALL_AND_PATH,
                true // multipleMatches
        );
    }
}

package tools.jackson.core.unittest.filter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [core#708]
class ParserFilterEmpty708Test extends JacksonCoreTestBase
{
    // Could actually just return basic TokenFilter but...
    static class IncludeAllFilter extends TokenFilter {
        @Override
        public TokenFilter includeProperty(String name) {
            return TokenFilter.INCLUDE_ALL;
        }

        @Override
        public boolean includeEmptyArray(boolean contentsFiltered) {
            return true;
        }

        @Override
        public boolean includeEmptyObject(boolean contentsFiltered) {
            return true;
        }
    }

    /*
    /**********************************************************************
    /* Test methods
    /**********************************************************************
     */

    // [core#708]
    @Test
    void emptyArrayAndObject() throws Exception
    {
        for (String json : new String[] { "[ ]", "{ }" }) {
            JsonParser p = new FilteringParserDelegate(
                    JSON_FACTORY.createParser(ObjectReadContext.empty(), json),
                    new IncludeAllFilter(),
                    Inclusion.INCLUDE_ALL_AND_PATH,
                    true // multipleMatches
            );
            assertEquals(json.replace(" ", ""), BasicParserFilteringTest.readAndWrite(p));
        }
    }
}

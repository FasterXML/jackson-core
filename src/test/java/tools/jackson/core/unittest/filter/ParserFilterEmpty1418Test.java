package tools.jackson.core.unittest.filter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [core#1418]
class ParserFilterEmpty1418Test extends JacksonCoreTestBase
{
    // Custom TokenFilter that only includes the "one" property
    // and returns true for includeEmptyArray
    static class OnePropertyFilter1418Orig extends TokenFilter {
        @Override
        public TokenFilter includeProperty(String name) {
            if ("one".equals(name)) {
                return this;
            }
            return null;
        }

        @Override
        public boolean includeEmptyArray(boolean contentsFiltered) {
            return true;
        }
    }

    // And then Filter like it was probably intended
    static class OnePropertyFilter1418Fixed extends TokenFilter {
        @Override
        public TokenFilter includeProperty(String name) {
            if ("one".equals(name)) {
                return this;
            }
            return null;
        }

        @Override
        public boolean includeEmptyObject(boolean contentsFiltered) {
            return true;
        }
    }

    private final static String[] INPUTS = new String[] {
        "[{'one':1},{'two':2}]", // [core#1418]: case #1
        "[{'one':1},{'one':1,'two':2}]", // [core#1418]: case #2
        "[{'one':1},{'one':1,'two':2},{'one':1}]", // [core#1418]: case #3
        "[{'two':2},{'three':3}]" // additional case, excluding all properties
    };

    // [core#1418]
    @Test
    void filterArrayWithObjectsEndingWithFilteredProperty() throws Exception
    {
        // Objects without "one" property should be filtered out
        _assertFiltered(new OnePropertyFilter1418Orig(),
                "[{'one':1}]",
                "[{'one':1},{'one':1}]",
                "[{'one':1},{'one':1},{'one':1}]",
                "[]");
    }

    // [core#1418]: corrected "empty Object" filtering
    @Test
    void filterArrayCorrected() throws Exception
    {
        // Objects without "one" property should be included as empty
        _assertFiltered(new OnePropertyFilter1418Fixed(),
                "[{'one':1},{}]",
                "[{'one':1},{'one':1}]",
                "[{'one':1},{'one':1},{'one':1}]",
                "[{},{}]");
    }

    private void _assertFiltered(TokenFilter filter, String... exps) throws Exception
    {
        for (int i = 0; i < INPUTS.length; ++i) {
            JsonParser p = new FilteringParserDelegate(
                    JSON_FACTORY.createParser(ObjectReadContext.empty(), a2q(INPUTS[i])),
                    filter, Inclusion.INCLUDE_ALL_AND_PATH, true);
            assertEquals(a2q(exps[i]), BasicParserFilteringTest.readAndWrite(p), INPUTS[i]);
        }
    }
}

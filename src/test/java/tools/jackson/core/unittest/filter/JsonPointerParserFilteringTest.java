package tools.jackson.core.unittest.filter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonPointerParserFilteringTest extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    private final static Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
    private final static Inclusion NO_PATH = Inclusion.ONLY_INCLUDE_ALL;

    private final static String SIMPLEST_INPUT = "{'a':1,'b':2,'c':3}";

    private final static String SIMPLE_INPUT = "{'a':1,'b':[1,2,3],'c':{'d':{'a':true}},'d':null}";

    @Test
    void simplestWithPath() throws Exception
    {
        _assert(SIMPLEST_INPUT, "/a", PATH, "{'a':1}");
        _assert(SIMPLEST_INPUT, "/b", PATH, "{'b':2}");
        _assert(SIMPLEST_INPUT, "/c", PATH, "{'c':3}");
        _assert(SIMPLEST_INPUT, "/c/0", PATH, "");
        _assert(SIMPLEST_INPUT, "/d", PATH, "");
    }

    @Test
    void simplestNoPath() throws Exception
    {
        _assert(SIMPLEST_INPUT, "/a", NO_PATH, "1");
        _assert(SIMPLEST_INPUT, "/b", NO_PATH, "2");
        _assert(SIMPLEST_INPUT, "/b/2", NO_PATH, "");
        _assert(SIMPLEST_INPUT, "/c", NO_PATH, "3");
        _assert(SIMPLEST_INPUT, "/d", NO_PATH, "");
    }

    @Test
    void simpleWithPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/c", PATH, "{'c':{'d':{'a':true}}}");
        _assert(SIMPLE_INPUT, "/c/d", PATH, "{'c':{'d':{'a':true}}}");
        _assert(SIMPLE_INPUT, "/a", PATH, "{'a':1}");
        _assert(SIMPLE_INPUT, "/b", PATH, "{'b':[1,2,3]}");
        _assert(SIMPLE_INPUT, "/b/0", PATH, "{'b':[1]}");
        _assert(SIMPLE_INPUT, "/b/1", PATH, "{'b':[2]}");
        _assert(SIMPLE_INPUT, "/b/2", PATH, "{'b':[3]}");
        _assert(SIMPLE_INPUT, "/b/3", PATH, "");
    }

    @Test
    void simpleNoPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/c", NO_PATH, "{'d':{'a':true}}");
        _assert(SIMPLE_INPUT, "/c/d", NO_PATH, "{'a':true}");
        _assert(SIMPLE_INPUT, "/a", NO_PATH, "1");
        _assert(SIMPLE_INPUT, "/b", NO_PATH, "[1,2,3]");
        _assert(SIMPLE_INPUT, "/b/0", NO_PATH, "1");
        _assert(SIMPLE_INPUT, "/b/1", NO_PATH, "2");
        _assert(SIMPLE_INPUT, "/b/2", NO_PATH, "3");
        _assert(SIMPLE_INPUT, "/b/3", NO_PATH, "");
    }

    private void _assert(String input, String pathExpr, Inclusion inclusion, String exp)
        throws Exception
    {
        JsonParser p = new FilteringParserDelegate(
                JSON_FACTORY.createParser(ObjectReadContext.empty(), a2q(input)),
                new JsonPointerBasedFilter(pathExpr), inclusion, false);
        assertEquals(a2q(exp), BasicParserFilteringTest.readAndWrite(p),
                "With input '"+input+"', path '"+pathExpr+"'");
    }
}

package tools.jackson.core.unittest.filter;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SuppressWarnings("resource")
class JsonPointerGeneratorFilteringTest extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    private final static Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
    private final static Inclusion NO_PATH = Inclusion.ONLY_INCLUDE_ALL;

    private final static String SIMPLE_INPUT = "{'a':1,'b':[1,2,3],'c':{'d':{'a':true}},'d':null}";

    @Test
    void simplePropertyWithPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/c", PATH, "{'c':{'d':{'a':true}}}");
        _assert(SIMPLE_INPUT, "/c/d", PATH, "{'c':{'d':{'a':true}}}");
        _assert(SIMPLE_INPUT, "/c/d/a", PATH, "{'c':{'d':{'a':true}}}");

        _assert(SIMPLE_INPUT, "/a", PATH, "{'a':1}");
        _assert(SIMPLE_INPUT, "/d", PATH, "{'d':null}");

        // and then non-match
        _assert(SIMPLE_INPUT, "/x", PATH, "");
    }

    @Test
    void simplePropertyWithoutPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/c", NO_PATH, "{'d':{'a':true}}");
        _assert(SIMPLE_INPUT, "/c/d", NO_PATH, "{'a':true}");
        _assert(SIMPLE_INPUT, "/c/d/a", NO_PATH, "true");

        _assert(SIMPLE_INPUT, "/a", NO_PATH, "1");
        _assert(SIMPLE_INPUT, "/d", NO_PATH, "null");

        // and then non-match
        _assert(SIMPLE_INPUT, "/x", NO_PATH, "");
    }

    @Test
    void arrayElementWithPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/b", PATH, "{'b':[1,2,3]}");
        _assert(SIMPLE_INPUT, "/b/1", PATH, "{'b':[2]}");
        _assert(SIMPLE_INPUT, "/b/2", PATH, "{'b':[3]}");

        // and then non-match
        _assert(SIMPLE_INPUT, "/b/8", PATH, "");
    }

    @Test
    void arrayElementWithoutPath() throws Exception
    {
        _assert(SIMPLE_INPUT, "/b", NO_PATH, "[1,2,3]");
        _assert(SIMPLE_INPUT, "/b/1", NO_PATH, "2");
        _assert(SIMPLE_INPUT, "/b/2", NO_PATH, "3");

        // and then non-match
        _assert(SIMPLE_INPUT, "/b/8", NO_PATH, "");
    }

    @Test
    void arrayNestedWithPath() throws Exception
    {
        final String NESTED = "[true,[1,2,[true],3],0]";
        _assert("{'a':[true,{'b':3,'d':2},false]}", "/a/1/b", PATH, "{'a':[{'b':3}]}");
        _assert("[true,[1]]", "/0", PATH, "[true]");
        _assert("[true,[1]]", "/1", PATH, "[[1]]");
        _assert(NESTED, "/0", PATH, "[true]");
        _assert(NESTED, "/1", PATH, "[[1,2,[true],3]]");

        _assert(NESTED, "/1/2", PATH, "[[[true]]]");
        _assert(NESTED, "/1/2/0", PATH, "[[[true]]]");
        _assert(NESTED, "/1/3/0", PATH, "");
    }

    @Test
    void arrayNestedWithoutPath() throws Exception
    {
        final String NESTED = "[true,[1,2,[true],3],0]";
        _assert("{'a':[true,{'b':3,'d':2},false]}", "/a/1/b", NO_PATH, "3");
        _assert(NESTED, "/0", NO_PATH, "true");
        _assert(NESTED, "/1", NO_PATH, "[1,2,[true],3]");

        _assert(NESTED, "/1/2", NO_PATH, "[true]");
        _assert(NESTED, "/1/2/0", NO_PATH, "true");
        _assert(NESTED, "/1/3/0", NO_PATH, "");
    }

    @Test
    void allowMultipleMatchesWithPath() throws Exception
    {
        for (int i = 0; i < 3; ++i) {
            _assert("[1,2,3]", "/"+i, PATH, "["+(i+1)+"]", true);
            _assert("{'a':[1,2,3]}", "/a/"+i, PATH, "{'a':["+(i+1)+"]}", true);
            _assert("[{'id':1},{'id':2},{'id':3}]", "/"+i+"/id", PATH, "[{'id':"+(i+1)+"}]", true);
            _assert("[{'id':1,'stuff':[1,2,3]},{'id':2,'stuff':[4,5,6]},{'id':3,'stuff':[7,8,9]}]",
                    "/"+i+"/stuff/"+i, PATH, "[{'stuff':["+(4*i+1)+"]}]", true);
        }
    }

    // [core#1839]: Object in an Array element excluded by the filter must be skipped,
    // not matched against the filter of the enclosing Array
    @Test
    void objectInExcludedArrayElement1839() throws Exception
    {
        _assert("[{'b':1}]", "/b", PATH, "");
        _assert("[{'b':1}]", "/b", NO_PATH, "");
        _assert("{'a':[{'b':1},{'b':2}]}", "/a/b", PATH, "", true);
        _assert("{'a':[{'b':1},{'b':2}]}", "/a/b", NO_PATH, "", true);

        // Same when Object is excluded by `filterStartObject()` instead
        TokenFilter noObjects = new TokenFilter() {
            @Override
            public TokenFilter filterStartObject() { return null; }
        };
        // mode: 0 = without Object, 1 = with Object, 2 = with Object and size
        for (int mode = 0; mode < 3; ++mode) {
            // Excluded element: neither its properties nor native ids may reach delegate
            assertEquals("", _writeExcludedElement(new JsonPointerBasedFilter("/b"), mode));
            // ... and following sibling element must still be included
            assertEquals("[2]", _writeExcludedElement(new JsonPointerBasedFilter("/1"), mode));
            assertEquals("[2]", _writeExcludedElement(noObjects, mode));
        }
    }

    // Writes `[{'b':"secret"},2]`, with Type Id (not supported by JSON
    // generator, so would fail if passed) for the Object
    private String _writeExcludedElement(TokenFilter filter, int mode)
        throws Exception
    {
        StringWriter output = new StringWriter();
        JsonGenerator gen = new FilteringGeneratorDelegate(createGenerator(output),
                filter, PATH, true);
        gen.writeStartArray();
        _writeStartObject(gen, mode);
        gen.writeTypeId("type");
        gen.writeOmittedProperty("x");
        gen.writeStringProperty("b", "secret");
        gen.writeEndObject();
        gen.writeNumber(2);
        gen.writeEndArray();
        gen.close();
        return output.toString();
    }

    // [core#1839]: `writeStartObject(Object, int)` must handle INCLUDE_NON_NULL
    // same as other overloads
    @Test
    void includeNonNullObject1839() throws Exception
    {
        for (int mode = 0; mode < 3; ++mode) {
            StringWriter output = new StringWriter();
            JsonGenerator gen = new FilteringGeneratorDelegate(createGenerator(output),
                    new JsonPointerBasedFilter("/a/x"), Inclusion.INCLUDE_NON_NULL, true);
            gen.writeStartObject();
            gen.writeName("a");
            _writeStartObject(gen, mode);
            gen.writeNumberProperty("y", 1);
            gen.writeEndObject();
            gen.writeEndObject();
            gen.close();
            assertEquals(a2q("{'a':{}}"), output.toString(), "mode " + mode);
        }
    }

    private void _writeStartObject(JsonGenerator gen, int mode)
    {
        final Object value = new Object();
        switch (mode) {
        case 0:
            gen.writeStartObject();
            break;
        case 1:
            gen.writeStartObject(value);
            break;
        default:
            gen.writeStartObject(value, 1);
        }
    }

    // for [core#582]: regression wrt array filtering
    @Test
    void arrayFiltering582() throws IOException
    {
        final String[] stuff = new String[] { "foo", "bar" };
        // mode: 0 = without Object, 1 = without size, 2 = with size
        for (int mode = 0; mode < 3; ++mode) {
            StringWriter output = new StringWriter();
            JsonGenerator jg = createGenerator(output);
            FilteringGeneratorDelegate gen = new FilteringGeneratorDelegate(jg,
                    new JsonPointerBasedFilter("/noMatch"), NO_PATH, true);
            switch (mode) {
            case 0:
                gen.writeStartArray();
                break;
            case 1:
                gen.writeStartArray(stuff);
                break;
            default:
                gen.writeStartArray(stuff, stuff.length);
            }
            gen.writeString(stuff[0]);
            gen.writeString(stuff[1]);
            gen.writeEndArray();
            gen.close();
            jg.close();

            assertEquals("", output.toString(), "mode " + mode);
        }
    }

    private void _assert(String input, String pathExpr, Inclusion inclusion, String exp)
        throws Exception
    {
        _assert(input, pathExpr, inclusion, exp, false);
    }

    private void _assert(String input, String pathExpr, Inclusion inclusion, String exp,
            boolean allowMultipleMatches)
        throws Exception
    {
        StringWriter w = new StringWriter();
        FilteringGeneratorDelegate g = new FilteringGeneratorDelegate(createGenerator(w),
                new JsonPointerBasedFilter(pathExpr), inclusion, allowMultipleMatches);
        writeJsonDoc(JSON_FACTORY, input, g);
        assertEquals(a2q(exp), w.toString(), "With input '"+input+"', path '"+pathExpr+"'");
    }
}

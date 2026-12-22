package tools.jackson.core.unittest.jsonptr;

import java.io.StringWriter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonPointer;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

public class PointerFromContextTest extends JacksonCoreTestBase
{
    private final static JsonPointer EMPTY_PTR = JsonPointer.empty();

    @Test
    void testViaParser() throws Exception
    {
        final String SIMPLE = """
                {"a":123,"array":[1,2,[3],5,{"obInArray":4}],"ob":{"first":[false,true],"second":{"sub":37}},"b":true}""";
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), SIMPLE)) {
            // by default should just get "empty"
            _assertPath(p.streamReadContext(), false, "");
            _verifyPaths(p, false,
                    "START_OBJECT", "",
                    "PROPERTY_NAME", "/a",
                    "VALUE_NUMBER_INT", "/a",
                    "PROPERTY_NAME", "/array",
                    "START_ARRAY", "/array",
                    "VALUE_NUMBER_INT", "/array/0",
                    "VALUE_NUMBER_INT", "/array/1",
                    "START_ARRAY", "/array/2",
                    "VALUE_NUMBER_INT", "/array/2/0",
                    "END_ARRAY", "/array/2",
                    "VALUE_NUMBER_INT", "/array/3",
                    "START_OBJECT", "/array/4",
                    "PROPERTY_NAME", "/array/4/obInArray",
                    "VALUE_NUMBER_INT", "/array/4/obInArray",
                    "END_OBJECT", "/array/4",
                    "END_ARRAY", "/array",
                    "PROPERTY_NAME", "/ob",
                    "START_OBJECT", "/ob",
                    "PROPERTY_NAME", "/ob/first",
                    "START_ARRAY", "/ob/first",
                    "VALUE_FALSE", "/ob/first/0",
                    "VALUE_TRUE", "/ob/first/1",
                    "END_ARRAY", "/ob/first",
                    "PROPERTY_NAME", "/ob/second",
                    "START_OBJECT", "/ob/second",
                    "PROPERTY_NAME", "/ob/second/sub",
                    "VALUE_NUMBER_INT", "/ob/second/sub",
                    "END_OBJECT", "/ob/second",
                    "END_OBJECT", "/ob",
                    "PROPERTY_NAME", "/b",
                    "VALUE_TRUE", "/b",
                    "END_OBJECT", "");
            assertNull(p.nextToken());
        }
    }

    @Test
    void testViaGenerator() throws Exception
    {
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new StringWriter())) {
            _assertPath(g.streamWriteContext(), false, "");
            g.writeStartArray();
            // no path yet
            _assertPath(g.streamWriteContext(), false, "");
            g.writeBoolean(true);
            _assertPath(g.streamWriteContext(), false, "/0");
            g.writeStartObject();
            _assertPath(g.streamWriteContext(), false, "/1");
            g.writeName("x");
            _assertPath(g.streamWriteContext(), false, "/1/x");
            g.writeString("foo");
            _assertPath(g.streamWriteContext(), false, "/1/x");
            g.writeName("stats");
            _assertPath(g.streamWriteContext(), false, "/1/stats");
            g.writeStartObject();
            _assertPath(g.streamWriteContext(), false, "/1/stats");
            g.writeName("rate");
            _assertPath(g.streamWriteContext(), false, "/1/stats/rate");
            g.writeNumber(13);
            _assertPath(g.streamWriteContext(), false, "/1/stats/rate");
            g.writeEndObject();
            _assertPath(g.streamWriteContext(), false, "/1/stats");
            g.writeEndObject();
            _assertPath(g.streamWriteContext(), false, "/1");
            g.writeEndArray();
            _assertPath(g.streamWriteContext(), false, "");
        }
    }

    /*
    /**********************************************************
    /* Test methods, root-offset
    /**********************************************************
     */

    @Test
    void testParserWithRoot() throws Exception
    {
        final String JSON = """
                {"a":1,"b":3}\n{"a":5,"c":[1,2]}\n[1,2]\n""";
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), JSON)) {
            // before pointing to anything, we have no path to point to
            _assertPath(p.streamReadContext(), true, "");
            // but immediately after advancing we do
            _verifyPaths(p, true,
                    "START_OBJECT", "/0",
                    "PROPERTY_NAME", "/0/a",
                    "VALUE_NUMBER_INT", "/0/a",
                    "PROPERTY_NAME", "/0/b",
                    "VALUE_NUMBER_INT", "/0/b",
                    "END_OBJECT", "/0",
                    "START_OBJECT", "/1",
                    "PROPERTY_NAME", "/1/a",
                    "VALUE_NUMBER_INT", "/1/a",
                    "PROPERTY_NAME", "/1/c",
                    "START_ARRAY", "/1/c",
                    "VALUE_NUMBER_INT", "/1/c/0",
                    "VALUE_NUMBER_INT", "/1/c/1",
                    "END_ARRAY", "/1/c",
                    "END_OBJECT", "/1",
                    "START_ARRAY", "/2",
                    "VALUE_NUMBER_INT", "/2/0",
                    "VALUE_NUMBER_INT", "/2/1",
                    "END_ARRAY", "/2");
            assertNull(p.nextToken());
            // 21-Mar-2017, tatu: This is not entirely satisfactory: ideally should get
            //   EMPTY here as well. But context doesn't really get reset at the end
            //   and it's not 100% clear what is the best path forward. So, for now...
            //   just verify current sub-optimal behavior
            _assertPath(p.streamReadContext(), true, "/2");
        }
    }

    @Test
    void testGeneratorWithRoot() throws Exception
    {
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new StringWriter())) {
            _assertPath(g.streamWriteContext(), true, "");
            g.writeStartArray();
            _assertPath(g.streamWriteContext(), true, "/0");
            g.writeBoolean(true);
            _assertPath(g.streamWriteContext(), true, "/0/0");
            g.writeStartObject();
            _assertPath(g.streamWriteContext(), true, "/0/1");
            g.writeName("x");
            _assertPath(g.streamWriteContext(), true, "/0/1/x");
            g.writeString("foo");
            _assertPath(g.streamWriteContext(), true, "/0/1/x");
            g.writeEndObject();
            _assertPath(g.streamWriteContext(), true, "/0/1");
            g.writeEndArray();
            _assertPath(g.streamWriteContext(), true, "/0");
            g.writeBoolean(true);
            _assertPath(g.streamWriteContext(), true, "/1");
            g.writeStartArray();
            _assertPath(g.streamWriteContext(), true, "/2");
            g.writeString("foo");
            _assertPath(g.streamWriteContext(), true, "/2/0");
            g.writeString("bar");
            _assertPath(g.streamWriteContext(), true, "/2/1");
            g.writeEndArray();
            _assertPath(g.streamWriteContext(), true, "/2");
            // as earlier, not optimal result, but verify it's stable:
            _assertPath(g.streamWriteContext(), true, "/2");
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    // Pairs of (token name, expected path)
    private void _verifyPaths(JsonParser p, boolean includeRoot, String... tokensAndPaths)
    {
        for (int i = 0; i < tokensAndPaths.length; i += 2) {
            assertToken(JsonToken.valueOf(tokensAndPaths[i]), p.nextToken());
            _assertPath(p.streamReadContext(), includeRoot, tokensAndPaths[i+1]);
        }
    }

    private void _assertPath(TokenStreamContext ctxt, boolean includeRoot, String exp)
    {
        JsonPointer ptr = ctxt.pathAsPointer(includeRoot);
        if (exp.isEmpty()) {
            assertSame(EMPTY_PTR, ptr);
        } else {
            assertEquals(exp, ptr.toString());
        }
    }
}

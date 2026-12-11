package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

class ParserDupHandlingTest
    extends JacksonCoreTestBase
{
    private final static String[] DUP_DOCS = new String[] {
            """
            { "a":1, "a":2 }""",
            """
            [{ "a":1, "a":2 }]""",
            """
            { "a":1, "b":2, "c":3,"a":true,"e":false }""",
            """
            { "foo": { "bar": [ [ { "x":3, "a":1 } ]], "x":0, "a":"y", "b":3,"a":13 } }""",
            """
            [{"b":1},{"b":3},[{"a":3}], {"a":1,"a":2}]""",
            """
            {"b":1,"array":[{"b":3}],"ob":{"b":4,"x":0,"y":3,"a":true,"a":false }}""",
    };

    private final static JsonFactory DUP_F = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    @Test
    void simpleDupCheckDisabled() throws Exception
    {
        // first: verify no problems if detection NOT enabled
        assertFalse(JSON_FACTORY.isEnabled(StreamReadFeature.STRICT_DUPLICATE_DETECTION));
        for (String doc : DUP_DOCS) {
            for (int mode : ALL_MODES) {
                _testSimpleDupsOk(doc, JSON_FACTORY, mode);
            }
        }
    }

    @Test
    void simpleDups() throws Exception
    {
        for (String doc : DUP_DOCS) {
            for (int mode : ALL_MODES) {
                _testSimpleDupsFail(doc, DUP_F, mode, "a");
            }
        }
    }

    private void _testSimpleDupsOk(final String doc, JsonFactory f,
            int mode) throws Exception
    {
        JsonParser p = createParser(f, mode, doc);
        JsonToken t = p.nextToken();
        assertNotNull(t);
        assertTrue(t.isStructStart());

        int depth = 1;

        while (depth > 0) {
            switch (p.nextToken()) {
            case START_ARRAY:
            case START_OBJECT:
                ++depth;
                break;
            case END_ARRAY:
            case END_OBJECT:
                --depth;
                break;
            default:
            }
        }
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextToken());
        }
        p.close();
    }

    private void _testSimpleDupsFail(final String doc, JsonFactory f,
            int mode, String name)
    {
        JsonParser p = createParser(f, mode, doc);
        JsonToken t = p.nextToken();
        assertNotNull(t);
        assertTrue(t.isStructStart());

        int depth = 1;
        StreamReadException e = null;

        while (depth > 0) {
            try {
                switch (p.nextToken()) {
                case START_ARRAY:
                case START_OBJECT:
                    ++depth;
                    break;
                case END_ARRAY:
                case END_OBJECT:
                    --depth;
                    break;
                default:
                }
            } catch (StreamReadException e0) {
                e = e0;
                break;
            }
        }
        p.close();

        if (e == null) {
            fail("Should have caught exception for dup");
        }
        verifyException(e, "duplicate Object Property \""+name+"\"");
    }
}

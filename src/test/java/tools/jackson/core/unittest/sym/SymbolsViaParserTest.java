package tools.jackson.core.unittest.sym;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonFactoryBuilder;
import tools.jackson.core.json.JsonReadFeature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

// Tests to guarad against [core#213]: does not verify symbol tables
// directly but only indirect issue(s).
public class SymbolsViaParserTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    // for [jackson-core#213]
    @Test
    void test17CharSymbols() throws Exception {
        _test17Chars(false);
    }

    // for [jackson-core#213]
    @Test
    void test17ByteSymbols() throws Exception {
        _test17Chars(true);
    }

    // for [jackson-core#216]
    @Test
    void symbolTableExpansionChars() throws Exception {
        _testSymbolTableExpansion(false);
    }

    // for [jackson-core#216]
    @Test
    void symbolTableExpansionBytes() throws Exception {
        _testSymbolTableExpansion(true);
    }

    // [core#1944]: hash for unquoted names must cover the first character too,
    // otherwise symbols are not found after table gets rehashed
    @Test
    void unquotedNamesAcrossRehash() throws Exception
    {
        final int COUNT = 500;
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < COUNT; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("name").append(i).append(":true");
        }
        final String obj = sb.append('}').toString();

        SymbolCountingFactory f = new SymbolCountingFactory(streamFactoryBuilder()
                .enable(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES));
        try (JsonParser p = f.createParser(ObjectReadContext.empty(), "[" + obj + "," + obj + "]")) {
            while (p.nextToken() != null) { }
        }
        // Second object must have found symbols added by the first
        assertEquals(COUNT, f.charSymbolCount());
    }

    @SuppressWarnings("serial")
    static class SymbolCountingFactory extends JsonFactory
    {
        SymbolCountingFactory(JsonFactoryBuilder b) { super(b); }

        int charSymbolCount() { return _rootCharSymbols.size(); }
    }

    /*
    /**********************************************************
    /* Secondary test methods
    /**********************************************************
     */

    private void _test17Chars(boolean useBytes) throws IOException
    {
        String doc = _createDoc17();
        JsonFactory f = new JsonFactory();

        JsonParser p = useBytes
                ? f.createParser(ObjectReadContext.empty(), doc.getBytes(StandardCharsets.UTF_8))
                : f.createParser(ObjectReadContext.empty(), doc);
        HashSet<String> syms = new HashSet<>();
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        for (int i = 0; i < 50; ++i) {
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            syms.add(p.currentName());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
        }
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(50, syms.size());
        p.close();
    }

    private String _createDoc17() {
        StringBuilder sb = new StringBuilder(1000);
        sb.append("{\n");
        for (int i = 1; i <= 50; ++i) {
            if (i > 1) {
                sb.append(",\n");
            }
            sb.append("\"lengthmatters")
                .append(1000 + i)
                .append("\": true");
        }
        sb.append("\n}");
        return sb.toString();
    }

    public void _testSymbolTableExpansion(boolean useBytes) throws Exception
    {
        JsonFactory jsonFactory = new JsonFactory();
        // Important: must create separate documents to gradually build up symbol table
        for (int i = 0; i < 200; i++) {
            String field = Integer.toString(i);
            final String doc = "{ \"" + field + "\" : \"test\" }";
            JsonParser parser = useBytes
                    ? jsonFactory.createParser(ObjectReadContext.empty(), doc.getBytes("UTF-8"))
                    : jsonFactory.createParser(ObjectReadContext.empty(), doc);
            assertToken(JsonToken.START_OBJECT, parser.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, parser.nextToken());
            assertEquals(field, parser.currentName());
            assertToken(JsonToken.VALUE_STRING, parser.nextToken());
            assertToken(JsonToken.END_OBJECT, parser.nextToken());
            assertNull(parser.nextToken());
            parser.close();
        }
    }
}

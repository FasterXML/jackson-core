package tools.jackson.core.unittest.sym;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonFactoryBuilder;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for symbol table handling via {@link JsonParser}: mostly verifying indirect
 * issues, but some peek into symbol table state.
 */
public class SymbolsViaParserTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    // for [jackson-core#213]
    @Test
    void symbols17Chars() throws Exception
    {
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
        final String doc = sb.append("\n}").toString();

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(newStreamFactory(), mode, doc)) {
                HashSet<String> syms = new HashSet<>();
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                for (int i = 0; i < 50; ++i) {
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    syms.add(p.currentName());
                    assertToken(JsonToken.VALUE_TRUE, p.nextToken());
                }
                assertToken(JsonToken.END_OBJECT, p.nextToken());
                assertEquals(50, syms.size());
            }
        }
    }

    // for [jackson-core#216]
    @Test
    void symbolTableExpansion() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonFactory f = newStreamFactory();
            // Important: must create separate documents to gradually build up symbol table
            for (int i = 0; i < 200; i++) {
                String field = Integer.toString(i);
                try (JsonParser p = createParser(f, mode, "{ \"" + field + "\" : \"test\" }")) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                    assertEquals(field, p.currentName());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                    assertNull(p.nextToken());
                }
            }
        }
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
        try (JsonParser p = f.createParser(testObjectReadContext(), "[" + obj + "," + obj + "]")) {
            _streamThrough(p);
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

    // [JACKSON-5]: symbol table corruption should result in odd problems
    @Test
    void sharedSymbols() throws Exception
    {
        final String[] names = new String[] {
            "a", "b", "c", "x", "y", "b13", "abcdefg", "a123",
            "a0", "b0", "c0", "d0", "e0", "f0", "g0", "h0",
            "x2", "aa", "ba", "ab", "b31", "___x", "aX", "xxx",
            "a2", "b2", "c2", "d2", "e2", "f2", "g2", "h2",
            "a3", "b3", "c3", "d3", "e3", "f3", "g3", "h3",
            "a1", "b1", "c1", "d1", "e1", "f1", "g1", "h1",
        };
        final int len = names.length;
        final String doc1 = _sharedDoc(names, true);
        final String doc2 = _sharedDoc(names, false);

        for (int mode : ALL_MODES) {
            // MUST share a single json factory
            JsonFactory f = newStreamFactory();

            // First things first: parse a dummy doc to populate
            // shared symbol table with some stuff
            JsonParser p0 = createParser(f, mode, "{ \"a\" : 1, \"x\" : [ ] }");

            // Important: don't close, don't traverse past end.
            // This is needed to create partial still-in-use symbol table...
            while (p0.nextToken() != JsonToken.START_ARRAY) { }

            // Let's run it twice... shouldn't matter
            for (int x = 0; x < 2; ++x) {
                JsonParser p1 = createParser(f, mode, doc1);
                JsonParser p2 = createParser(f, mode, doc2);

                assertToken(JsonToken.START_OBJECT, p1.nextToken());
                assertToken(JsonToken.START_OBJECT, p2.nextToken());

                for (int i = 0; i < len; ++i) {
                    assertToken(JsonToken.PROPERTY_NAME, p1.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, p2.nextToken());
                    assertEquals(names[i], p1.currentName());
                    assertEquals(names[len-(i+1)], p2.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p1.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p2.nextToken());
                    assertEquals(i, p1.getIntValue());
                    assertEquals(i, p2.getIntValue());
                }

                assertToken(JsonToken.END_OBJECT, p1.nextToken());
                assertToken(JsonToken.END_OBJECT, p2.nextToken());

                p1.close();
                p2.close();
            }
            p0.close();
        }
    }

    private String _sharedDoc(String[] propNames, boolean add)
    {
        StringBuilder sb = new StringBuilder();
        sb.append("{ ");

        int len = propNames.length;
        for (int i = 0; i < len; ++i) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"');
            sb.append(add ? propNames[i] : propNames[len - (i+1)]);
            sb.append("\" : ");
            sb.append(i);
        }
        sb.append(" }");
        return sb.toString();
    }

    // as per name, for [core#207]
    @Test
    void issue207() throws Exception
    {
        ByteQuadsCanonicalizer nc = ByteQuadsCanonicalizerTest.seededRoot(-523743345);
        Field byteSymbolCanonicalizerField = JsonFactory.class.getDeclaredField("_byteSymbolCanonicalizer");
        byteSymbolCanonicalizerField.setAccessible(true);
        JsonFactory jsonF = new JsonFactory();
        byteSymbolCanonicalizerField.set(jsonF, nc);

        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("    \"expectedGCperPosition\": null");
        for (int i = 0; i < 60; ++i) {
            sb.append(",\n    \"").append(i + 1).append("\": null");
        }
        sb.append("\n}");

        try (JsonParser p = jsonF.createParser(testObjectReadContext(), utf8Bytes(sb.toString()))) {
            while (p.nextToken() != null) { }
        }
    }

    // [core#191]: similarly, but for "short" symbols:
    @Test
    void shortNameCollisions() throws Exception
    {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        for (int i = 0; i < 400; ++i) {
            if (i > 0) {
                sb.append(",\n");
            }
            sb.append('"');
            char c = (char) i;
            if (Character.isLetterOrDigit(c)) {
                sb.append((char) i);
            } else {
                sb.append(String.format("\\u%04x", i));
            }
            sb.append("\" : "+i);
        }
        final String doc = sb.append("}\n").toString();

        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(newStreamFactory(), mode, doc)) {
                while (p.nextToken() != null) { }
            }
        }
    }

    // And then one more test just for Bytes-based symbol table
    @Test
    void byteBasedSymbolTable() throws Exception
    {
        // combination of short, medium1/2, long names...
        final byte[] doc = utf8Bytes(a2q("{'abc':1, 'abc\\u0000':2, '\\u0000abc':3, "
                // then some medium
                +"'abc123':4,'abcd1234':5,"
                +"'abcd1234a':6,'abcd1234abcd':7,"
                +"'abcd1234abcd1':8"
                +"}"));

        JsonFactory f = newStreamFactory();
        JsonParser p = f.createParser(testObjectReadContext(), doc);
        ByteQuadsCanonicalizer symbols = _findSymbols(p);
        assertEquals(0, symbols.size());
        _streamThrough(p);
        assertEquals(8, symbols.size());
        p.close();

        // and, for fun, try again (twice)
        for (int i = 0; i < 2; ++i) {
            p = f.createParser(testObjectReadContext(), doc);
            _streamThrough(p);
            assertEquals(8, _findSymbols(p).size());
            p.close();
        }
    }

    private void _streamThrough(JsonParser p)
    {
        while (p.nextToken() != null) { }
    }

    private ByteQuadsCanonicalizer _findSymbols(JsonParser p) throws Exception
    {
        Field syms = p.getClass().getDeclaredField("_symbols");
        syms.setAccessible(true);
        return ((ByteQuadsCanonicalizer) syms.get(p));
    }

    // Hash collisions for char-backed parsers: 6 fragments that collide for
    // `CharsToNameCanonicalizer.HASH_MULT` (33), combined to 6^4 colliding names.
    // NOTE: problem does not necessarily affect byte-backed parsers since hash
    // calculation was completely changed in 2.6
    @Test
    void readerCollisions() throws Exception
    {
        final String[] fragments = { "9fa", "9g@", ":Ea", ":F@", ";$a", ";%@" };
        List<String> names = new ArrayList<>();
        for (String str1 : fragments) {
            for (String str2 : fragments) {
                for (String str3 : fragments) {
                    for (String str4 : fragments) {
                        names.add(str1+str2+str3+str4);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String field : names) {
            sb.append((sb.length() == 0) ? "{" : ",\n");
            sb.append('"').append(field).append("\":3");
        }
        final String doc = sb.append("}").toString();

        // First: attempt with exceptions turned on; should catch an exception
        JsonFactory failing = streamFactoryBuilder()
                .enable(JsonFactory.Feature.FAIL_ON_SYMBOL_HASH_OVERFLOW)
                .build();
        // but then without feature, should pass
        JsonFactory passing = streamFactoryBuilder()
                .disable(JsonFactory.Feature.FAIL_ON_SYMBOL_HASH_OVERFLOW)
                .build();
        for (int mode : ALL_TEXT_MODES) {
            try (JsonParser p = createParser(failing, mode, doc)) {
                JacksonException e = assertThrows(JacksonException.class,
                        () -> _streamThrough(p));
                verifyException(e, "Longest collision chain in symbol table");
                verifyException(e, "suspect a DoS attack");
            }
            try (JsonParser p = createParser(passing, mode, doc)) {
                _streamThrough(p);
            }
        }
    }
}

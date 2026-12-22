package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.testutil.MockDataInput;
import tools.jackson.core.util.JsonParserDelegate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests to verify {@link JsonParser#willInternPropertyNames()} works correctly
 * for various parser implementations and configuration settings; as well
 * as that names actually are (or are not) interned.
 *<p>
 * NOTE: uses new factories for every test, to start with empty symbol tables.
 *
 * @since 3.2
 */
class InternPropertyNamesTest extends JacksonCoreTestBase
{
    private final String DOC = "{\"a\":1}";

    // Tests with INTERN_PROPERTY_NAMES enabled, and disabled (3.x default)
    @Test
    void interningEnabledOrDisabled() throws Exception {
        for (boolean intern : new boolean[] { true, false }) {
            JsonFactory f = _factoryWith(intern, true);
            try (JsonParser p = createParserUsingStream(f, DOC, "UTF-8")) {
                assertEquals(intern, p.willInternPropertyNames());
            }
            try (JsonParser p = createParserUsingReader(f, DOC)) {
                assertEquals(intern, p.willInternPropertyNames());
            }
            try (JsonParser p = createParserForDataInput(f, new MockDataInput(DOC))) {
                assertEquals(intern, p.willInternPropertyNames());
            }
            try (JsonParser p = f.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
                assertEquals(intern, p.willInternPropertyNames());
            }
        }
    }

    // Names returned must be the interned instances, if (and only if) interning enabled
    // (merged from `SimpleParserTest`)
    @Test
    void interningOfNames() throws Exception
    {
        _testIntern(true, true, "a");
        _testIntern(true, false, "b");
        _testIntern(false, true, "c");
        _testIntern(false, false, "d");
    }

    private void _testIntern(boolean useStream, boolean enableIntern, String expName)
    {
        JsonFactory f = _factoryWith(enableIntern, true);
        assertEquals(enableIntern, f.isEnabled(JsonFactory.Feature.INTERN_PROPERTY_NAMES));
        final String JSON = "{ \""+expName+"\" : 1}";
        try (JsonParser p = useStream ?
                createParserUsingStream(f, JSON, "UTF-8") : createParserUsingReader(f, JSON)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            // needs to be same of course
            String actName = p.currentName();
            assertEquals(expName, actName);
            if (enableIntern) {
                assertSame(expName, actName);
            } else {
                assertNotSame(expName, actName);
            }
        }
    }

    // INTERN_PROPERTY_NAMES only takes effect when canonicalization is enabled.
    @Test
    void interningDisabledWhenCanonicalizationDisabled() throws Exception {
        JsonFactory f = _factoryWith(true, false);
        try (JsonParser p = createParserUsingStream(f, DOC, "UTF-8")) {
            _verifyNonInternedName(p);
        }
        try (JsonParser p = createParserUsingReader(f, DOC)) {
            _verifyNonInternedName(p);
        }
        try (JsonParser p = createParserForDataInput(f, new MockDataInput(DOC))) {
            _verifyNonInternedName(p);
        }
        try (JsonParser p = f.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            assertFalse(p.willInternPropertyNames());
        }

        JsonFactory f2 = _factoryWith(false, false);
        try (JsonParser p = createParserUsingStream(f2, DOC, "UTF-8")) {
            _verifyNonInternedName(p);
        }
    }

    // Test with default factory settings
    @Test
    void interningWithDefaultFactory() throws Exception {
        JsonFactory f = new JsonFactory();
        assertFalse(f.isEnabled(TokenStreamFactory.Feature.INTERN_PROPERTY_NAMES));
        try (JsonParser p = createParserUsingStream(f, DOC, "UTF-8")) {
            assertFalse(p.willInternPropertyNames());
        }
        try (JsonParser p = createParserUsingReader(f, DOC)) {
            assertFalse(p.willInternPropertyNames());
        }
    }

    // Test delegation via JsonParserDelegate
    @Test
    void interningDelegation() throws Exception {
        JsonFactory internF = _factoryWith(true, true);
        JsonFactory noInternF = _factoryWith(false, true);
        try (JsonParser p = createParserUsingStream(internF, DOC, "UTF-8")) {
            JsonParserDelegate del = new JsonParserDelegate(p);
            assertTrue(del.willInternPropertyNames());
        }
        try (JsonParser p = createParserUsingReader(noInternF, DOC)) {
            JsonParserDelegate del = new JsonParserDelegate(p);
            assertFalse(del.willInternPropertyNames());
        }
    }

    private JsonFactory _factoryWith(boolean intern, boolean canonicalize) {
        return JsonFactory.builder()
                .configure(TokenStreamFactory.Feature.INTERN_PROPERTY_NAMES, intern)
                .configure(TokenStreamFactory.Feature.CANONICALIZE_PROPERTY_NAMES, canonicalize)
                .build();
    }

    private void _verifyNonInternedName(JsonParser p) throws Exception {
        assertFalse(p.willInternPropertyNames());
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        String name = p.currentName();
        assertEquals("a", name);
        assertNotSame("a", name);
    }
}

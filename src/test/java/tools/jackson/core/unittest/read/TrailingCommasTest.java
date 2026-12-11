package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.json.UTF8DataInputJsonParser;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

public class TrailingCommasTest extends JacksonCoreTestBase
{
    // All combinations of ALLOW_MISSING_VALUES and ALLOW_TRAILING_COMMA
    private final static JsonFactory[] FACTORIES = {
        JSON_FACTORY,
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_MISSING_VALUES).build(),
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_TRAILING_COMMA).build(),
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_MISSING_VALUES,
                JsonReadFeature.ALLOW_TRAILING_COMMA).build()
    };

    @FunctionalInterface
    interface ParserCheck {
        void check(JsonParser p, boolean missingValues, boolean trailingComma) throws Exception;
    }

    @Test
    void arrayBasic() throws Exception {
        _testAll("[\"a\", \"b\"]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            _assertStrings(p, "a", "b");
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            _assertEnd(p);
        });
    }

    @Test
    void arrayInnerComma() throws Exception {
        _testAll("[\"a\",, \"b\"]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            _assertStrings(p, "a");
            if (!missing) {
                _assertUnexpected(p, ',');
                return;
            }
            assertToken(JsonToken.VALUE_NULL, p.nextToken());
            _assertStrings(p, "b");
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            _assertEnd(p);
        });
    }

    @Test
    void arrayLeadingComma() throws Exception {
        _testAll("[,\"a\", \"b\"]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            if (!missing) {
                _assertUnexpected(p, ',');
                return;
            }
            assertToken(JsonToken.VALUE_NULL, p.nextToken());
            _assertStrings(p, "a", "b");
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            _assertEnd(p);
        });
    }

    @Test
    void arrayTrailingComma() throws Exception {
        _testAll("[\"a\", \"b\",]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            _assertStrings(p, "a", "b");
            // ALLOW_TRAILING_COMMA takes priority over ALLOW_MISSING_VALUES
            if (trailing) {
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                _assertEnd(p);
            } else if (missing) {
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                _assertEnd(p);
            } else {
                _assertUnexpected(p, ']');
            }
        });
    }

    @Test
    void arrayTrailingCommas() throws Exception {
        _testAll("[\"a\", \"b\",,]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            _assertStrings(p, "a", "b");
            // ALLOW_TRAILING_COMMA takes priority over ALLOW_MISSING_VALUES
            if (missing) {
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                if (!trailing) {
                    assertToken(JsonToken.VALUE_NULL, p.nextToken());
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                _assertEnd(p);
            } else {
                _assertUnexpected(p, ',');
            }
        });
    }

    @Test
    void arrayTrailingCommasTriple() throws Exception {
        _testAll("[\"a\", \"b\",,,]", (p, missing, trailing) -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            _assertStrings(p, "a", "b");
            // ALLOW_TRAILING_COMMA takes priority over ALLOW_MISSING_VALUES
            if (missing) {
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                assertToken(JsonToken.VALUE_NULL, p.nextToken());
                if (!trailing) {
                    assertToken(JsonToken.VALUE_NULL, p.nextToken());
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                _assertEnd(p);
            } else {
                _assertUnexpected(p, ',');
            }
        });
    }

    @Test
    void objectBasic() throws Exception {
        _testAll("{\"a\": true, \"b\": false}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            _assertObjectEntries(p);
            assertToken(JsonToken.END_OBJECT, p.nextToken());
            _assertEnd(p);
        });
    }

    @Test
    void objectInnerComma() throws Exception {
        _testAll("{\"a\": true,, \"b\": false}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("a", p.getString());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            _assertUnexpected(p, ',');
        });
    }

    @Test
    void objectLeadingComma() throws Exception {
        _testAll("{,\"a\": true, \"b\": false}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            _assertUnexpected(p, ',');
        });
    }

    @Test
    void objectTrailingComma() throws Exception {
        _testAll("{\"a\": true, \"b\": false,}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            _assertObjectEntries(p);
            if (trailing) {
                assertToken(JsonToken.END_OBJECT, p.nextToken());
                _assertEnd(p);
            } else {
                _assertUnexpected(p, '}');
            }
        });
    }

    @Test
    void objectTrailingCommaWithNextFieldName() throws Exception {
        _testAll("{\"a\": true, \"b\": false,}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertEquals("b", p.nextName());
            assertToken(JsonToken.VALUE_FALSE, p.nextToken());

            if (trailing) {
                assertNull(p.nextName());
                assertToken(JsonToken.END_OBJECT, p.currentToken());
                _assertEnd(p);
            } else {
                StreamReadException e = assertThrows(StreamReadException.class, p::nextName);
                verifyException(e, "Unexpected character ('}' (code 125))");
            }
        });
    }

    @Test
    void objectTrailingCommaWithNextFieldNameStr() throws Exception {
        _testAll("{\"a\": true, \"b\": false,}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertTrue(p.nextName(new SerializedString("a")));
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertTrue(p.nextName(new SerializedString("b")));
            assertToken(JsonToken.VALUE_FALSE, p.nextToken());

            if (trailing) {
                assertFalse(p.nextName(new SerializedString("c")));
                assertToken(JsonToken.END_OBJECT, p.currentToken());
                _assertEnd(p);
            } else {
                StreamReadException e = assertThrows(StreamReadException.class,
                        () -> p.nextName(new SerializedString("c")));
                verifyException(e, "Unexpected character ('}' (code 125))");
            }
        });
    }

    @Test
    void objectTrailingCommas() throws Exception {
        _testAll("{\"a\": true, \"b\": false,,}", (p, missing, trailing) -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            _assertObjectEntries(p);
            _assertUnexpected(p, ',');
        });
    }

    // [core#616]: root-level comma not accepted even with ALLOW_MISSING_VALUES
    // (merged from former `TrailingCommas616Test`)
    @Test
    void rootLevelComma616() throws Exception {
        _testAll(",", (p, missing, trailing) -> _assertUnexpected(p, ','));
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private void _testAll(String json, ParserCheck check) throws Exception {
        for (JsonFactory f : FACTORIES) {
            final boolean missing = f.isEnabled(JsonReadFeature.ALLOW_MISSING_VALUES);
            final boolean trailing = f.isEnabled(JsonReadFeature.ALLOW_TRAILING_COMMA);
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, json)) {
                    check.check(p, missing, trailing);
                } catch (AssertionError e) {
                    throw new AssertionError("Failed for mode " + mode
                            + ", ALLOW_MISSING_VALUES: " + missing
                            + ", ALLOW_TRAILING_COMMA: " + trailing + ": " + e.getMessage(), e);
                }
            }
        }
    }

    private void _assertStrings(JsonParser p, String... values) {
        for (String value : values) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals(value, p.getString());
        }
    }

    private void _assertObjectEntries(JsonParser p) {
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.getString());
        assertToken(JsonToken.VALUE_TRUE, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.getString());
        assertToken(JsonToken.VALUE_FALSE, p.nextToken());
    }

    private void _assertEnd(JsonParser p) {
        // Issue #325
        if (!(p instanceof UTF8DataInputJsonParser)) {
            JsonToken next = p.nextToken();
            assertNull(next, "expected end of stream but found " + next);
        }
    }

    private void _assertUnexpected(JsonParser p, char c) {
        StreamReadException e = assertThrows(StreamReadException.class, p::nextToken);
        verifyException(e, String.format("Unexpected character ('%s' (code %d))", c, (int) c));
    }
}

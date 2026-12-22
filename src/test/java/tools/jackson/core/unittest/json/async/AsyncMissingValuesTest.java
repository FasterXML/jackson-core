package tools.jackson.core.unittest.json.async;

import java.util.*;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonFactoryBuilder;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link JsonReadFeature#ALLOW_MISSING_VALUES} and
 * {@link JsonReadFeature#ALLOW_TRAILING_COMMA} handling, in Arrays and Objects.
 */
public class AsyncMissingValuesTest extends AsyncTestBase
{
    static Collection<EnumSet<JsonReadFeature>> getTestCases()
    {
        return List.of(EnumSet.noneOf(JsonReadFeature.class),
                EnumSet.of(JsonReadFeature.ALLOW_MISSING_VALUES),
                EnumSet.of(JsonReadFeature.ALLOW_TRAILING_COMMA),
                EnumSet.of(JsonReadFeature.ALLOW_MISSING_VALUES, JsonReadFeature.ALLOW_TRAILING_COMMA));
    }

    /*
    /**********************************************************************
    /* Arrays
    /**********************************************************************
     */

    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void arrayInnerComma(Set<JsonReadFeature> features) throws Exception
    {
        try (AsyncReaderWrapper p = _createParser(features, "[\"a\",, \"b\"]")) {
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            _assertString(p, "a");
            if (!features.contains(JsonReadFeature.ALLOW_MISSING_VALUES)) {
                _assertUnexpected(p, ',');
                return;
            }
            assertToken(JsonToken.VALUE_NULL, p.nextToken());
            _assertString(p, "b");
            _assertEnd(p, JsonToken.END_ARRAY);
        }
    }

    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void arrayLeadingComma(Set<JsonReadFeature> features) throws Exception
    {
        try (AsyncReaderWrapper p = _createParser(features, "[,\"a\", \"b\"]")) {
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            if (!features.contains(JsonReadFeature.ALLOW_MISSING_VALUES)) {
                _assertUnexpected(p, ',');
                return;
            }
            assertToken(JsonToken.VALUE_NULL, p.nextToken());
            _assertString(p, "a");
            _assertString(p, "b");
            _assertEnd(p, JsonToken.END_ARRAY);
        }
    }

    // ALLOW_TRAILING_COMMA takes priority over ALLOW_MISSING_VALUES
    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void arrayTrailingCommas(Set<JsonReadFeature> features) throws Exception
    {
        final boolean missingOk = features.contains(JsonReadFeature.ALLOW_MISSING_VALUES);
        final boolean trailingOk = features.contains(JsonReadFeature.ALLOW_TRAILING_COMMA);
        // 1, 2 and 3 trailing commas
        for (int commas = 1; commas <= 3; ++commas) {
            try (AsyncReaderWrapper p = _createParser(features, "[\"a\", \"b\"" + ",".repeat(commas) + "]")) {
                assertEquals(JsonToken.START_ARRAY, p.nextToken());
                _assertString(p, "a");
                _assertString(p, "b");
                if (missingOk) {
                    // one null per comma, except for trailing one, if allowed
                    for (int i = trailingOk ? 1 : 0; i < commas; ++i) {
                        assertToken(JsonToken.VALUE_NULL, p.nextToken());
                    }
                    _assertEnd(p, JsonToken.END_ARRAY);
                } else if (trailingOk && commas == 1) {
                    _assertEnd(p, JsonToken.END_ARRAY);
                } else {
                    _assertUnexpected(p, (commas == 1) ? ']' : ',');
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Objects
    /**********************************************************************
     */

    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void objectBasic(Set<JsonReadFeature> features) throws Exception
    {
        try (AsyncReaderWrapper p = _createParser(features, "{\"a\": true, \"b\": false}")) {
            _assertObjectStart(p);
            _assertEnd(p, JsonToken.END_OBJECT);
        }
    }

    // Missing values never allowed for Objects
    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void objectExtraCommas(Set<JsonReadFeature> features) throws Exception
    {
        try (AsyncReaderWrapper p = _createParser(features, "{\"a\": true,, \"b\": false}")) {
            assertEquals(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("a", p.currentText());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            _assertUnexpected(p, ',');
        }
        try (AsyncReaderWrapper p = _createParser(features, "{,\"a\": true, \"b\": false}")) {
            assertEquals(JsonToken.START_OBJECT, p.nextToken());
            _assertUnexpected(p, ',');
        }
        try (AsyncReaderWrapper p = _createParser(features, "{\"a\": true, \"b\": false,,}")) {
            _assertObjectStart(p);
            _assertUnexpected(p, ',');
        }
    }

    @MethodSource("getTestCases")
    @ParameterizedTest(name = "Features {0}")
    void objectTrailingComma(Set<JsonReadFeature> features) throws Exception
    {
        try (AsyncReaderWrapper p = _createParser(features, "{\"a\": true, \"b\": false,}")) {
            _assertObjectStart(p);
            if (features.contains(JsonReadFeature.ALLOW_TRAILING_COMMA)) {
                _assertEnd(p, JsonToken.END_OBJECT);
            } else {
                _assertUnexpected(p, '}');
            }
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private void _assertObjectStart(AsyncReaderWrapper p)
    {
        assertEquals(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.currentText());
        assertToken(JsonToken.VALUE_TRUE, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentText());
        assertToken(JsonToken.VALUE_FALSE, p.nextToken());
    }

    private void _assertString(AsyncReaderWrapper p, String exp)
    {
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(exp, p.currentText());
    }

    private void _assertEnd(AsyncReaderWrapper p, JsonToken endMarker)
    {
        assertToken(endMarker, p.nextToken());
        JsonToken next = p.nextToken();
        assertNull(next, "expected end of stream but found " + next);
    }

    private void _assertUnexpected(AsyncReaderWrapper p, char c)
    {
        try {
            p.nextToken();
            fail("No exception thrown");
        } catch (StreamReadException e) {
            verifyException(e, String.format("Unexpected character ('%s' (code %d))", c, (int) c));
        }
    }

    private AsyncReaderWrapper _createParser(Set<JsonReadFeature> features, String doc)
    {
        JsonFactoryBuilder b = JsonFactory.builder();
        for (JsonReadFeature feature : features) {
            b = b.enable(feature);
        }
        int bytesPerRead = 3; // should vary but...
        return asyncForBytes(b.build(), bytesPerRead, _jsonDoc(doc), 0);
    }
}

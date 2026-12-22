package tools.jackson.core.unittest.json;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for verifying that additional <code>JsonParser.Feature</code>
 * and {@link JsonReadFeature}
 * settings work as expected.
 */
class JsonReadFeaturesTest
    extends JacksonCoreTestBase
{
    // Modes to test non-default settings with
    private final static int[] MODES = new int[] { MODE_INPUT_STREAM, MODE_READER };

    private final static JsonFactory NO_CTRL_CHARS_F = JsonFactory.builder()
            .disable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .build();

    private final static JsonFactory CTRL_CHARS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .build();

    private final static JsonFactory RS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_RS_CONTROL_CHAR)
            .build();

    @Test
    void defaultSettings() throws Exception
    {
        for (int mode : new int[] { MODE_INPUT_STREAM, MODE_READER, MODE_DATA_INPUT }) {
            try (JsonParser p = createParser(mode, "{}")) {
                assertFalse(p.canReadObjectId());
                assertFalse(p.canReadTypeId());

                // [core#619]:
                assertFalse(p.streamReadCapabilities().isEnabled(StreamReadCapability.DUPLICATE_PROPERTIES));
                assertFalse(p.streamReadCapabilities().isEnabled(StreamReadCapability.SCALARS_AS_OBJECTS));
                assertFalse(p.streamReadCapabilities().isEnabled(StreamReadCapability.UNTYPED_SCALARS));
            }
        }
    }

    @Test
    void deprecatedDefaultSettings() throws Exception
    {
        assertFalse(JSON_FACTORY.isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS));
        assertFalse(JSON_FACTORY.isEnabled(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS));
        assertFalse(JSON_FACTORY.isEnabled(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES));
        assertFalse(JSON_FACTORY.isEnabled(JsonReadFeature.ALLOW_SINGLE_QUOTES));
    }

    @Test
    void quotesRequired() throws Exception
    {
        for (int mode : MODES) {
            try (JsonParser p = createParser(mode, "{ test : 3 }")) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                p.nextToken();
                fail("Expected exception");
            } catch (StreamReadException e) {
                verifyException(e, "was expecting double-quote to start");
            }
        }
    }

    @Test
    void tabsDefault() throws Exception
    {
        for (int mode : MODES) {
            // First, let's see that by default unquoted tabs are illegal
            try (JsonParser p = createParser(NO_CTRL_CHARS_F, mode, "[\"tab:\t\"]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                p.nextToken();
                p.getString();
                fail("Expected exception");
            } catch (StreamReadException e) {
                verifyException(e, "Illegal unquoted character");
            }
        }
    }

    @Test
    void tabsEnabled() throws Exception
    {
        for (int mode : MODES) {
            _verifyObject(createParser(CTRL_CHARS_F, mode, "{ "+q("a\tb")+" : "+q("\t")+"}"),
                    "a\tb", "\t");
        }
    }

    @Test
    void recordSeparatorDefault() throws Exception
    {
        for (int mode : MODES) {
            try (JsonParser p = createParser(mode, "[\"val:\"]\u001E")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                try {
                    p.nextToken(); // val
                    p.nextToken(); // ]
                    p.nextToken(); // RS token
                    fail("Expected exception");
                } catch (StreamReadException e) {
                    verifyException(e, "Illegal character ((CTRL-CHAR");
                    verifyException(e, "consider enabling `JsonReadFeature.ALLOW_RS_CONTROL_CHAR`");
                }
            }
        }
    }

    @Test
    void recordSeparatorEnabled() throws Exception
    {
        for (int mode : MODES) {
            JsonParser p = createParser(RS_F, mode, "{ "+q("key")+" : "+q("value")+"}\u001E");
            _verifyObject(p, "key", "value");
        }
    }

    // Verify single-property Object; then read one more token, close
    private void _verifyObject(JsonParser p, String name, String value) throws Exception
    {
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(name, p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(value, p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.nextToken(); // RS token, if any
        p.close();
    }
}

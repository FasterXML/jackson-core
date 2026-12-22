package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class NonStandardAposQuotedNamesTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory APOS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    @Test
    void singleQuotes() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testSingleQuotesDefault(mode);
            _testSingleQuotesEnabled(mode);
            _testSingleQuotesEscaped(mode);
        }
    }

    /*
    /****************************************************************
    /* Secondary test methods
    /****************************************************************
     */

    /**
     * Test to verify that the default parser settings do not
     * accept single-quotes for String values (field names,
     * textual values)
     */
    private void _testSingleQuotesDefault(int mode) throws Exception
    {
        // First, let's see that by default they are not allowed
        String JSON = "[ 'text' ]";
        try (JsonParser p = createParser(JSON_FACTORY, mode, JSON)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            p.nextToken();
            fail("Expected exception");
        } catch (StreamReadException e) {
            verifyException(e, "Unexpected character ('''");
        }

        JSON = "{ 'a':1 }";
        try (JsonParser p = createParser(JSON_FACTORY, mode, JSON)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            p.nextToken();
            fail("Expected exception");
        } catch (StreamReadException e) {
            verifyException(e, "Unexpected character ('''");
        }
    }

    /**
     * Test to verify optional handling of single quotes,
     * to allow handling invalid (but, alas, common) JSON.
     */
    private void _testSingleQuotesEnabled(int mode) throws Exception
    {
        String JSON = "{ 'a' : 1, \"foobar\": 'b', '_abc\\u00A0e\\'23\\'':'d\\'foo\\'', '\"' : '\"\"', '':'' }";
        JsonParser p = createParser(APOS_F, mode, JSON);

        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.getString());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals("1", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("foobar", p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("b", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("_abc\u00A0e'23'", p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("d'foo'", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("\"", p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        //assertEquals("\"\"", p.getText());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("", p.getString());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("", p.getString());

        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.close();


        JSON = "{'b':1,'array':[{'b':3}],'ob':{'b':4,'x':0,'y':3,'a':false }}";
        p = createParser(APOS_F, mode, JSON);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(3, p.getIntValue());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(4, p.getIntValue());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("x", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(0, p.getIntValue());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("y", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(3, p.getIntValue());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.currentName());
        assertToken(JsonToken.VALUE_FALSE, p.nextToken());

        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.close();
    }

    // test to verify that we implicitly allow escaping of apostrophe
    private void _testSingleQuotesEscaped(int mode) throws Exception
    {
        String JSON = "[ '16\\'' ]";
        JsonParser p = createParser(APOS_F, mode, JSON);

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("16'", p.getString());
        assertToken(JsonToken.END_ARRAY, p.nextToken());
        p.close();
    }

    // [core#721]: specific issue with enclosed unescaped double quotes
    @Test
    void singleQuotedKeysAndValues721() throws Exception
    {
        for (int mode : ALL_MODES) {
            // empty
            _testSingleQuotedKeys721(mode, "{ '\"\"': 'value'}", "\"\"");
            _testSingleQuotedValues721(mode, "{ \"bar\": '\"\"'}", "\"\"");
            // non-empty
            _testSingleQuotedKeys721(mode, "{ '\"key\"': 'value'}", "\"key\"");
            _testSingleQuotedValues721(mode, "{ \"bar\": '\"stuff\"'}", "\"stuff\"");
        }
    }

    private void _testSingleQuotedKeys721(int mode, String doc, String expKey) throws Exception
    {
        JsonParser p = createParser(APOS_F, mode, doc);

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertEquals(expKey, p.nextName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("value", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.close();
    }

    private void _testSingleQuotedValues721(int mode, String doc, String expValue) throws Exception
    {
        JsonParser p = createParser(APOS_F, mode, doc);

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertEquals("bar", p.nextName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(expValue, p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        p.close();
    }
}

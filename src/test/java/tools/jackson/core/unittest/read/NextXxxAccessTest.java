package tools.jackson.core.unittest.read;

import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.JsonTokenId;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

class NextXxxAccessTest
    extends JacksonCoreTestBase
{
    @Test
    void isNextTokenName() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testIsNextTokenName1(mode);
            _testIsNextTokenName3(mode);
            _testIsNextTokenName4(mode);
            _testIsNextTokenName5(mode);
        }
    }

    // [jackson-core#34]
    @Test
    void issue34() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testIssue34(mode);
        }
    }

    // [jackson-core#38] with nextFieldName
    @Test
    void issue38() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testIssue38(mode);
        }
    }

    @Test
    void nextNameWithLongContent() throws Exception
    {
        // 10-Dec-2026, tatu: Reduced from 5 megs for faster test runs; still has
        //   enough (~60k) unique names to exceed maximum symbol table sizes
        final int SIZE = 1_250_000;
        StringBuilder sb = new StringBuilder(SIZE + 20);

        sb.append("{");
        Random rnd = new Random(1);
        int count = 0;
        while (sb.length() < SIZE) {
            ++count;
            if (sb.length() > 1) {
                sb.append(", ");
            }
            int val = rnd.nextInt();
            sb.append("\"f").append(val).append("\":").append(val % 1000);
        }
        sb.append("}");
        final String DOC = sb.toString();

        for (int mode : ALL_MODES) {
            _testNextNameWithLong(mode, DOC, count);
        }
    }

    // for [core#220]: problem with `nextFieldName(str)`, indented content
    @Test
    void nextNameWithIndentation() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testNextFieldNameIndent(mode);
        }
    }

    @Test
    void basicNextName() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testBasicNextName(mode);
        }
    }

    @Test
    void nextTextValue() throws Exception
    {
        for (int mode : ALL_MODES) {
            _textNextText(mode);
        }
    }

    @Test
    void nextIntValue() throws Exception
    {
        for (int mode : ALL_MODES) {
            _textNextInt(mode);
        }
    }

    @Test
    void nextLongValue() throws Exception
    {
        for (int mode : ALL_MODES) {
            _textNextLong(mode);
        }
    }

    @Test
    void nextBooleanValue() throws Exception
    {
        for (int mode : ALL_MODES) {
            _textNextBoolean(mode);
        }
    }

    /*
    /********************************************************
    /* Actual test code
    /********************************************************
     */

    private void _testIsNextTokenName1(int mode) throws Exception
    {
        final String DOC = "{\"name\":123,\"name2\":14,\"x\":\"name\"}";
        JsonParser p = createParser(mode, DOC);
        final SerializedString NAME = new SerializedString("name");
        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertEquals(JsonTokenId.ID_START_OBJECT, p.currentTokenId());
        assertTrue(p.nextName(NAME));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals(NAME.getValue(), p.currentName());
        assertEquals(NAME.getValue(), p.getString());
        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(123, p.getIntValue());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("name2", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        // do NOT check number value, to enforce skipping

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("x", p.currentName());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.VALUE_STRING, p.currentToken());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.END_OBJECT, p.currentToken());

        if (mode != MODE_DATA_INPUT) {
            assertFalse(p.nextName(NAME));
            assertNull(p.currentToken());
        }
        p.close();

        // Actually, try again with slightly different sequence...
        p = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertFalse(p.nextName(new SerializedString("Nam")));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals(NAME.getValue(), p.currentName());
        assertEquals(NAME.getValue(), p.getString());
        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(123, p.getIntValue());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("name2", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("x", p.currentName());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.VALUE_STRING, p.currentToken());

        assertFalse(p.nextName(NAME));
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertFalse(p.nextName(NAME));
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _testIsNextTokenName3(int mode) throws Exception
    {
        final String DOC = "{\"name\":123,\"name2\":14,\"x\":\"name\"}";
        JsonParser p = createParser(mode, DOC);
        assertNull(p.nextName());
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertEquals("name", p.nextName());
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("name", p.currentName());
        assertEquals("name", p.getString());
        assertNull(p.nextName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(123, p.getIntValue());

        assertEquals("name2", p.nextName());
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("name2", p.currentName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

        assertEquals("x", p.nextName());
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("x", p.currentName());

        assertNull(p.nextName());
        assertToken(JsonToken.VALUE_STRING, p.currentToken());

        assertNull(p.nextName());
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextName());
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _testIsNextTokenName4(int mode) throws Exception
    {
        final String DOC = "{\"name\":-123,\"name2\":99}";
        JsonParser p = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertTrue(p.nextName(new SerializedString("name")));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(-123, p.getIntValue());

        assertTrue(p.nextName(new SerializedString("name2")));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(99, p.getIntValue());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextToken());
        }
        p.close();
    }

    private void _testIsNextTokenName5(int mode) throws Exception
    {
        final String DOC = "{\"name\":\t\r{ },\"name2\":null}";
        JsonParser p = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertTrue(p.nextName(new SerializedString("name")));
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertTrue(p.nextName(new SerializedString("name2")));
        assertToken(JsonToken.VALUE_NULL, p.nextToken());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextToken());
        }
        p.close();
    }

    private void _testNextFieldNameIndent(int mode) throws Exception
    {
        final String DOC = "{\n  \"name\" : \n  [\n  ]\n   }";
        JsonParser p = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertTrue(p.nextName(new SerializedString("name")));

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertFalse(p.nextName(new SerializedString("x")));
        assertToken(JsonToken.END_ARRAY, p.currentToken());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextToken());
        }
        p.close();
    }

    private void _textNextText(int mode) throws Exception
    {
        final String DOC = """
                {"a":"123","b":5,"c":[false,"foo"]}""";
        JsonParser p = createParser(mode, DOC);
        assertNull(p.nextStringValue());
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertNull(p.nextStringValue());
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("a", p.currentName());

        assertEquals("123", p.nextStringValue());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertNull(p.nextName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());

        assertEquals("c", p.nextName());

        assertNull(p.nextStringValue());
        assertToken(JsonToken.START_ARRAY, p.currentToken());
        assertNull(p.nextStringValue());
        assertToken(JsonToken.VALUE_FALSE, p.currentToken());
        assertEquals("foo", p.nextStringValue());

        assertNull(p.nextStringValue());
        assertToken(JsonToken.END_ARRAY, p.currentToken());
        assertNull(p.nextStringValue());
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextStringValue());
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _textNextInt(int mode) throws Exception
    {
        final String DOC = """
                {"a":"123","b":5,"c":[false,456]}""";
        JsonParser p = createParser(mode, DOC);
        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("a", p.currentName());

        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.VALUE_STRING, p.currentToken());
        assertEquals("123", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertEquals(5, p.nextIntValue(0));

        assertEquals("c", p.nextName());

        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.START_ARRAY, p.currentToken());
        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.VALUE_FALSE, p.currentToken());
        assertEquals(456, p.nextIntValue(0));

        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.END_ARRAY, p.currentToken());
        assertEquals(0, p.nextIntValue(0));
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertEquals(0, p.nextIntValue(0));
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _textNextLong(int mode) throws Exception
    {
        final String DOC = """
                {"a":"xyz","b":-59,"c":[false,-1]}""";
        JsonParser p = createParser(mode, DOC);
        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("a", p.currentName());

        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.VALUE_STRING, p.currentToken());
        assertEquals("xyz", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertEquals(-59L, p.nextLongValue(0L));

        assertEquals("c", p.nextName());

        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.START_ARRAY, p.currentToken());
        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.VALUE_FALSE, p.currentToken());
        assertEquals(-1L, p.nextLongValue(0L));

        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.END_ARRAY, p.currentToken());
        assertEquals(0L, p.nextLongValue(0L));
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertEquals(0L, p.nextLongValue(0L));
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _textNextBoolean(int mode) throws Exception
    {
        final String DOC = """
                {"a":"xyz","b":true,"c":[false,0]}""";
        JsonParser p = createParser(mode, DOC);
        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.START_OBJECT, p.currentToken());
        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
        assertEquals("a", p.currentName());

        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.VALUE_STRING, p.currentToken());
        assertEquals("xyz", p.getString());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());
        assertEquals(Boolean.TRUE, p.nextBooleanValue());

        assertEquals("c", p.nextName());

        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.START_ARRAY, p.currentToken());
        assertEquals(Boolean.FALSE, p.nextBooleanValue());
        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(0, p.getIntValue());

        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.END_ARRAY, p.currentToken());
        assertNull(p.nextBooleanValue());
        assertToken(JsonToken.END_OBJECT, p.currentToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(p.nextBooleanValue());
            assertNull(p.currentToken());
        }
        p.close();
    }

    private void _testIssue34(int mode) throws Exception
    {
        final int TESTROUNDS = 223;
        // build the big document to trigger issue
        final String DOC = "{ \"fieldName\": 1 }".repeat(TESTROUNDS);

        SerializableString fieldName = new SerializedString("fieldName");
        JsonParser parser = createParser(mode, DOC);

        for (int i = 0; i < TESTROUNDS - 1; i++) {
            assertEquals(JsonToken.START_OBJECT, parser.nextToken());

            // These will succeed
            assertTrue(parser.nextName(fieldName));

            parser.nextLongValue(-1);
            assertEquals(JsonToken.END_OBJECT, parser.nextToken());
        }

        assertEquals(JsonToken.START_OBJECT, parser.nextToken());

        // This will fail
        assertTrue(parser.nextName(fieldName));
        parser.close();
    }

    private void _testIssue38(int mode) throws Exception
    {
        final String DOC = "{\"field\" :\"value\"}";
        SerializableString fieldName = new SerializedString("field");
        JsonParser parser = createParser(mode, DOC);
        assertEquals(JsonToken.START_OBJECT, parser.nextToken());
        assertTrue(parser.nextName(fieldName));
        assertEquals(JsonToken.VALUE_STRING, parser.nextToken());
        assertEquals("value", parser.getString());
        assertEquals(JsonToken.END_OBJECT, parser.nextToken());
        if (mode != MODE_DATA_INPUT) {
            assertNull(parser.nextToken());
        }
        parser.close();
    }

    private void _testNextNameWithLong(int mode, String DOC, int count) throws Exception
    {
        JsonParser parser = createParser(mode, DOC);
        assertToken(JsonToken.START_OBJECT, parser.nextToken());
        Random rnd = new Random(1);
        for (int i = 0; i < count; ++i) {
            int exp = rnd.nextInt();
            SerializableString expName = new SerializedString("f"+exp);
            assertTrue(parser.nextName(expName));
            assertToken(JsonToken.VALUE_NUMBER_INT, parser.nextToken());
            assertEquals(exp % 1000, parser.getIntValue());
        }
        assertToken(JsonToken.END_OBJECT, parser.nextToken());
        parser.close();
    }

    private void _testBasicNextName(int mode) throws Exception
    {
        final String DOC = """
                { "data" : { "primary" : -15, "vector" : [ "yes", false ], "misc" : null, "name" : "Bob"  },\n  "array" : [ true,   {"message":"hello", "value" : 42, "misc" : [1, 2] }, null, 0.25 ]\n}""";

        JsonParser p = createParser(mode, DOC);

        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("data", p.currentName());
        assertToken(JsonToken.START_OBJECT, p.nextToken());

        assertEquals("primary", p.nextName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(-15, p.getIntValue());

        assertEquals("vector", p.nextName());
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("yes", p.getString());
        assertToken(JsonToken.VALUE_FALSE, p.nextToken());
        assertToken(JsonToken.END_ARRAY, p.nextToken());

        assertEquals("misc", p.nextName());
        assertToken(JsonToken.VALUE_NULL, p.nextToken());

        assertEquals("name", p.nextName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("Bob", p.getString());

        assertNull(p.nextName());
        assertToken(JsonToken.END_OBJECT, p.currentToken());

        assertEquals("array", p.nextName());
        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_TRUE, p.nextToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertEquals("message", p.nextName());
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals("hello", p.getString());
        assertEquals("value", p.nextName());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(42, p.getIntValue());
        assertEquals("misc", p.nextName());

        assertToken(JsonToken.START_ARRAY, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(1, p.getIntValue());
        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(2, p.getIntValue());

        assertNull(p.nextName());
        assertToken(JsonToken.END_ARRAY, p.currentToken());

        assertToken(JsonToken.END_OBJECT, p.nextToken());

        assertToken(JsonToken.VALUE_NULL, p.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());

        assertToken(JsonToken.END_ARRAY, p.nextToken());

        assertToken(JsonToken.END_OBJECT, p.nextToken());

        p.close();
    }
}

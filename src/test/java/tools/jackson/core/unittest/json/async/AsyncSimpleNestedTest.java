package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncSimpleNestedTest extends AsyncTestBase
{
    private final JsonFactory JSON_F = newStreamFactory();

    private final static int[] BYTES_PER_READ = { 100, 3, 1 };

    /*
    /**********************************************************************
    /* Test methods, success
    /**********************************************************************
     */

    @Test
    void stuffInObject() throws Exception
    {
        byte[] data = _jsonDoc("""
                {"foobar":[1,2,-999],"emptyObject":{},"emptyArray":[], "other":{"":null} }""");
        for (int offset : new int[] { 0, 1 }) {
            for (int readSize : BYTES_PER_READ) {
                _testStuffInObject(data, offset, readSize);
            }
        }
    }

    private void _testStuffInObject(byte[] data, int offset, int readSize)
    {
        try (AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, data, offset)) {
            assertToken(JsonToken.START_OBJECT, r.nextToken());
            assertFalse(r.parser().hasStringCharacters());

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals("foobar", r.currentName());
            assertToken(JsonToken.START_ARRAY, r.nextToken());
            assertEquals("[", r.currentText());
            assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
            assertEquals(1, r.getIntValue());
            assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
            assertEquals(2, r.getIntValue());
            assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
            assertEquals(-999, r.getIntValue());
            assertToken(JsonToken.END_ARRAY, r.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals("emptyObject", r.currentName());
            assertToken(JsonToken.START_OBJECT, r.nextToken());
            assertToken(JsonToken.END_OBJECT, r.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals("emptyArray", r.currentName());
            assertToken(JsonToken.START_ARRAY, r.nextToken());
            assertToken(JsonToken.END_ARRAY, r.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals("other", r.currentName());
            assertToken(JsonToken.START_OBJECT, r.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            assertEquals("", r.currentName());
            assertToken(JsonToken.VALUE_NULL, r.nextToken());
            assertToken(JsonToken.END_OBJECT, r.nextToken());

            assertToken(JsonToken.END_OBJECT, r.nextToken());
        }
        // another twist: close in the middle, verify
        try (AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, data, offset)) {
            assertToken(JsonToken.START_OBJECT, r.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            r.parser().close();
            assertTrue(r.parser().isClosed());
            assertNull(r.parser().nextToken());
        }
    }

    @Test
    void stuffInArray() throws Exception
    {
        byte[] data = _jsonDoc("""
                [true,{"moreStuff":0},[null],{"extraOrdinary":23}]""");
        for (int offset : new int[] { 0, 3 }) {
            for (int readSize : BYTES_PER_READ) {
                try (AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, data, offset)) {
                    assertToken(JsonToken.START_ARRAY, r.nextToken());
                    assertFalse(r.parser().hasStringCharacters());

                    assertToken(JsonToken.VALUE_TRUE, r.nextToken());
                    assertToken(JsonToken.START_OBJECT, r.nextToken());
                    assertEquals("{", r.currentText());
                    assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                    assertEquals("moreStuff", r.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
                    assertEquals(0L, r.getLongValue());
                    assertToken(JsonToken.END_OBJECT, r.nextToken());

                    assertToken(JsonToken.START_ARRAY, r.nextToken());
                    assertToken(JsonToken.VALUE_NULL, r.nextToken());
                    assertToken(JsonToken.END_ARRAY, r.nextToken());

                    assertToken(JsonToken.START_OBJECT, r.nextToken());
                    assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                    assertEquals("extraOrdinary", r.currentName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, r.nextToken());
                    assertEquals(23, r.getIntValue());
                    assertToken(JsonToken.END_OBJECT, r.nextToken());
                    assertToken(JsonToken.END_ARRAY, r.nextToken());
                }
            }
        }
    }

    final static String SHORT_NAME = String.format("u-%s", UNICODE_SEGMENT);
    final static String LONG_NAME = String.format("Unicode-with-some-longer-name-%s", UNICODE_SEGMENT);

    @Test
    void stuffInArray2() throws Exception
    {
        byte[] data = _jsonDoc("""
                [{"%s":true},{"%s":false},{"%s":true},{"%s":false}]""".formatted(
                        SHORT_NAME, LONG_NAME, LONG_NAME, SHORT_NAME));
        for (int offset : new int[] { 0, 3 }) {
            for (int readSize : BYTES_PER_READ) {
                try (AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, data, offset)) {
                    assertToken(JsonToken.START_ARRAY, r.nextToken());
                    _verifyObject(r, SHORT_NAME, JsonToken.VALUE_TRUE);
                    _verifyObject(r, LONG_NAME, JsonToken.VALUE_FALSE);
                    _verifyObject(r, LONG_NAME, JsonToken.VALUE_TRUE);
                    _verifyObject(r, SHORT_NAME, JsonToken.VALUE_FALSE);
                    assertToken(JsonToken.END_ARRAY, r.nextToken());
                }
            }
        }
    }

    private void _verifyObject(AsyncReaderWrapper r, String name, JsonToken value)
    {
        assertToken(JsonToken.START_OBJECT, r.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
        assertEquals(name, r.currentName());
        assertToken(value, r.nextToken());
        assertToken(JsonToken.END_OBJECT, r.nextToken());
    }

    /*
    /**********************************************************************
    /* Test methods, fail checking (Array/Object scope matching)
    /**********************************************************************
     */

    @Test
    void mismatchedArray() throws Exception
    {
        _testFails("[  }", "Unexpected close marker '}': expected ']'",
                JsonToken.START_ARRAY);
        _testFails("[ 1, 2 }", "Unexpected close marker '}': expected ']'",
                JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT, JsonToken.VALUE_NUMBER_INT);
    }

    @Test
    void mismatchedObject() throws Exception
    {
        _testFails("{ ]", "Unexpected close marker ']': expected '}'",
                JsonToken.START_OBJECT);
    }

    @Test
    void missingColon() throws Exception
    {
        _testFails("{ \"a\" \"b\" }", "was expecting a colon",
                JsonToken.START_OBJECT, JsonToken.PROPERTY_NAME);
    }

    private void _testFails(String doc, String expMsg, JsonToken... expTokens)
    {
        final byte[] data = _jsonDoc(doc);
        for (int[] params : new int[][] { { 0, 99 }, { 0, 3 }, { 0, 2 }, { 0, 1 }, { 1, 3 }, { 1, 1 } }) {
            try (AsyncReaderWrapper r = asyncForBytes(JSON_F, params[1], data, params[0])) {
                for (JsonToken exp : expTokens) {
                    assertToken(exp, r.nextToken());
                }
                try {
                    r.nextToken();
                    fail("Should not pass: " + doc);
                } catch (StreamReadException e) {
                    verifyException(e, expMsg);
                }
            }
        }
    }
}

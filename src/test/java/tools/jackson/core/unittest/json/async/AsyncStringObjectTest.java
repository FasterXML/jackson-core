package tools.jackson.core.unittest.json.async;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncStringObjectTest extends AsyncTestBase
{
    private final static String STR0_9 = "0123456789";
    private final static String ASCII_SHORT_NAME = "a"+STR0_9+"z";
    private final static String UNICODE_SHORT_NAME = "Unicode"+UNICODE_3BYTES+"RlzOk";
    private final static String UNICODE_LONG_NAME = String.format(
            "Unicode-"+UNICODE_3BYTES+"-%s-%s-%s-"+UNICODE_2BYTES+"-%s-%s-%s-"+UNICODE_3BYTES+"-%s-%s-%s",
            STR0_9, STR0_9, STR0_9, STR0_9, STR0_9, STR0_9, STR0_9, STR0_9, STR0_9);

    private final JsonFactory JSON_F = new JsonFactory();

    @Test
    void basicFieldsNames() throws IOException
    {
        final String json = String.format("{\"%s\":\"%s\",\"%s\":\"%s\",\"%s\":\"%s\"}",
            UNICODE_SHORT_NAME, UNICODE_LONG_NAME,
            UNICODE_LONG_NAME, UNICODE_SHORT_NAME,
            ASCII_SHORT_NAME, ASCII_SHORT_NAME);

        byte[] data = _jsonDoc(json);
        for (int offset : new int[] { 0, 1 }) {
            for (int readSize : new int[] { 100, 3, 1 }) {
                _testBasicFieldsNames2(JSON_F, data, offset, readSize, true);
                _testBasicFieldsNames2(JSON_F, data, offset, readSize, false);
            }
        }
    }

    private void _testBasicFieldsNames2(JsonFactory f,
            byte[] data, int offset, int readSize, boolean verifyContents) throws IOException
    {
        try (AsyncReaderWrapper r = asyncForBytes(f, readSize, data, offset)) {

            // start with "no token"
            assertNull(r.currentToken());
            assertToken(JsonToken.START_OBJECT, r.nextToken());

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            if (verifyContents) {
                assertEquals(UNICODE_SHORT_NAME, r.currentName());
                assertEquals(UNICODE_SHORT_NAME, r.currentText());
            }
            assertToken(JsonToken.VALUE_STRING, r.nextToken());
            // also, should always be accessible this way:
            if (verifyContents) {
                assertTrue(r.parser().hasStringCharacters());
                assertEquals(UNICODE_LONG_NAME, r.currentText());
            }

            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            if (verifyContents) {
                assertEquals(UNICODE_LONG_NAME, r.currentName());
                assertEquals(UNICODE_LONG_NAME, r.currentText());
            }
            assertToken(JsonToken.VALUE_STRING, r.nextToken());
            if (verifyContents) {
                assertEquals(UNICODE_SHORT_NAME, r.currentText());
            }

            // and ASCII entry
            assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
            if (verifyContents) {
                assertEquals(ASCII_SHORT_NAME, r.currentName());
                assertEquals(ASCII_SHORT_NAME, r.currentText());
            }
            assertToken(JsonToken.VALUE_STRING, r.nextToken());
            if (verifyContents) {
                assertEquals(ASCII_SHORT_NAME, r.currentText());
            }

            assertToken(JsonToken.END_OBJECT, r.nextToken());
            assertNull(r.nextToken());
        }
            // Second round, try with alternate read method
        if (verifyContents) {
            try (AsyncReaderWrapper r = asyncForBytes(f, readSize, data, offset)) {
                assertToken(JsonToken.START_OBJECT, r.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertEquals(UNICODE_SHORT_NAME, r.currentTextViaWriter());
                assertToken(JsonToken.VALUE_STRING, r.nextToken());
                assertEquals(UNICODE_LONG_NAME, r.currentTextViaWriter());

                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertEquals(UNICODE_LONG_NAME, r.currentTextViaWriter());
                assertToken(JsonToken.VALUE_STRING, r.nextToken());
                assertEquals(UNICODE_SHORT_NAME, r.currentTextViaWriter());

                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertEquals(ASCII_SHORT_NAME, r.currentTextViaWriter());
                assertToken(JsonToken.VALUE_STRING, r.nextToken());
                assertEquals(ASCII_SHORT_NAME, r.currentTextViaWriter());

                assertToken(JsonToken.END_OBJECT, r.nextToken());
            }
        }
    }

    // [core#1288]: readString(Writer) should not be supported for non-blocking parsers,
    // for any token type, regardless of length or chunking
    @Test
    void readStringNotSupported() throws IOException
    {
        final String longValue = "x".repeat(1000);
        final byte[] data = _jsonDoc("""
                {"name":"value","num":42,"flag":true,"nul":null,"data":"%s"}""".formatted(longValue));
        final Writer writer = new StringWriter();

        for (int readSize : new int[] { 100, 3, 1 }) {
            try (AsyncReaderWrapper r = asyncForBytes(JSON_F, readSize, data, 0)) {
                assertToken(JsonToken.START_OBJECT, r.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertEquals("name", r.currentName());
                _verifyReadStringFails(r, writer);
                assertToken(JsonToken.VALUE_STRING, r.nextToken());
                assertEquals("value", r.currentText());
                _verifyReadStringFails(r, writer);

                for (JsonToken exp : new JsonToken[] { JsonToken.VALUE_NUMBER_INT,
                        JsonToken.VALUE_TRUE, JsonToken.VALUE_NULL }) {
                    assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                    assertToken(exp, r.nextToken());
                    _verifyReadStringFails(r, writer);
                }

                assertToken(JsonToken.PROPERTY_NAME, r.nextToken());
                assertToken(JsonToken.VALUE_STRING, r.nextToken());
                // can still read via getString()
                assertEquals(longValue, r.currentText());
                _verifyReadStringFails(r, writer);

                assertToken(JsonToken.END_OBJECT, r.nextToken());
            }
        }
    }

    private void _verifyReadStringFails(AsyncReaderWrapper r, Writer writer)
    {
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class,
                () -> r.parser().readString(writer));
        verifyException(ex, "not supported for non-blocking");
        verifyException(ex, "readString");
    }
}

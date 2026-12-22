package tools.jackson.core.unittest.read;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.core.exc.UnexpectedEndOfInputException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

// [core#1761]: end-of-input with DataInput must be reported as
// `UnexpectedEndOfInputException` (same as other parsers), not `JacksonIOException`
class DataInputEOF1761Test
    extends JacksonCoreTestBase
{
    private final static JsonFactory JSON_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .enable(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES)
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .build();

    @Test
    void eofInStringValue() throws Exception
    {
        _testEOF("\"abc", "in a String value", JsonToken.VALUE_STRING);
        _testEOF("[\"abc", "in a String value", JsonToken.VALUE_STRING);
        _testEOF("{\"a\":\"b", "in a String value", JsonToken.VALUE_STRING);
        _testEOF("'abc", "in a String value", JsonToken.VALUE_STRING);
        _testEOF("['abc", "in a String value", JsonToken.VALUE_STRING);
        _testEOF("\"é", "in a String value", JsonToken.VALUE_STRING);
    }

    @Test
    void eofInSkippedStringValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(JSON_F, mode, utf8Bytes("[\"abc"))) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertThrows(UnexpectedEndOfInputException.class, p::nextToken);
            }
        }
    }

    @Test
    void eofInStreamedStringValue() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(JSON_F, mode, utf8Bytes("\"abc"))) {
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertThrows(UnexpectedEndOfInputException.class,
                        () -> p.readString(new StringWriter()));
            }
        }
    }

    // `EOFException` from caller-provided `Writer` is not end-of-input
    @Test
    void eofFromWriterIsIOFailure() throws Exception
    {
        final EOFException failure = new EOFException("test-induced write failure");
        final Writer w = new Writer() {
            @Override
            public void write(char[] cbuf, int off, int len) throws IOException {
                throw failure;
            }
            @Override
            public void write(String str) throws IOException {
                throw failure;
            }
            @Override
            public void flush() { }
            @Override
            public void close() { }
        };
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(JSON_F, mode, utf8Bytes("[\"abc\",\"def\"]"))) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                p.finishToken();
                JacksonIOException e = assertThrows(JacksonIOException.class,
                        () -> p.readString(w));
                assertSame(failure, e.getCause());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                p.finishToken();
                e = assertThrows(JacksonIOException.class, () -> p.getString(w));
                assertSame(failure, e.getCause());
            }
        }
    }

    @Test
    void eofInPropertyName() throws Exception
    {
        _testEOF("{ \"abc", "in property name", JsonToken.PROPERTY_NAME);
        _testEOF("{ 'abc", "in property name", JsonToken.PROPERTY_NAME);
        _testEOF("{ abc", "in property name", JsonToken.PROPERTY_NAME);
    }

    @Test
    void eofInPropertyNameWithNextName() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(JSON_F, mode, utf8Bytes("{ \"abc"))) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                UnexpectedEndOfInputException e = assertThrows(UnexpectedEndOfInputException.class,
                        p::nextName);
                assertEquals(JsonToken.PROPERTY_NAME, e.getTokenBeingDecoded());
            }
        }
    }

    @Test
    void eofWithinObjectOrArray() throws Exception
    {
        _testEOF("{\"a\":1", "within/between Object entries", null);
        _testEOF("[ 12", "within/between Array entries", null);
        _testEOF("[ -", "within/between Array entries", null);
    }

    @Test
    void eofInRootValue() throws Exception
    {
        _testEOF("+", "in a value", null);
        _testEOF("-", "in a value", null);
        _testEOF("1e", "in a value", null);
    }

    // End-of-input after root value is not an error, if detectable (DataInput
    // cannot detect end of root-level numbers, but other values are fine)
    // (merged from former `DataInputTest`)
    @Test
    void eofAfterRootValue() throws Exception
    {
        try (JsonParser p = createParser(MODE_DATA_INPUT, "[ 1 ]  ")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            assertNull(p.nextToken());
        }
        try (JsonParser p = createParser(MODE_DATA_INPUT, "{ \"value\" : true }")) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertToken(JsonToken.VALUE_TRUE, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
            assertNull(p.nextToken());
        }
        try (JsonParser p = createParser(MODE_DATA_INPUT, "\"foobar\" ")) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertEquals("foobar", p.getString());
            assertNull(p.nextToken());
        }
    }

    // With JDK `DataInputStream`, `EOFException` has no message
    @Test
    void eofWithDataInputStream() throws Exception
    {
        try (JsonParser p = createParserForDataInput(JSON_F,
                new DataInputStream(new ByteArrayInputStream(utf8Bytes("[ 12"))))) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            UnexpectedEndOfInputException e = assertThrows(UnexpectedEndOfInputException.class,
                    p::nextToken);
            verifyException(e, "Unexpected end-of-input");
        }
    }

    private void _testEOF(String doc, String dataInputMsg, JsonToken dataInputToken)
        throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            try (JsonParser p = createParser(JSON_F, mode, utf8Bytes(doc))) {
                UnexpectedEndOfInputException e = assertThrows(UnexpectedEndOfInputException.class, () -> {
                    while (p.nextToken() != null) {
                        if (p.currentToken().isScalarValue()) {
                            p.getString();
                        }
                    }
                });
                verifyException(e, "Unexpected end-of-input");
                if (mode == MODE_DATA_INPUT) {
                    verifyException(e, dataInputMsg);
                    assertEquals(dataInputToken, e.getTokenBeingDecoded());
                }
            }
        }
    }
}

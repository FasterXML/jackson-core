package tools.jackson.core.unittest.json.async;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.json.async.NonBlockingByteArrayJsonParser;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

// 09-Oct-2026, tatu: end-of-input within token should give specific error message
//   (not "internal state"); and BOM-only content is same as empty content
class AsyncEOFMessagesTest extends AsyncTestBase
{
    private final static JsonFactory F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .enable(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES)
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

    @Test
    void eofInFieldName() throws Exception
    {
        for (String doc : new String[] { "{\"ab", "{'ab", "{ab", "{ \"abcd" }) {
            _testEOF(utf8Bytes(doc), "Unexpected end-of-input in property name");
        }
    }

    @Test
    void eofBetweenTokens() throws Exception
    {
        for (String doc : new String[] {
                "{ ", "{\"a\":1,", "{\"a\":1, ", "{\"a\"", "{\"a\" ", "{\"a\":1 ", "{ \"key\" : 3  "
        }) {
            _testEOF(utf8Bytes(doc), "expected close marker for Object");
        }
        for (String doc : new String[] { "[ ", "[1 ", "[1,", "[1, ", "[ 1, 2 " }) {
            _testEOF(utf8Bytes(doc), "expected close marker for Array");
        }
    }

    @Test
    void eofInNumberSign() throws Exception
    {
        _testEOF(utf8Bytes("+"), "Unexpected end-of-input in a Number value");
        _testEOF(utf8Bytes("[-"), "Unexpected end-of-input in a Number value");
    }

    // Number with no digits after decimal point or exponent sign is invalid
    @Test
    void eofInNumberWithoutDigits() throws Exception
    {
        for (String doc : new String[] { "1.", "-1.", "[1." }) {
            _testEOF(utf8Bytes(doc), "Decimal point not followed by a digit");
        }
        for (String doc : new String[] { "1e+", "1.5e-", "1e-", "1E+", "1.5e+", "-.5e-", "-0e-" }) {
            _testEOF(utf8Bytes(doc), "was expecting digits after exponent marker");
        }
    }

    @Test
    void validNumbersAtEOF() throws Exception
    {
        _testValidAtEOF(F, "1e5", 1e5);
        _testValidAtEOF(F, "1e-5", 1e-5);
        _testValidAtEOF(F, "1.5", 1.5);
        _testValidAtEOF(F, "-.5e+2", -50.0);
        _testValidAtEOF(JsonFactory.builder()
                .enable(JsonReadFeature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS)
                .build(), "1.", 1.0);
    }

    @Test
    void eofInCommentStart() throws Exception
    {
        _testEOF(utf8Bytes("/"), "Unexpected end-of-input in a comment");
        _testEOF(utf8Bytes("[/"), "Unexpected end-of-input in a comment");
    }

    @Test
    void eofInEscape() throws Exception
    {
        _testEOF(utf8Bytes("{\"a\\u00"), "Unexpected end-of-input in character escape sequence");
        _testEOF(utf8Bytes("\"a\\u00"), "Unexpected end-of-input in character escape sequence");
        _testEOF(utf8Bytes("[\"a\\"), "Unexpected end-of-input in character escape sequence");
    }

    @Test
    void eofInStringValue() throws Exception
    {
        _testEOF(utf8Bytes("\"ab"), "Unexpected end-of-input in a String value");
        _testEOF(utf8Bytes("['ab"), "Unexpected end-of-input in a String value");
        // and with partial multi-byte UTF-8 characters
        _testEOF(new byte[] { '"', 'a', (byte) 0xC3 }, "Unexpected end-of-input in a String value");
        _testEOF(new byte[] { '"', 'a', (byte) 0xE2, (byte) 0x82 },
                "Unexpected end-of-input in a String value");
        _testEOF(new byte[] { '"', 'a', (byte) 0xF0, (byte) 0x9F, (byte) 0x98 },
                "Unexpected end-of-input in a String value");
    }

    @Test
    void eofInBOM() throws Exception
    {
        _testEOF(new byte[] { (byte) 0xEF }, "Unexpected end-of-input in UTF-8 BOM");
        _testEOF(new byte[] { (byte) 0xEF, (byte) 0xBB }, "Unexpected end-of-input in UTF-8 BOM");
    }

    @Test
    void bomOnlyContent() throws Exception
    {
        for (int readSize = 1; readSize <= BOM.length; ++readSize) {
            for (AsyncInput in : AsyncInput.values()) {
                try (AsyncReaderWrapper p = in.wrap(F, readSize, BOM)) {
                    assertNull(p.nextToken());
                }
            }
        }
        // and with all content (and end-of-input) available right away
        try (NonBlockingByteArrayJsonParser p = (NonBlockingByteArrayJsonParser)
                F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            p.feedInput(BOM, 0, BOM.length);
            p.endOfInput();
            assertNull(p.nextToken());
        }
    }

    private void _testEOF(byte[] doc, String expMsg) throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            verifyFailsForAllSplits(in, F, doc, expMsg);
        }
    }

    private void _testValidAtEOF(JsonFactory f, String json, double exp) throws Exception
    {
        final byte[] doc = utf8Bytes(json);
        for (int readSize = 1; readSize <= doc.length; ++readSize) {
            for (AsyncInput in : AsyncInput.values()) {
                try (AsyncReaderWrapper p = in.wrap(f, readSize, doc)) {
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(exp, p.getDoubleValue());
                    assertNull(p.nextToken());
                }
            }
        }
    }
}

package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

class ParserErrorHandlingTest
    extends JacksonCoreTestBase
{
    @Test
    void invalidKeywords() throws Exception {
        for (int mode : ALL_MODES) {
            _testInvalidKeywords(mode);
        }
    }

    // Tests for [core#105] ("eager number parsing misses errors")
    @Test
    void mangledRootNumbers() throws Exception {
        for (int mode : ALL_MODES) {
            _testMangledRootNumbers(mode, "123true");
            // Also test with floats
            _testMangledRootNumbers(mode, "1.5false");
        }
    }

    // [core#1173]: limited amount of recovery is possible over content:
    // specifically, most single-character problems.
    @Test
    void recoverNumber1173() throws Exception {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "1\n[ , ]\n3 ")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(1, p.getIntValue());
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                try {
                    JsonToken t = p.nextToken();
                    fail("Should have gotten an exception; instead got token: "+t);
                } catch (StreamReadException e) {
                    verifyException(e, "Unexpected character (','");
                }

                // But should essentially "skip" problematic character
                assertToken(JsonToken.END_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(3, p.getIntValue());
                assertNull(p.nextToken());
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _testInvalidKeywords(int mode)
    {
        doTestInvalidKeyword1(mode, "nul");
        doTestInvalidKeyword1(mode, "Null");
        doTestInvalidKeyword1(mode, "nulla");
        doTestInvalidKeyword1(mode, "fal");
        doTestInvalidKeyword1(mode, "False");
        doTestInvalidKeyword1(mode, "fals0");
        doTestInvalidKeyword1(mode, "falsett0");
        doTestInvalidKeyword1(mode, "tr");
        doTestInvalidKeyword1(mode, "truE");
        doTestInvalidKeyword1(mode, "treu");
        doTestInvalidKeyword1(mode, "trueenough");
        doTestInvalidKeyword1(mode, "C");

        // Multi-byte (non-ASCII) identifier chars right after keyword
        doTestInvalidKeyword1(mode, "trueé");
        doTestInvalidKeyword1(mode, "nullé");
        doTestInvalidKeyword1(mode, "false中x");

        // Multi-byte (non-ASCII) identifier char at start of token
        doTestInvalidKeyword1(mode, "éabc");
        doTestInvalidKeyword1(mode, "中x");

        // Multi-byte char that is NOT part of token (NBSP): after keyword, or at value start
        _testNonTokenChar(mode, "[true\u00A0]");
        _testNonTokenChar(mode, "{\"a\":null\u00A0}");
        _testNonTokenChar(mode, "[\u00A0]");
        _testNonTokenChar(mode, "{\"a\":\u00A0}");
    }

    private void doTestInvalidKeyword1(int mode, String value)
    {
        String doc = "{ \"key1\" : "+value+" }";
        JsonParser p = createParser(mode, doc);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        // Note that depending on parser impl, we may
        // get the exception early or late...
        try {
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            p.nextToken();
            fail("Expected an exception for malformed value keyword");
        } catch (StreamReadException jex) {
            verifyException(jex, "Unrecognized token");
            verifyException(jex, value);
        } finally {
            p.close();
        }

        // Try as root-level value as well:
        doc = value + " "; // may need space after for DataInput
        p = createParser(mode, doc);
        try {
            p.nextToken();
            fail("Expected an exception for malformed value keyword");
        } catch (StreamReadException jex) {
            verifyException(jex, "Unrecognized token");
            verifyException(jex, value);
        } finally {
            p.close();
        }
    }

    // Must be reported as an error: not skipped, nor mis-decoded
    private void _testNonTokenChar(int mode, String doc)
    {
        try (JsonParser p = createParser(mode, doc)) {
            while (p.nextToken() != null) { }
            fail("Expected an exception for invalid non-token char; doc: "+doc);
        } catch (StreamReadException jex) {
            verifyException(jex, "Unexpected character");
        }
    }

    private void _testMangledRootNumbers(int mode, String doc)
    {
        try (JsonParser p = createParser(mode, doc)) {
            JsonToken t = p.nextToken();
            fail("Should have gotten an exception; instead got token: "+t);
        } catch (StreamReadException e) {
            verifyException(e, "expected space");
        }
    }
}

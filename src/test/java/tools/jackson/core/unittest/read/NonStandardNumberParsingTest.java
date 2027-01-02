package tools.jackson.core.unittest.read;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for non-standard number representations: failures with default settings,
 * and handling when allowed via {@link JsonReadFeature}s (with and without
 * "fast" number parsers, enabled by default).
 */
// easier to read on IDE
@TestMethodOrder(MethodName.class)
class NonStandardNumberParsingTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory NONSTD_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static JsonFactory COMMENTS_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_YAML_COMMENTS)
            .build();

    private final static JsonFactory NONSTD_JDK_F = NONSTD_F.rebuild()
            .disable(StreamReadFeature.USE_FAST_DOUBLE_PARSER)
            .disable(StreamReadFeature.USE_FAST_BIG_NUMBER_PARSER)
            .build();

    private final static JsonFactory[] NONSTD_FACTORIES = { NONSTD_F, NONSTD_JDK_F };

    private final static JsonToken[] AT_ROOT = {};

    private final static String PLUS_SIGN_FAIL = "Unexpected character ('+' (code 43)) in numeric value: JSON spec does not allow numbers to have plus signs: enable `JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS` to allow";

    /*
    /**********************************************************************
    /* Failing cases, default settings
    /**********************************************************************
     */

    @Test
    void invalidNumbersWithDefaults() throws Exception {
        // The format "0xc0ffee" is not valid JSON, so this should fail
        _assertFails(JSON_FACTORY, " 0xc0ffee ", AT_ROOT, "Unexpected character ('x'");
        _assertFails(JSON_FACTORY, " 0XC0FFEE ", AT_ROOT, "Unexpected character ('x'");
        _assertFails(JSON_FACTORY, " -0xc0ffee ", AT_ROOT, "Unexpected character ('x'");
        // JSON does not allow numbers to have f or d suffixes
        _assertFails(JSON_FACTORY, " -0.123f ", AT_ROOT, "Unexpected character ('f'");
        _assertFails(JSON_FACTORY, " -0.123d ", AT_ROOT, "Unexpected character ('d'");
        _assertFails(JSON_FACTORY, " -0.123.456 ", AT_ROOT, "Unexpected character ('.'");
        // [core#679]: second decimal point must be caught inside containers too
        _assertFails(JSON_FACTORY, "[ 1.5.00 ]", new JsonToken[] { JsonToken.START_ARRAY },
                "Unexpected character ('.'", "more than one decimal point");
        // The format ".NNN" (as opposed to "0.NNN") is not valid JSON, so this should fail
        _assertFails(JSON_FACTORY, " .123 ", AT_ROOT, "Unexpected character ('.'");
        // The format "+NNN" (as opposed to "NNN") is not valid JSON, so this should fail
        _assertFails(JSON_FACTORY, " +123 ", AT_ROOT, PLUS_SIGN_FAIL);
        _assertFails(JSON_FACTORY, " +0.123 ", AT_ROOT, PLUS_SIGN_FAIL);
        // The format "NNN." (as opposed to "NNN") is not valid JSON, so this should fail
        _assertFails(JSON_FACTORY, " 123. ", AT_ROOT, "Decimal point not followed by a digit");
    }

    /**
     * Test for checking that Overflow for Double value does not lead
     * to bogus NaN information.
     */
    @Test
    void largeDecimal() throws Exception {
        final String biggerThanDouble = "7976931348623157e309";
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, " " + biggerThanDouble + " ")) {
                assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(new BigDecimal(biggerThanDouble), p.getDecimalValue());
                assertFalse(p.isNaN());
                assertEquals(Double.POSITIVE_INFINITY, p.getValueAsDouble());
                // 01-Dec-2023, tatu: [core#1137] NaN only from explicit value
                assertFalse(p.isNaN());
            }
        }
    }

    // [core#1557]: number values inside containers (non-root) must be properly
    // terminated/separated too, not only at root level (cf. [core#105]); without
    // this such content would only fail lazily when accessing the following token.
    // NOTE: async (non-blocking) parser still handled lazily; see follow-up.
    @Test
    void nonRootMangledIntegers1557() throws Exception {
        for (int mode : ALL_MODES) {
            _verifyMangledNonRootNumber(mode, "[ 123true ]");
            _verifyMangledNonRootNumber(mode, "[ 100k ]");
            // Comment start marker fails eagerly too, but keeps the more specific
            // "did you mean a comment?" message the comment-skipping code gives
            _verifyMangledNonRootNumber(mode, "[ 100/ ]", "maybe a (non-standard) comment?");
        }
    }

    @Test
    void nonRootMangledFloats1557() throws Exception {
        for (int mode : ALL_MODES) {
            _verifyMangledNonRootNumber(mode, "[ 1.5false ]");
            _verifyMangledNonRootNumber(mode, "[ 1.5x ]");
        }
    }

    // [core#1557]: a number immediately followed by a comment (no separating
    // white space) must still parse when comments are enabled; this exercises the
    // '/' and '#' branches of the separator check that the plain cases never reach.
    @Test
    void nonRootNumberFollowedByComment1557() throws Exception {
        for (int mode : ALL_MODES) {
            _verifyTwoIntsAcrossComment(mode, "[1/* c */,2]"); // Java block comment
            _verifyTwoIntsAcrossComment(mode, "[1// c\n,2]");  // Java line comment
            _verifyTwoIntsAcrossComment(mode, "[1#c\n,2]");    // YAML/shell comment
        }
    }

    private void _verifyTwoIntsAcrossComment(int mode, String doc) throws Exception {
        try (JsonParser p = createParser(COMMENTS_F, mode, doc)) {
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(1, p.getIntValue());
            assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertEquals(JsonToken.END_ARRAY, p.nextToken());
        }
    }

    private void _verifyMangledNonRootNumber(int mode, String doc) throws Exception {
        _verifyMangledNonRootNumber(mode, doc, "expected space");
    }

    private void _verifyMangledNonRootNumber(int mode, String doc, String expMsg) throws Exception {
        try (JsonParser p = createParser(mode, doc)) {
            assertEquals(JsonToken.START_ARRAY, p.nextToken());
            // Should fail eagerly when decoding the number token (and, at the
            // latest, when forcing numeric value access); must NOT silently pass.
            JsonToken t = p.nextToken();
            p.getDoubleValue();
            fail("Should have failed for '"+doc+"', instead got token "+t);
        } catch (StreamReadException e) {
            verifyException(e, expMsg);
        }
    }

    /*
    /**********************************************************************
    /* Allowed via features
    /**********************************************************************
     */

    @Test
    void leadingDotInDecimalAllowed() throws Exception {
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, " .125 ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(0.125, p.getValueAsDouble());
                    assertEquals("0.125", p.getDecimalValue().toString());
                    assertEquals(".125", p.getString());
                }
                try (JsonParser p = createParser(f, mode, " -.125 ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(-0.125, p.getValueAsDouble());
                    assertEquals("-0.125", p.getDecimalValue().toString());
                    assertEquals("-.125", p.getString());
                }
            }
        }
    }

    @Test
    void trailingDotInDecimalAllowed() throws Exception {
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, " 125. ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(125.0, p.getValueAsDouble());
                    assertEquals("125", p.getDecimalValue().toString());
                    assertEquals("125.", p.getString());
                }
            }
        }
    }

    @Test
    void leadingPlusSignInDecimalAllowed() throws Exception {
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, " +125 ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(125.0, p.getValueAsDouble());
                    assertEquals("125", p.getDecimalValue().toString());
                    // [core#784]: Leading plus sign should be included in textual representation
                    assertEquals("+125", p.getString());
                }
                try (JsonParser p = createParser(f, mode, " +0.125 ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(0.125, p.getValueAsDouble());
                    assertEquals("0.125", p.getDecimalValue().toString());
                    assertEquals("+0.125", p.getString());
                }
                try (JsonParser p = createParser(f, mode, " +.125 ")) {
                    assertEquals(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                    assertEquals(0.125, p.getValueAsDouble());
                    assertEquals("0.125", p.getDecimalValue().toString());
                    assertEquals("+.125", p.getString());
                }
            }
        }
    }

    // [core#784]: All should consistently INCLUDE the '+' sign in getString()
    @Test
    void leadingPlusSignConsistency784() throws Exception {
        final String[] INTS = { "+125", "+0", "+1" };
        final String[] FLOATS = { "+0.125", "+1.25e2", "+125.0",
                // Special case: numbers starting with decimal point
                "+.125", "+.5", "+.0",
                // With exponents
                "+1e2", "+1e+2", "+1e-2" };
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                for (String value : INTS) {
                    _verifyNumberText(f, mode, value, JsonToken.VALUE_NUMBER_INT);
                }
                for (String value : FLOATS) {
                    _verifyNumberText(f, mode, value, JsonToken.VALUE_NUMBER_FLOAT);
                }
            }
        }
    }

    // [core#784]: With '+' retained in text, values must still be decoded correctly;
    // 19-digit values use a separate decoding path
    @Test
    void leadingPlusSignLongValues784() throws Exception {
        final String[] TEXTS = { "+999999999999999999", "+1000000000000000000",
                "+9223372036854775807", "+2147483648", "+1234567890" };
        final long[] VALUES = { 999999999999999999L, 1000000000000000000L,
                Long.MAX_VALUE, 2147483648L, 1234567890L };
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                for (int i = 0; i < TEXTS.length; ++i) {
                    try (JsonParser p = createParser(f, mode, " " + TEXTS[i] + " ")) {
                        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                        assertEquals(TEXTS[i], p.getString());
                        assertEquals(VALUES[i], p.getLongValue(), "wrong value for " + TEXTS[i]);
                    }
                }
                try (JsonParser p = createParser(f, mode, " +9223372036854775808 ")) {
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(JsonParser.NumberType.BIG_INTEGER, p.getNumberType());
                    assertEquals(new BigInteger("9223372036854775808"), p.getBigIntegerValue());
                }
            }
        }
    }

    // [core#1630]: nextName() value-peeking must also honor
    // ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS (as nextToken() does)
    @Test
    void leadingDotAsFieldValue() throws Exception {
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                _testLeadingDotAsFieldValue(f, mode);
                _testSignedLeadingDotAsFieldValue(f, mode);
            }
        }
    }

    // [core#1630]: with feature disabled, nextName() must still report the same
    // failure that nextToken() does -- the peek path must not silently allow it
    @Test
    void leadingDotAsFieldValueFailsWhenDisabled() throws Exception {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, "{\"a\": .125}")) {
                p.nextToken();
                p.nextName();
                fail("Should not pass");
            } catch (StreamReadException e) {
                verifyException(e, "Unexpected character ('.'");
            }
        }
    }

    // A number must have at least one digit, even with both
    // leading and trailing decimal point allowed
    @Test
    void dotWithoutDigits() throws Exception
    {
        final String MSG = "Decimal point not followed by a digit";
        for (String value : new String[] { ".", ".e5", "-.", "+.", "-.e5" }) {
            _assertFails(NONSTD_F, "[1," + value + "]",
                    new JsonToken[] { JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT }, MSG);
        }
        _assertFails(NONSTD_F, "{\"a\":.}",
                new JsonToken[] { JsonToken.START_OBJECT, JsonToken.PROPERTY_NAME }, MSG);
        _assertFails(NONSTD_F, ". ", AT_ROOT, MSG);
    }

    // Single digit on either side of decimal point still fine
    @Test
    void dotWithSingleDigitAllowed() throws Exception
    {
        for (JsonFactory f : NONSTD_FACTORIES) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, "[1.,.5,-.5,-1.,1.e2]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    for (double exp : new double[] { 1.0, 0.5, -0.5, -1.0, 100.0 }) {
                        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                        assertEquals(exp, p.getDoubleValue());
                    }
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private void _assertFails(JsonFactory f, String doc, JsonToken[] tokensBefore,
            String... expMsgs)
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(f, mode, doc)) {
                for (JsonToken t : tokensBefore) {
                    assertToken(t, p.nextToken());
                }
                p.nextToken();
                fail("Should not pass for: " + doc + " (mode " + mode + ")");
            } catch (StreamReadException e) {
                for (String msg : expMsgs) {
                    verifyException(e, msg);
                }
            }
        }
    }

    private void _verifyNumberText(JsonFactory f, int mode, String numberString,
            JsonToken expectedToken)
    {
        try (JsonParser p = createParser(f, mode, " " + numberString + " ")) {
            assertToken(expectedToken, p.nextToken());
            assertEquals(numberString, p.getString(),
                    "getString() returned wrong value for number: " + numberString);
        }
    }

    // [core#1630]: leading decimal point in value peeked by nextName()
    private void _testLeadingDotAsFieldValue(JsonFactory f, int mode)
    {
        final String DOC = "{\"a\": .125}";

        // 1) nextName() (no-arg) peeks the value after resolving name
        try (JsonParser p = createParser(f, mode, DOC)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            _verifyLeadingDotValue(p);
        }

        // 2) nextName(SerializableString), matching name (the "Yes" fast path)
        try (JsonParser p = createParser(f, mode, DOC)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertTrue(p.nextName(new SerializedString("a")));
            _verifyLeadingDotValue(p);
        }

        // 3) nextName(SerializableString), non-matching name (the "Maybe" path)
        try (JsonParser p = createParser(f, mode, DOC)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertFalse(p.nextName(new SerializedString("b")));
            assertEquals("a", p.currentName());
            _verifyLeadingDotValue(p);
        }

        // 4) nextNameMatch(), which peeks the value too
        final PropertyNameMatcher matcher = f.constructNameMatcher(List.of(Named.fromString("a")), false);
        try (JsonParser p = createParser(f, mode, DOC)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(matcher));
            _verifyLeadingDotValue(p);
        }
    }

    private void _verifyLeadingDotValue(JsonParser p)
    {
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        assertEquals(0.125, p.getValueAsDouble());
        assertEquals(".125", p.getString());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
    }

    // [core#1630]: signed variants of leading decimal point, as peeked property value
    private void _testSignedLeadingDotAsFieldValue(JsonFactory f, int mode)
    {
        try (JsonParser p = createParser(f, mode, "{\"a\": -.125}")) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(-0.125, p.getValueAsDouble());
            assertEquals("-.125", p.getString());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
        try (JsonParser p = createParser(f, mode, "{\"a\": +.125}")) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.125, p.getValueAsDouble());
            assertEquals("+.125", p.getString());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }
}

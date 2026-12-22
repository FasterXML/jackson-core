package tools.jackson.core.unittest.json.async;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests for [jackson-core#1746]: leading-decimal-point numbers must be accepted
 * after {@code ,} and {@code :}, not just as the first value.
 */
class AsyncLeadingDecimalPoint1746Test extends AsyncTestBase
{
    private final static JsonFactory DEFAULT_F = new JsonFactory();

    private final static JsonFactory LEADING_DOT_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    private final static JsonFactory LEADING_DOT_PLUS_F = LEADING_DOT_F.rebuild()
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .build();

    private final static int[] BYTES_PER_READ = { 1, 2, 3, 5, 100 };

    @Test
    void leadingDotAfterComma() throws Exception
    {
        for (String json : new String[] { "[1,.5]", "[1, .5]", "[1,\n.5]" }) {
            _testInArray(LEADING_DOT_F, json, ".5", 0.5);
        }
    }

    // Text must not depend on where chunk boundaries fall
    @Test
    void signedLeadingDot() throws Exception
    {
        _testInArray(LEADING_DOT_PLUS_F, "[1,-.5]", "-.5", -0.5);
        _testInArray(LEADING_DOT_PLUS_F, "[1, -.5]", "-.5", -0.5);
        _testInArray(LEADING_DOT_PLUS_F, "[1,+.5]", "+.5", 0.5);
        _testInArray(LEADING_DOT_PLUS_F, "[-.25e2]", "-.25e2", -25.0);
    }

    @Test
    void leadingDotAfterColon() throws Exception
    {
        for (String value : new String[] { ".5", " .5", "-.5", " -.5" }) {
            final String exp = value.trim();
            _forAllReads(LEADING_DOT_F, "{\"a\":" + value + "}", p -> {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(exp, p.currentText());
                assertEquals(Double.parseDouble(exp), p.getDoubleValue());
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            });
        }
    }

    @Test
    void leadingDotMixed() throws Exception
    {
        _forAllReads(LEADING_DOT_F, "{\"a\":1,\"b\":.25e2,\"c\":[.5,.75]}", p -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(25.0, p.getDoubleValue());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(0.75, p.getDoubleValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        });
    }

    @Test
    void signedLeadingDotAtRoot() throws Exception
    {
        _forAllReads(LEADING_DOT_PLUS_F, "-.5 +.75 ", p -> {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals("-.5", p.currentText());
            assertEquals(-0.5, p.getDoubleValue());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals("+.75", p.currentText());
            assertEquals(0.75, p.getDoubleValue());
        });
    }

    @Test
    void leadingDotDisabled() throws Exception
    {
        _testFails(LEADING_DOT_F, "[1,+.5]", "JSON spec does not allow numbers to have plus signs",
                JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT);
        _testFails(DEFAULT_F, "[1,-.5]", "Unexpected character ('.'",
                JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT);
        _testFails(DEFAULT_F, "[1,.5]", "Unexpected character ('.'",
                JsonToken.START_ARRAY, JsonToken.VALUE_NUMBER_INT);
        _testFails(DEFAULT_F, "{\"a\":.5}", "Unexpected character ('.'",
                JsonToken.START_OBJECT, JsonToken.PROPERTY_NAME);
    }

    private void _testInArray(JsonFactory f, String json, String expText, double expValue)
    {
        _forAllReads(f, json, p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            if (json.startsWith("[1")) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            }
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(expText, p.currentText());
            assertEquals(expValue, p.getDoubleValue());
            assertToken(JsonToken.END_ARRAY, p.nextToken());
        });
    }

    private void _testFails(JsonFactory f, String json, String expMsg, JsonToken... expTokens)
    {
        _forAllReads(f, json, p -> {
            for (JsonToken exp : expTokens) {
                assertToken(exp, p.nextToken());
            }
            try {
                p.nextToken();
                fail("Should not pass");
            } catch (StreamReadException e) {
                verifyException(e, expMsg);
            }
        });
    }

    private void _forAllReads(JsonFactory f, String json, Consumer<AsyncReaderWrapper> check)
    {
        final byte[] doc = utf8Bytes(json);
        for (int bytesPerRead : BYTES_PER_READ) {
            for (AsyncInput in : AsyncInput.values()) {
                try (AsyncReaderWrapper p = in.wrap(f, bytesPerRead, doc)) {
                    check.accept(p);
                } catch (AssertionError e) {
                    throw new AssertionError("For '" + json + "' (" + in + ", "
                            + bytesPerRead + " bytes/read): " + e.getMessage(), e);
                }
            }
        }
    }
}

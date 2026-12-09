package tools.jackson.core.unittest.json.async;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.async.NonBlockingInputFeeder;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.util.JsonParserSequence;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that {@code JsonParser.nextNameMatch()} does not report
 * {@code MATCH_END_OBJECT} when a non-blocking parser merely ran out of
 * input: Object content fed later must still be seen.
 * See [core#1866].
 */
class AsyncNextNameMatchNotAvailableTest extends AsyncTestBase
{
    private final JsonFactory JSON_F = newStreamFactory();

    private PropertyNameMatcher matcher() {
        List<Named> names = Arrays.asList(Named.fromString("a"), Named.fromString("c"));
        return JSON_F.constructNameMatcher(names, true);
    }

    private JsonParser _createParser(boolean byteBuffer) {
        return byteBuffer
                ? JSON_F.createNonBlockingByteBufferParser(ObjectReadContext.empty())
                : JSON_F.createNonBlockingByteArrayParser(ObjectReadContext.empty());
    }

    private static void _feed(JsonParser p, byte[] doc, int start, int end) {
        NonBlockingInputFeeder feeder = p.nonBlockingInputFeeder();
        if (feeder instanceof ByteBufferFeeder bbf) {
            bbf.feedInput(ByteBuffer.wrap(doc, start, end - start));
        } else {
            ((ByteArrayFeeder) feeder).feedInput(doc, start, end);
        }
    }

    // Input ends right after the END_OBJECT of a nested Object: the enclosing
    // Object has not ended, so its remaining properties must be matched once
    // the rest is fed.
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void suspendedAfterNestedEndObject(boolean byteBuffer) throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':{'b':1},'c':2}"));
        final int cut = a2q("{'a':{'b':1}").length();

        try (JsonParser p = _createParser(byteBuffer)) {
            _feed(p, doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(PropertyNameMatcher.MATCH_UNKNOWN_NAME, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());

            // Out of input, not out of Object:
            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
            assertTrue(p.nonBlockingInputFeeder().needMoreInput());

            _feed(p, doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertEquals("c", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());

            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
            p.nonBlockingInputFeeder().endOfInput();
            assertNull(p.nextToken());
        }
    }

    // Same, with input ending after the comma that follows a scalar value
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void suspendedAfterValue(boolean byteBuffer) throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':1,'c':2}"));
        final int cut = a2q("{'a':1,").length();

        try (JsonParser p = _createParser(byteBuffer)) {
            _feed(p, doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));

            _feed(p, doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
        }
    }

    // Same via `JsonParserSequence`, which has its own `nextNameMatch()`
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void suspendedViaParserSequence(boolean byteBuffer) throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':{'b':1},'c':2}"));
        final int cut = a2q("{'a':{'b':1}").length();

        JsonParser async = _createParser(byteBuffer);
        _feed(async, doc, 0, cut);
        JsonParser second = JSON_F.createParser(ObjectReadContext.empty(), a2q("{'a':3}"));

        try (JsonParser p = JsonParserSequence.createFlattened(false, async, second)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(PropertyNameMatcher.MATCH_UNKNOWN_NAME, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));

            _feed(async, doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
        }
    }

    // Mid-token suspension already reported `NOT_AVAILABLE` as current token:
    // must keep doing so
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void suspendedWithinName(boolean byteBuffer) throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':1,'c':2}"));
        final int cut = a2q("{'a':1,'").length();

        try (JsonParser p = _createParser(byteBuffer)) {
            _feed(p, doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
            assertToken(JsonToken.NOT_AVAILABLE, p.currentToken());

            _feed(p, doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
        }
    }
}

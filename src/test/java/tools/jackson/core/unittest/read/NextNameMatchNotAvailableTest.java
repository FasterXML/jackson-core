package tools.jackson.core.unittest.read;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.JsonParserSequence;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that {@code JsonParser.nextNameMatch()} does not report
 * {@code MATCH_END_OBJECT} when a non-blocking parser merely ran out of
 * input: Object content fed later must still be seen.
 */
class NextNameMatchNotAvailableTest extends JacksonCoreTestBase
{
    private final JsonFactory JSON_F = newStreamFactory();

    private PropertyNameMatcher matcher() {
        List<Named> names = Arrays.asList(Named.fromString("a"), Named.fromString("c"));
        return JSON_F.constructNameMatcher(names, true);
    }

    // Input ends right after the END_OBJECT of a nested Object: the enclosing
    // Object has not ended, so its remaining properties must be matched once
    // the rest is fed.
    @Test
    void suspendedAfterNestedEndObject() throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':{'b':1},'c':2}"));
        final int cut = a2q("{'a':{'b':1}").length();

        try (JsonParser p = JSON_F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            ByteArrayFeeder feeder = (ByteArrayFeeder) p.nonBlockingInputFeeder();
            feeder.feedInput(doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(PropertyNameMatcher.MATCH_UNKNOWN_NAME, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());

            // Out of input, not out of Object:
            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
            assertTrue(feeder.needMoreInput());

            feeder.feedInput(doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertEquals("c", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());

            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
            feeder.endOfInput();
            assertNull(p.nextToken());
        }
    }

    // Same, with input ending after the comma that follows a scalar value
    @Test
    void suspendedAfterValue() throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':1,'c':2}"));
        final int cut = a2q("{'a':1,").length();

        try (JsonParser p = JSON_F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            ByteArrayFeeder feeder = (ByteArrayFeeder) p.nonBlockingInputFeeder();
            feeder.feedInput(doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));

            feeder.feedInput(doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
        }
    }

    // Same via `JsonParserSequence`, which has its own `nextNameMatch()`
    @Test
    void suspendedViaParserSequence() throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':{'b':1},'c':2}"));
        final int cut = a2q("{'a':{'b':1}").length();

        JsonParser async = JSON_F.createNonBlockingByteArrayParser(ObjectReadContext.empty());
        ByteArrayFeeder feeder = (ByteArrayFeeder) async.nonBlockingInputFeeder();
        feeder.feedInput(doc, 0, cut);
        JsonParser second = JSON_F.createParser(ObjectReadContext.empty(), a2q("{'a':3}"));

        try (JsonParser p = JsonParserSequence.createFlattened(false, async, second)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(PropertyNameMatcher.MATCH_UNKNOWN_NAME, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.END_OBJECT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));

            feeder.feedInput(doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(m));
        }
    }

    // Mid-token suspension already reported `NOT_AVAILABLE` as current token:
    // must keep doing so
    @Test
    void suspendedWithinName() throws Exception
    {
        final PropertyNameMatcher m = matcher();
        final byte[] doc = utf8Bytes(a2q("{'a':1,'c':2}"));
        final int cut = a2q("{'a':1,'").length();

        try (JsonParser p = JSON_F.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            ByteArrayFeeder feeder = (ByteArrayFeeder) p.nonBlockingInputFeeder();
            feeder.feedInput(doc, 0, cut);

            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals(0, p.nextNameMatch(m));
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());

            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
            assertToken(JsonToken.NOT_AVAILABLE, p.currentToken());

            feeder.feedInput(doc, cut, doc.length);
            assertEquals(1, p.nextNameMatch(m));
            assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(m));
        }
    }
}

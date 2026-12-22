package tools.jackson.core.unittest.constraints;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.JsonRecyclerPools;
import tools.jackson.core.util.RecyclerPool;

import static org.junit.jupiter.api.Assertions.*;

// Verifies that non-blocking parsers check `maxNumberLength` while buffering
// number values (integer and floating-point), not only once value is complete
class AsyncNumberBufferingTest extends AsyncTestBase
{
    private static final int MAX_NUM_LEN = 1_000;
    private static final int OVERSIZED_LEN = 50_000;

    private static final String OVERSIZED_INT = "7".repeat(OVERSIZED_LEN);

    @ParameterizedTest(name = "{0}, first chunk = {1}")
    @MethodSource("oversizedNumbers")
    void oversizedNumbersRejectedBeforeFullBuffering(String prefix, int firstChunk)
            throws Exception {
        for (AsyncInput in : AsyncInput.values()) {
            RecordingStreamReadConstraints constraints = new RecordingStreamReadConstraints(MAX_NUM_LEN);
            JsonFactory factory = factory(constraints, JsonRecyclerPools.nonRecyclingPool());
            byte[] input = utf8Bytes(prefix + OVERSIZED_INT + " ");
            try (JsonParser parser = parser(factory, in)) {
                if (firstChunk > 0) {
                    feed(parser, in, input, 0, firstChunk);
                    assertToken(JsonToken.NOT_AVAILABLE, parser.nextToken());
                }
                feed(parser, in, input, firstChunk, input.length);
                assertThrows(StreamConstraintsException.class, parser::nextToken);
                // Processing limits need not fail at exactly max + 1, but must
                // reject well before buffering the entire oversized value.
                long consumed = parser.currentLocation().getByteOffset();
                assertAll(
                        () -> assertTrue(constraints.failingLength() > MAX_NUM_LEN),
                        () -> assertTrue(constraints.failingLength() < OVERSIZED_LEN / 10,
                                "Length checked too late: " + constraints.failingLength()),
                        () -> assertTrue(consumed < OVERSIZED_LEN / 10,
                                "Too much input consumed: " + consumed));
            }
        }
    }

    static Stream<Arguments> oversizedNumbers() {
        return Stream.of(
                Arguments.of("", 0),
                Arguments.of("-", 0),
                Arguments.of("", 1),
                Arguments.of("-", 2),
                Arguments.of("+", 0),
                Arguments.of("1.", 0),
                Arguments.of("1.", 3),
                Arguments.of("1e+", 0),
                Arguments.of("1e+", 4),
                Arguments.of("-1.2E-", 0));
    }

    @Test
    void numbersAtLimitStillParse() throws Exception {
        verifyValidNumber("7", MAX_NUM_LEN);
        for (int length : new int[] { MAX_NUM_LEN - 1, MAX_NUM_LEN }) {
            String digits = "7".repeat(length);
            String fraction = "7".repeat(length - 1);
            String exponent = "7".repeat(length - 2);
            for (String value : new String[] {
                    digits, "-" + digits, "+" + digits, "1." + fraction, "-1." + fraction,
                    "." + digits, "-." + digits, "1e+" + fraction, "-1.2E-" + exponent }) {
                verifyValidNumber(value, MAX_NUM_LEN);
            }
        }
    }

    @Test
    void signsAndMarkersDoNotCountTowardsSmallLimit() throws Exception {
        for (String value : new String[] {
                "12345", "-12345", "+12345", "1.2345", "-1.2345", "+1.2345",
                "123e45", "123e+45", "-123e-45", "+12.3E+45",
                ".12345", "-.12345", "+.12345" }) {
            verifyValidNumber(value, 5);
        }
    }

    @Test
    void markersAtExpansionBoundariesStillParse() throws Exception {
        String digits = "7".repeat(199);
        for (String value : new String[] {
                "-" + digits + ".1", digits + "e+1", digits + "7e1",
                "1." + "7".repeat(198) + "e+1" }) {
            verifyValidNumber(value, 201);
        }
    }

    @Test
    void numbersOverLimitStillRejected() throws Exception {
        // Just one digit over the limit
        String digits = "7".repeat(MAX_NUM_LEN + 1);
        for (String value : new String[] {
                "-" + digits, "+" + digits, "+." + digits,
                "1." + "7".repeat(MAX_NUM_LEN), "-1.2e+" + "7".repeat(MAX_NUM_LEN - 1) }) {
            for (int chunkSize : new int[] { 1, OVERSIZED_LEN }) {
                verifyRejected(value, chunkSize, JsonRecyclerPools.nonRecyclingPool());
            }
        }
        // Oversized integer in chunks
        for (int chunkSize : new int[] { 1, 100, 4096 }) {
            verifyRejected(OVERSIZED_INT, chunkSize, JsonRecyclerPools.nonRecyclingPool());
        }
    }

    @Test
    void recycledLargeBufferStillHonorsNumberLimit() throws Exception {
        for (AsyncInput in : AsyncInput.values()) {
            RecyclerPool<BufferRecycler> pool = JsonRecyclerPools.newBoundedPool(1);
            BufferRecycler recycler = pool.acquireAndLinkPooled();
            char[] largeBuffer = new char[60_000];
            recycler.releaseCharBuffer(BufferRecycler.CHAR_TEXT_BUFFER, largeBuffer);
            recycler.releaseToPool();

            String number = "7".repeat(MAX_NUM_LEN);
            try (AsyncReaderWrapper reader = in.wrap(
                    factory(new RecordingStreamReadConstraints(MAX_NUM_LEN), pool),
                    OVERSIZED_LEN + 1, utf8Bytes(number + " "))) {
                assertToken(JsonToken.VALUE_NUMBER_INT, reader.nextToken());
                assertEquals(number, reader.currentText());
            }
            // Verify that the normal parse actually used the seeded buffer.
            recycler = pool.acquireAndLinkPooled();
            assertSame(largeBuffer, recycler.allocCharBuffer(BufferRecycler.CHAR_TEXT_BUFFER));
            recycler.releaseCharBuffer(BufferRecycler.CHAR_TEXT_BUFFER, largeBuffer);
            recycler.releaseToPool();

            // Integer and FP value using all parts
            for (String value : new String[] { OVERSIZED_INT, "-1.2E-" + OVERSIZED_INT }) {
                verifyRejected(value, OVERSIZED_LEN + 10, pool);
            }
        }
    }

    private void verifyValidNumber(String value, int maxNumberLength) throws Exception {
        final boolean isInt = value.indexOf('.') < 0 && value.indexOf('e') < 0
                && value.indexOf('E') < 0;
        final byte[] input = utf8Bytes(value + " ");
        for (AsyncInput in : AsyncInput.values()) {
            for (int chunkSize : new int[] { 1, 100, OVERSIZED_LEN + 1 }) {
                JsonFactory factory = factory(new RecordingStreamReadConstraints(maxNumberLength),
                        JsonRecyclerPools.nonRecyclingPool());
                try (AsyncReaderWrapper reader = in.wrap(factory, chunkSize, input)) {
                    assertToken(isInt ? JsonToken.VALUE_NUMBER_INT : JsonToken.VALUE_NUMBER_FLOAT,
                            reader.nextToken());
                    assertEquals(value, reader.currentText());
                    assertEquals(value.length(), reader.parser().getStringLength());
                    if (isInt) {
                        assertEquals(new BigInteger(value), reader.getBigIntegerValue());
                    }
                    assertNull(reader.nextToken());
                }
            }
        }
    }

    private void verifyRejected(String value, int chunkSize, RecyclerPool<BufferRecycler> pool)
        throws Exception
    {
        final byte[] input = utf8Bytes(value + " ");
        for (AsyncInput in : AsyncInput.values()) {
            RecordingStreamReadConstraints constraints = new RecordingStreamReadConstraints(MAX_NUM_LEN);
            try (AsyncReaderWrapper reader = in.wrap(factory(constraints, pool), chunkSize, input)) {
                assertThrows(StreamConstraintsException.class, reader::nextToken);
                assertTrue(constraints.failingLength() > MAX_NUM_LEN);
            }
        }
    }

    private JsonFactory factory(RecordingStreamReadConstraints constraints,
            RecyclerPool<BufferRecycler> pool) {
        return JsonFactory.builder().streamReadConstraints(constraints).recyclerPool(pool)
                .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS,
                        JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS).build();
    }

    private JsonParser parser(JsonFactory factory, AsyncInput in) {
        return (in == AsyncInput.BYTE_BUFFER)
                ? factory.createNonBlockingByteBufferParser(ObjectReadContext.empty())
                : factory.createNonBlockingByteArrayParser(ObjectReadContext.empty());
    }

    private void feed(JsonParser parser, AsyncInput in, byte[] input, int start, int end) {
        if (in == AsyncInput.BYTE_BUFFER) {
            ((ByteBufferFeeder) parser.nonBlockingInputFeeder())
                    .feedInput(ByteBuffer.wrap(input, start, end - start));
        } else {
            ((ByteArrayFeeder) parser.nonBlockingInputFeeder()).feedInput(input, start, end);
        }
    }
}

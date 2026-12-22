package tools.jackson.core.unittest.constraints;

import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.async.ByteBufferFeeder;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;
import tools.jackson.core.unittest.testutil.MockDataInput;

import static org.junit.jupiter.api.Assertions.*;

// Tests for `maxDocumentLength` (and `maxTokenCount`) constraints
class LargeDocReadTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F_DOC_10K = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxDocumentLength(10_000L).build())
            .build();

    private final static JsonFactory JSON_F_MAX_TOKENS_1K = JsonFactory.builder()
        .streamReadConstraints(StreamReadConstraints.builder().maxTokenCount(1_000L).build())
        .build();

    @Test
    void largeDocWithSmallLimit() throws Exception
    {
        final String doc = generateJSON(12_000);
        final JsonFactory f = JSON_F_DOC_10K;
        // [core#1548] validate for fixed buffers (byte[], char[]) too;
        // [core#1575] and for DataInput
        // (note: fixed buffers may fail on parser construction already)
        for (Supplier<JsonParser> parsers : List.<Supplier<JsonParser>>of(
                () -> createParserUsingStream(f, doc, "UTF-8"),
                () -> f.createParser(ObjectReadContext.empty(), utf8Bytes(doc)),
                () -> createParserUsingReader(f, doc),
                () -> f.createParser(ObjectReadContext.empty(), doc.toCharArray()),
                () -> f.createParser(ObjectReadContext.empty(), new MockDataInput(doc)))) {
            _verifyMaxDocLen(() -> {
                try (JsonParser p = parsers.get()) {
                    consumeTokens(p);
                }
            });
        }
    }

    // [core#1642] maxDocumentLength must also be enforced when the caller feeds
    // the whole document via a single feedInput() call (e.g. pre-buffered input),
    // not just when input arrives split across multiple feedInput() calls.
    @Test
    void largeDocWithSmallLimitAsync() throws Exception
    {
        final byte[] doc = utf8Bytes(generateJSON(12_000));
        for (AsyncInput in : AsyncInput.values()) {
            for (int bytesPerRead : new int[] { 1000, doc.length }) {
                try (AsyncReaderWrapper p = in.wrap(JSON_F_DOC_10K, bytesPerRead, doc)) {
                    _verifyMaxDocLen(() -> consumeAsync(p));
                }
            }
        }
    }

    // [core#1642] Boundary check: EXACTLY maxDocumentLength bytes must still parse
    // successfully -- validateDocumentLength() rejects only len > maxDocumentLength,
    // so the limit itself is inclusive. Both with a single feedInput() call ("bytes
    // fed, not consumed" semantics), and across MANY calls (verifying the single-feed
    // fix did not start double-counting incrementally fed buffers).
    @Test
    void docAtLimitAsync() throws Exception
    {
        final long limit = JSON_F_DOC_10K.streamReadConstraints().getMaxDocumentLength();
        final byte[] doc = utf8Bytes(generateExactLengthJSON((int) limit));
        assertEquals(limit, doc.length);

        for (AsyncInput in : AsyncInput.values()) {
            // 1000 bytes per call, so exactly 10 feedInput() calls totalling the limit
            for (int bytesPerRead : new int[] { 1000, doc.length }) {
                try (AsyncReaderWrapper p = in.wrap(JSON_F_DOC_10K, bytesPerRead, doc)) {
                    consumeAsync(p);
                }
            }
        }
    }

    // [core#1642] A rejected feedInput() must not corrupt the running byte count:
    // validation happens BEFORE any state is updated, so a caller that catches the
    // StreamConstraintsException and keeps feeding still gets an accurate total
    // (the rejected call's predecessor must not be counted twice).
    @Test
    void docLengthCountIntactAfterRejectedFeed() throws Exception
    {
        try (JsonParser p = JSON_F_DOC_10K.createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            final ByteArrayFeeder feeder = (ByteArrayFeeder) p.nonBlockingInputFeeder();
            _verifyCountAfterRejectedFeed(p, b -> feeder.feedInput(b, 0, b.length));
        }
        try (JsonParser p = JSON_F_DOC_10K.createNonBlockingByteBufferParser(ObjectReadContext.empty())) {
            final ByteBufferFeeder feeder = (ByteBufferFeeder) p.nonBlockingInputFeeder();
            _verifyCountAfterRejectedFeed(p, b -> feeder.feedInput(ByteBuffer.wrap(b)));
        }
    }

    private void _verifyCountAfterRejectedFeed(JsonParser p, Consumer<byte[]> feeder)
    {
        // 5000 fed, well under the 10000 limit
        feeder.accept(whitespace(5000));
        assertToken(JsonToken.NOT_AVAILABLE, p.nextToken());

        // would reach 11000: rejected, and must leave the count at 5000
        _verifyMaxDocLen(() -> feeder.accept(whitespace(6000)));

        // 5000 more == 10000 total: at the limit, so must still be accepted
        feeder.accept(whitespace(5000));
        assertToken(JsonToken.NOT_AVAILABLE, p.nextToken());

        // and one byte past it must report the true total, not an inflated one
        StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                () -> feeder.accept(whitespace(1)));
        verifyException(e, "Document length (10001)");
    }

    // [core#1931] DataInput: limit must also be enforced via `nextName()` /
    // `nextXxxValue()`, which bypass `nextToken()`
    @Test
    void dataInputDocLengthViaNextXxx() throws Exception
    {
        final String doc = "{\"a\":\"" + "x".repeat(12_000) + "\",\"b\":123,\"c\":true}";
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, doc, p -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            p.nextStringValue();
        });

        final StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < 2_000; ++i) {
            sb.append("\"n").append(i).append("\":").append(i).append(',');
        }
        final String manyProps = sb.append("\"last\":true}").toString();
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, manyProps, p -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            while (p.nextName() != null) {
                p.nextIntValue(-1);
            }
        });
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, manyProps.replaceAll(":\\d+", ":false"), p -> {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            while (p.nextName() != null) {
                p.nextBooleanValue();
            }
        });
    }

    // [core#1931] DataInput: limit must be enforced when lazily decoding String value
    @Test
    void dataInputDocLengthLazyString() throws Exception
    {
        final String doc = "\"" + "x".repeat(12_000) + "\"";
        for (Consumer<JsonParser> accessor : List.<Consumer<JsonParser>>of(
                JsonParser::getString,
                JsonParser::finishToken,
                p -> p.readString(new StringWriter()))) {
            _verifyDataInputMaxDocLen(JSON_F_DOC_10K, doc, p -> {
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                accessor.accept(p);
            });
        }
    }

    // [core#1931] DataInput: must fail as soon as limit exceeded, not at end of
    // token/white space
    @Test
    void dataInputDocLengthFailsEarly() throws Exception
    {
        // Content past the limit is invalid: must not get far enough to notice
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, " ".repeat(10_050) + "@",
                JsonParser::nextToken);
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K.rebuild()
                    .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS).build(),
                "/*" + "x".repeat(10_050),
                JsonParser::nextToken);
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, "[\"" + "x".repeat(10_050) + "\\q", p -> {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            p.skipChildren();
        });
    }

    // [core#1931] DataInput: document of exactly max length accepted, one byte
    // longer rejected; UTF-8 BOM is counted too
    @Test
    void dataInputDocLengthAtBoundary() throws Exception
    {
        try (JsonParser p = createParser(JSON_F_DOC_10K, MODE_DATA_INPUT,
                generateExactLengthJSON(10_000))) {
            consumeTokens(p);
        }
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, generateExactLengthJSON(10_001),
                this::consumeTokens);

        final String bom = "\uFEFF";
        try (JsonParser p = createParser(JSON_F_DOC_10K, MODE_DATA_INPUT,
                bom + generateExactLengthJSON(9_997))) {
            consumeTokens(p);
        }
        _verifyDataInputMaxDocLen(JSON_F_DOC_10K, bom + generateExactLengthJSON(9_998),
                this::consumeTokens);
    }

    // Validated on every byte, so failure must be reported at exactly limit + 1
    private void _verifyDataInputMaxDocLen(JsonFactory f, String doc, Consumer<JsonParser> reader)
    {
        try (JsonParser p = createParser(f, MODE_DATA_INPUT, doc)) {
            StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                    () -> reader.accept(p));
            verifyException(e, "Document length (10001) exceeds the maximum allowed (10000");
        }
    }

    @Test
    void tokenLimitBytes() throws Exception {
        final String doc = generateJSON(StreamReadConstraints.defaults().getMaxNameLength() - 100);
        try (JsonParser p = createParserUsingStream(JSON_F_MAX_TOKENS_1K, doc, "UTF-8")) {
            StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                    () -> consumeTokens(p));
            assertEquals("Token count (1001) exceeds the maximum allowed (1000, from `StreamReadConstraints.getMaxTokenCount()`)",
                    e.getMessage());
        }
    }

    private void consumeTokens(JsonParser p) {
        while (p.nextToken() != null) { }
    }

    private void consumeAsync(AsyncReaderWrapper w) {
        while (w.nextToken() != null) { }
    }

    // Builds a valid JSON array whose UTF-8 byte length is exactly {@code exactLen},
    // using trailing whitespace padding before the closing bracket (all-ASCII content,
    // so char length == byte length).
    private String generateExactLengthJSON(final int exactLen) {
        final StringBuilder sb = new StringBuilder();
        sb.append('[');
        while (sb.length() < exactLen - 10) {
            sb.append("1,");
        }
        sb.append('1');
        while (sb.length() < exactLen - 1) {
            sb.append(' ');
        }
        sb.append(']');
        return sb.toString();
    }

    // Content that is valid-but-tokenless, so buffers can be fed and fully consumed
    // without producing tokens: lets tests exercise feedInput() accounting directly.
    private byte[] whitespace(final int len) {
        final byte[] b = new byte[len];
        Arrays.fill(b, (byte) ' ');
        return b;
    }

    private String generateJSON(final int docLen) {
        final StringBuilder sb = new StringBuilder();
        sb.append("[");

        int i = 0;
        while (docLen > sb.length()) {
            sb.append(++i).append(",\n");
        }
        sb.append("true ] ");
        return sb.toString();
    }

    private void _verifyMaxDocLen(Runnable r) {
        StreamConstraintsException e = assertThrows(StreamConstraintsException.class, r::run);
        verifyException(e, "Document length");
        verifyException(e, "exceeds the maximum allowed ("
                +JSON_F_DOC_10K.streamReadConstraints().getMaxDocumentLength());
    }
}

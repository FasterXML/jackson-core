package tools.jackson.core.unittest.constraints;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

// [core#1929]: opt-in limit for scale of `BigDecimal`s exposed by parser
class BigDecimalScale1929Test extends AsyncTestBase
{
    private final static int MAX_SCALE = 100;

    private final JsonFactory DEFAULT_F = newStreamFactory();

    private final JsonFactory LIMITED_F = factory(MAX_SCALE);

    @Test
    void noLimitByDefault() throws Exception
    {
        assertEquals(-1, StreamReadConstraints.builder().build().getMaxBigDecimalScale());
        for (int mode : ALL_MODES) {
            assertDecimal(DEFAULT_F, mode, "1e10000000", -10_000_000);
            assertDecimal(DEFAULT_F, mode, "1e-10000000", 10_000_000);
        }
    }

    @Test
    void scaleWithinLimitAccepted() throws Exception
    {
        for (int mode : ALL_MODES) {
            assertDecimal(LIMITED_F, mode, "1e100", -MAX_SCALE);
            assertDecimal(LIMITED_F, mode, "1.5e101", -MAX_SCALE);
            assertDecimal(LIMITED_F, mode, "1e-100", MAX_SCALE);
            assertDecimal(LIMITED_F, mode, "0." + "1".repeat(MAX_SCALE), MAX_SCALE);
        }
    }

    @Test
    void scaleOverLimitRejected() throws Exception
    {
        for (int mode : ALL_MODES) {
            assertRejected(mode, "1e101", -101);
            assertRejected(mode, "1e-101", 101);
            assertRejected(mode, "0." + "1".repeat(101), 101);
        }
    }

    // Not through a parser: JDKs before 19 do not decode `1e2147483648`
    @Test
    void validateScale()
    {
        final StreamReadConstraints limited = StreamReadConstraints.builder()
                .maxBigDecimalScale(MAX_SCALE).build();
        limited.validateBigDecimalScale(MAX_SCALE);
        limited.validateBigDecimalScale(-MAX_SCALE);
        // `Math.abs()` of `Integer.MIN_VALUE` is negative
        for (int scale : new int[] { MAX_SCALE + 1, -MAX_SCALE - 1, Integer.MAX_VALUE, Integer.MIN_VALUE }) {
            assertFails(() -> limited.validateBigDecimalScale(scale), scale);
        }
        StreamReadConstraints.builder().build().validateBigDecimalScale(Integer.MIN_VALUE);
    }

    // Value must not become available through another accessor after failure
    @Test
    void rejectedAfterFailedAccess() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(LIMITED_F, mode, "1e101 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                for (int i = 0; i < 2; ++i) {
                    assertFails(p::getDecimalValue, -101);
                    assertFails(p::getNumberValue, -101);
                    assertFails(p::getNumberValueExact, -101);
                    assertFails(p::getNumberValueDeferred, -101);
                }
                // but others are
                assertEquals(1e101, p.getDoubleValue());
                assertEquals("1e101", p.getString());
            }
        }
    }

    @Test
    void otherAccessorsNotLimited() throws Exception
    {
        final JsonFactory f = factory(1);
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(f, mode, "[1e3, 1e3, 1e3]")) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                // Not returned as `BigDecimal`
                assertEquals("1e3", p.getNumberValueDeferred());
                assertEquals(1000.0d, p.getNumberValue());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                // Decoded as `BigDecimal` first, then converted
                assertEquals(BigInteger.valueOf(1000L), p.getBigIntegerValue());
                assertEquals(1000, p.getIntValue());
                assertEquals(1000L, p.getLongValue());
                assertEquals(1000.0f, p.getFloatValue());
                assertEquals(1000.0d, p.getDoubleValue());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                // Same, if `BigDecimal` itself was rejected
                assertFails(p::getDecimalValue, -3);
                assertEquals(1000L, p.getLongValue());
                assertEquals(1000.0d, p.getDoubleValue());
                assertEquals(BigInteger.valueOf(1000L), p.getBigIntegerValue());
            }
        }
    }

    // `getNumberValue()` returns `BigDecimal` if value already decoded as such
    @Test
    void numberValueAfterBigInteger() throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(LIMITED_F, mode, "1e101 ")) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(1e101, p.getNumberValue());
                assertEquals(BigInteger.TEN.pow(101), p.getBigIntegerValue());
                assertFails(p::getNumberValue, -101);
                assertFails(p::getNumberValueDeferred, -101);
                assertEquals(1e101, p.getDoubleValue());
            }
        }
    }

    // Scale of integral numbers is always 0
    @Test
    void integersNotLimited() throws Exception
    {
        final JsonFactory f = factory(1);
        for (String doc : new String[] { "0", "-123", "12345678901", "1" + "0".repeat(500) }) {
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, doc + " ")) {
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(new BigDecimal(doc), p.getDecimalValue());
                }
            }
        }
    }

    @Test
    void asyncParser() throws Exception
    {
        for (AsyncInput in : AsyncInput.values()) {
            for (int bytesPerRead : new int[] { 1, 3, 99 }) {
                try (AsyncReaderWrapper r = in.wrap(LIMITED_F, bytesPerRead, _jsonDoc("[1e100, 1e101]"))) {
                    assertToken(JsonToken.START_ARRAY, r.nextToken());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, r.nextToken());
                    assertEquals(new BigDecimal("1e100"), r.getDecimalValue());
                    assertToken(JsonToken.VALUE_NUMBER_FLOAT, r.nextToken());
                    assertFails(r::getDecimalValue, -101);
                }
            }
        }
    }

    @Test
    void configuration()
    {
        final StreamReadConstraints constraints = StreamReadConstraints.builder()
                .maxBigDecimalScale(MAX_SCALE).build();
        assertEquals(MAX_SCALE, constraints.getMaxBigDecimalScale());
        assertEquals(MAX_SCALE, constraints.rebuild().maxNameLength(5).build().getMaxBigDecimalScale());

        // Constructor without the setting
        assertEquals(-1, new RecordingStreamReadConstraints(1000).getMaxBigDecimalScale());

        // 0 and negative values mean "unlimited"
        for (int unlimited : new int[] { 0, -1, Integer.MIN_VALUE }) {
            assertEquals(-1, constraints.rebuild().maxBigDecimalScale(unlimited).build()
                    .getMaxBigDecimalScale());
        }
    }

    private void assertDecimal(JsonFactory f, int mode, String doc, int expScale) throws Exception
    {
        final BigDecimal exp = new BigDecimal(doc);
        assertEquals(expScale, exp.scale());
        try (JsonParser p = createParser(f, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(exp, p.getDecimalValue());
            assertEquals(exp, p.getNumberValue());
            assertEquals(exp, p.getNumberValueDeferred());
        }
        try (JsonParser p = createParser(f, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(exp, p.getNumberValueExact());
        }
    }

    private void assertRejected(int mode, String doc, int scale) throws Exception
    {
        try (JsonParser p = createParser(LIMITED_F, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertFails(p::getDecimalValue, scale);
        }
        try (JsonParser p = createParser(LIMITED_F, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertFails(p::getNumberValueExact, scale);
        }
        // and if already decoded as `double`
        try (JsonParser p = createParser(LIMITED_F, mode, doc + " ")) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(Double.parseDouble(doc), p.getDoubleValue());
            assertFails(p::getDecimalValue, scale);
        }
    }

    private void assertFails(Executable accessor, int scale)
    {
        StreamConstraintsException e = assertThrows(StreamConstraintsException.class, accessor);
        verifyException(e, "BigDecimal scale (" + scale + ") magnitude exceeds the maximum allowed (");
        verifyException(e, "from `StreamReadConstraints.getMaxBigDecimalScale()`)");
    }

    private JsonFactory factory(int maxScale) {
        return JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                        .maxBigDecimalScale(maxScale).build())
                .build();
    }
}

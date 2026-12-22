package tools.jackson.core.unittest.constraints;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests verifying that there are no limits for writing very long numbers
 * ({@link BigInteger}s and {@link BigDecimal}s) even using default
 * settings where reads may be prevented for security reasons.
 *
 * @since 2.15
 */
class LargeNumberWriteTest extends JacksonCoreTestBase
{
    private final static JsonFactory NO_LIMITS_JSON_F = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(Integer.MAX_VALUE).build())
            .build();

    private final static String DIGITS;
    static {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2500; i++) {
            sb.append(i % 10);
        }
        DIGITS = sb.toString();
    }

    private final static BigDecimal BIG_DECIMAL = new BigDecimal("0." + DIGITS);

    private final static BigInteger BIG_INT = new BigInteger(DIGITS);

    @Test
    void writeLargeNumbers() throws Exception
    {
        for (Number value : new Number[] { BIG_INT, BIG_DECIMAL }) {
            // byte-backed
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), bytes)) {
                _writeLargeNumberDoc(g, value);
            }
            try (JsonParser p = NO_LIMITS_JSON_F.createParser(ObjectReadContext.empty(),
                    bytes.toByteArray())) {
                _verifyLargeNumberDoc(p, value);
            }

            // char-backed
            StringWriter sw = new StringWriter();
            try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw)) {
                _writeLargeNumberDoc(g, value);
            }
            try (JsonParser p = NO_LIMITS_JSON_F.createParser(ObjectReadContext.empty(),
                    sw.toString())) {
                _verifyLargeNumberDoc(p, value);
            }

            // DataOutput / DataInput
            bytes = new ByteArrayOutputStream();
            try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(),
                    (DataOutput) new DataOutputStream(bytes))) {
                _writeLargeNumberDoc(g, value);
            }
            try (JsonParser p = NO_LIMITS_JSON_F.createParser(ObjectReadContext.empty(),
                    (DataInput) new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())))) {
                _verifyLargeNumberDoc(p, value);
            }
        }
    }

    private void _writeLargeNumberDoc(JsonGenerator g, Number bigValue)
    {
        g.writeStartObject();
        g.writeName("field");
        if (bigValue instanceof BigInteger bi) {
            g.writeNumber(bi);
        } else {
            g.writeNumber((BigDecimal) bigValue);
        }
        g.writeEndObject();
    }

    private void _verifyLargeNumberDoc(JsonParser p, Number bigValue)
    {
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("field", p.currentName());
        if (bigValue instanceof BigInteger) {
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(bigValue, p.getBigIntegerValue());
        } else {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(bigValue, p.getDecimalValue());
        }
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertNull(p.nextToken());
    }
}

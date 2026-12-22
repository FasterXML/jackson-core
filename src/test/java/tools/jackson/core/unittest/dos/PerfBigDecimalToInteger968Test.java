package tools.jackson.core.unittest.dos;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

// For [core#968]: shouldn't take multiple seconds
class PerfBigDecimalToInteger968Test extends JacksonCoreTestBase
{
    @Test
    @Timeout(value = 2000, unit = TimeUnit.MILLISECONDS)
    void bigAndTinyIntegerViaBigDecimal() throws Exception {
        for (String exp : new String[] { "25000000", "-25000000" }) {
            try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), "1e" + exp)) {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                        () -> p.getBigIntegerValue());
                // scale is negated exponent
                final String scale = exp.startsWith("-") ? exp.substring(1) : "-" + exp;
                assertThat(e.getMessage())
                    .startsWith("BigDecimal scale ("+scale+") magnitude exceeds the maximum allowed (100000, from `StreamReadConstraints.getMaxBigIntegerScale()`)");
            }
        }
    }
}

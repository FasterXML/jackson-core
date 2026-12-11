package tools.jackson.core.unittest.dos;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertNotNull;

// For [core#967]
class PerfBigDecimalParser967Test extends JacksonCoreTestBase
{
    // For [core#967]: shouldn't take multiple seconds
    @Test
    @Timeout(value = 3000, unit = TimeUnit.MILLISECONDS)
    void bigDecimalFromString() throws Exception {
        // Jackson's BigDecimalParser seems to be slower than JDK's;
        // won't fail if using latter.
        final String DOC = "1".repeat(500) + "1e10000000";

        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), DOC)) {
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertNotNull(p.getDecimalValue());
        }
    }
}

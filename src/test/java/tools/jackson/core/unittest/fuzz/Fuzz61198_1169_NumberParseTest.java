package tools.jackson.core.unittest.fuzz;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.fail;

// For
//
// * [core#1169],
// * https://bugs.chromium.org/p/oss-fuzz/issues/detail?id=61198
class Fuzz61198_1169_NumberParseTest extends JacksonCoreTestBase
{
    // NOTE! Not enough to enable just first, but both it seem
    private final static JsonFactory JSON_F = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)
            .enable(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)
            .build();

    @Test
    void leadingPlusSignMalformed() throws Exception {
        for (int mode : ALL_MODES) {
            _testLeadingPlusMalformed(JSON_F, mode);
        }
    }

    private void _testLeadingPlusMalformed(JsonFactory f, int mode) throws Exception
    {
        // But also, invalid case:
        try (JsonParser p = createParser(f, mode, "[ +X  1 ")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            try {
                JsonToken t = p.nextToken();
                assertToken(JsonToken.VALUE_NUMBER_INT, t);
                // Either one works:
//                p.getNumberType();
                p.getIntValue();
                fail("Should not pass, got: "+t);
            } catch (StreamReadException e) {
                verifyException(e, "Unexpected character ('X' (code 88");
            }
        }
    }
    
}

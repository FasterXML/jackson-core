package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [core#755]
class FloatParsingTest extends JacksonCoreTestBase
{
    private final static byte[] FLOATS_DOC = readResource("/data/floats-755.json");

    @Test
    void floatArray() throws Exception
    {
        for (int mode : ALL_MODES) {
            _testFloatArray(mode, false);
            _testFloatArray(mode, true);
        }
    }

    private void _testFloatArray(int mode, boolean useFastParser) throws Exception
    {
        // construct new instance to reduce buffer recycling etc:
        // (note: fast parser enabled by default)
        TokenStreamFactory jsonF = streamFactoryBuilder()
                .configure(StreamReadFeature.USE_FAST_DOUBLE_PARSER, useFastParser)
                .build();

        try (JsonParser p = createParser(jsonF, mode, FLOATS_DOC)) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());

            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(7.038531e-26f, p.getFloatValue());

            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(1.199999988079071f, p.getFloatValue());

            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(3.4028235677973366e38f, p.getFloatValue());

            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            assertEquals(7.006492321624086e-46f, p.getFloatValue());

            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
        }
    }
}

package tools.jackson.core.unittest.constraints;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.async.NonBlockingByteArrayJsonParser;
import tools.jackson.core.json.async.NonBlockingByteBufferJsonParser;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Set of basic unit tests for verifying that the token count
 * functionality works as expected.
 */
class TokenCountTest extends JacksonCoreTestBase
{
    private final static JsonFactory TOKEN_COUNTING_F = JsonFactory.builder()
        .streamReadConstraints(StreamReadConstraints.builder().maxTokenCount(Long.MAX_VALUE).build())
        .build();

    @Test
    void tokenCount() throws Exception
    {
        _verifyTokenCount("{ \"nums\": [1,2,3,4,5,6,7,8,9,10] }", 15);
        _verifyTokenCount("{ \"nums\": [1,2,3] }", 8);
        _verifyTokenCount(SAMPLE_DOC_JSON_SPEC, 27);
    }

    private void _verifyTokenCount(String doc, int expCount) throws Exception
    {
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(TOKEN_COUNTING_F, mode, doc)) {
                _verifyTokenCount(p, expCount);
            }
        }
        final byte[] input = utf8Bytes(doc);
        try (NonBlockingByteArrayJsonParser p = (NonBlockingByteArrayJsonParser) TOKEN_COUNTING_F
                .createNonBlockingByteArrayParser(ObjectReadContext.empty())) {
            p.feedInput(input, 0, input.length);
            p.endOfInput();
            _verifyTokenCount(p, expCount);
        }
        try (NonBlockingByteBufferJsonParser p = (NonBlockingByteBufferJsonParser) TOKEN_COUNTING_F
                .createNonBlockingByteBufferParser(ObjectReadContext.empty())) {
            p.feedInput(ByteBuffer.wrap(input));
            p.endOfInput();
            _verifyTokenCount(p, expCount);
        }
    }

    private void _verifyTokenCount(JsonParser p, int expCount)
    {
        assertEquals(0, p.currentTokenCount());
        while (p.nextToken() != null) { }
        assertEquals(expCount, p.currentTokenCount());
    }
}

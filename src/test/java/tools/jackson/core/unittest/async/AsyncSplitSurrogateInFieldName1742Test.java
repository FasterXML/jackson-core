package tools.jackson.core.unittest.async;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import tools.jackson.core.*;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

// 09-Oct-2026, tatu: [core#1742] feed split inside escaped surrogate pair
//   of a property name; all chunk sizes so every split offset gets covered
class AsyncSplitSurrogateInFieldName1742Test extends AsyncTestBase
{
    private final static JsonFactory FACTORY = new JsonFactory();
    private final static JsonFactory APOS_FACTORY = JsonFactory.builder()
            .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .build();

    @ParameterizedTest
    @EnumSource(AsyncInput.class)
    void splitInSurrogatePair(AsyncInput in) throws Exception
    {
        _testAllSplits(in, FACTORY, "{\"\\uD83D\\uDE00\":1}");
        _testAllSplits(in, FACTORY, "{\"ab\\uD83D\\uDE00cd\":1}");
        _testAllSplits(in, FACTORY, "{\"x\":{\"\\uD83D\\uDE00\":[true,\"v\"]}}");
        _testAllSplits(in, FACTORY, "{\"\\uD83D\\uDE00\\uD834\\uDD1E\":-1.5e3}");
        _testAllSplits(in, FACTORY, "{\"a\":1,\"\\ud834\\udd1e\":\"\\ud834\\udd1e\"}");

        _testAllSplits(in, APOS_FACTORY, "{'\\uD83D\\uDE00':1}");
        _testAllSplits(in, APOS_FACTORY, "{'ab\\uD83D\\uDE00cd':'x'}");
    }

    @ParameterizedTest
    @EnumSource(AsyncInput.class)
    void brokenSurrogatePair(AsyncInput in) throws Exception
    {
        // End-of-input within surrogate pair escape must fail, not hang or hit internal error
        for (String doc : new String[] {
                "{\"\\uD83D", "{\"\\uD83D\\", "{\"\\uD83D\\u", "{\"\\uD83D\\uDE", "{\"\\uD83D\\uDE0"
        }) {
            verifyFailsForAllSplits(in, FACTORY, utf8Bytes(doc),
                    "Unexpected end-of-input in character escape sequence");
        }
        for (String doc : new String[] {
                "{\"\\uD83D\":1}", "{\"\\uD83Dx\":1}", "{\"\\uD83D\\u0041\":1}", "{\"\\uD83D\\n\":1}"
        }) {
            verifyFailsForAllSplits(in, FACTORY, utf8Bytes(doc), "Broken surrogate pair");
        }
        verifyFailsForAllSplits(in, FACTORY, utf8Bytes("{\"\\uD83D\\uDEx0\":1}"),
                "expected a hex-digit");
    }

    private void _testAllSplits(AsyncInput in, JsonFactory f, String json) throws Exception
    {
        final byte[] doc = utf8Bytes(json);
        final String exp = _blockingTokens(f, doc);
        for (int chunk = 1; chunk <= doc.length; ++chunk) {
            try (AsyncReaderWrapper r = in.wrap(f, chunk, doc)) {
                assertEquals(exp, _asyncTokens(r), "chunk size "+chunk+", input "+in);
            }
        }
    }

    private String _blockingTokens(JsonFactory f, byte[] doc) throws Exception
    {
        StringBuilder sb = new StringBuilder();
        try (JsonParser p = f.createParser(ObjectReadContext.empty(), doc)) {
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                sb.append(t).append(':').append(p.getString()).append('|');
            }
        }
        return sb.toString();
    }

    private String _asyncTokens(AsyncReaderWrapper r) throws Exception
    {
        StringBuilder sb = new StringBuilder();
        JsonToken t;
        while ((t = r.nextToken()) != null) {
            sb.append(t).append(':').append(r.currentText()).append('|');
        }
        return sb.toString();
    }
}

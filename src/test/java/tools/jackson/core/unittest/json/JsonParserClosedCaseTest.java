package tools.jackson.core.unittest.json;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.*;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.testutil.MockDataInput;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests asserts that using closed `JsonParser` doesn't cause ArrayIndexOutOfBoundsException
 * with `nextXxx()` methods but returns `null` as expected.
 */
public class JsonParserClosedCaseTest
    extends JacksonCoreTestBase
{
    /**
     * Creates a list of (closed) parsers to tests.
     *
     * @return List of Object[2]. Object[0] is is the name of the class, Object[1] is instance itself.
     */
    public static Collection<Object[]> parsers() {
        ByteArrayInputStream inputStream = new ByteArrayInputStream(new byte[] { '{', '}' });
        ObjectReadContext ctxt = ObjectReadContext.empty();
        List<Object[]> list = new ArrayList<>();
        for (JsonParser p : new JsonParser[] {
                JSON_FACTORY.createParser(ctxt, new InputStreamReader(inputStream)),
                JSON_FACTORY.createParser(ctxt, inputStream),
                JSON_FACTORY.createParser(ctxt, new MockDataInput("{}"))
        }) {
            p.close();
            list.add(new Object[] { p.getClass().getSimpleName(), p });
        }
        return list;
    }

    @MethodSource("parsers")
    @ParameterizedTest(name = "{0}")
    void nullReturnedOnClosedParser(String parserName, JsonParser parser) throws Exception {
        assertNull(parser.nextName());
        assertFalse(parser.nextName(new SerializedString("")));
        assertNull(parser.nextToken());
        assertNull(parser.nextValue());
    }

    // [core#1441]: StreamReadFeature.CLEAR_CURRENT_TOKEN_ON_CLOSE
    @Test
    void clearCurrentTokenOnClose() throws Exception {
        for (boolean clear : new boolean[] { false, true }) {
            JsonFactory f = JsonFactory.builder()
                    .configure(StreamReadFeature.CLEAR_CURRENT_TOKEN_ON_CLOSE, clear)
                    .build();
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(f, mode, "[ 1 ]")) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    p.close();
                    if (clear) {
                        assertNull(p.currentToken());
                    } else {
                        assertToken(JsonToken.START_ARRAY, p.currentToken());
                    }
                }
            }
        }
    }
}

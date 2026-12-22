package tools.jackson.core.unittest.tofix;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.testutil.failure.JacksonTestFailureExpected;

import static org.junit.jupiter.api.Assertions.*;

// Failing tests for non-root-token problem [core#1557]: mangled numbers
// within Arrays not reported (consistently) for all backends.
// Each (input, mode) combination is a separate expected-failure case.
class ParserErrorHandling1557Test extends JacksonCoreTestBase
{
    // Input value, error message fragment; plain value (no accessor) means
    // error expected from `nextToken()` itself
    private final static String[][] CASES = {
        { "1.5x", "expected " },
        { "100k", "expected " },
        { "100/", "expected " },
        { "123true", "expected space" },
        { "1.5false", "expected space" }
    };

    private final static int[] MODES = {
        MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED, MODE_DATA_INPUT, MODE_READER
    };

    static List<Arguments> cases() {
        List<Arguments> result = new ArrayList<>();
        for (String[] c : CASES) {
            for (int mode : MODES) {
                result.add(Arguments.of(c[0], c[1], mode));
            }
        }
        return result;
    }

    // [core#1557]
    @JacksonTestFailureExpected
    @ParameterizedTest(name = "{0} (mode {2})")
    @MethodSource("cases")
    void mangledNonRootNumber(String value, String expMsg, int mode) throws Exception
    {
        try (JsonParser p = createParser(mode, "[ "+value+" ]")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            JsonToken t = p.nextToken();
            // Access value too, to force decoding for lazily-parsed numbers
            Number n = p.getNumberValue();
            fail("Should have gotten an exception for '"+value+"'; instead got ("+t+") number: "+n);
        } catch (StreamReadException e) {
            verifyException(e, expMsg);
        }
    }
}

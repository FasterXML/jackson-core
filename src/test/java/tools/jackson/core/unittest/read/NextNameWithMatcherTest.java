package tools.jackson.core.unittest.read;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

public class NextNameWithMatcherTest
    extends JacksonCoreTestBase
{
    private final static List<String> NAMES_1 = Arrays.asList("enabled", "a", "longerName", "otherStuff3");
    private final static List<String> NAMES_1_CASE_MISMATCH = Arrays.asList("ENABLED", "A", "LongerName", "otherStuff3");

    private final static List<Named> NAMED_LIST_1 = NAMES_1.stream().map(Named::fromString).toList();

    private final static PropertyNameMatcher MATCHER_CS_1 = JSON_FACTORY.constructNameMatcher(NAMED_LIST_1, true);
    private final static PropertyNameMatcher MATCHER_CI_1 = JSON_FACTORY.constructCINameMatcher(NAMED_LIST_1, true,
            Locale.US);

    private final static String DOC_1 = """
            { "a" : 4, "enabled" : true, "longerName" : "Billy-Bob Burger", "extra" : [ 0], "otherStuff3" : 0.25 }""";

    private final static String DOC_1_CASE_MISMATCH = """
            { "A" : 4, "ENABLED" : true, "LongerName" : "Billy-Bob Burger", "extra" : [0 ], "otherStuff3" : 0.25 }""";

    @Test
    void testSimpleCaseSensitive() throws Exception
    {
        for (int mode : ALL_MODES) {
            _verifyDoc1(createParser(mode, DOC_1), MATCHER_CS_1, NAMES_1);
        }
    }

    @Test
    void testSimpleCaseInsensitive() throws Exception
    {
        for (int mode : ALL_MODES) {
            // First, should still pass regular case-matching doc
            _verifyDoc1(createParser(mode, DOC_1), MATCHER_CI_1, NAMES_1);
            // but then mis-cased one too:
            _verifyDoc1(createParser(mode, DOC_1_CASE_MISMATCH), MATCHER_CI_1, NAMES_1_CASE_MISMATCH);
        }
    }

    private void _verifyDoc1(JsonParser p, PropertyNameMatcher matcher,
            List<String> names) throws Exception
    {
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.START_OBJECT, p.currentToken());

        assertEquals(1, p.nextNameMatch(matcher)); // ("enabled", "a", "longerName", "otherStuff3")
        assertEquals(names.get(1), p.currentName());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(4, p.getIntValue());

        assertEquals(0, p.nextNameMatch(matcher)); // ("enabled", "a", "longerName", "otherStuff3")
        assertEquals(names.get(0), p.currentName());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.VALUE_TRUE, p.currentToken());

        assertEquals(2, p.nextNameMatch(matcher)); // ("enabled", "a", "longerName", "otherStuff3")
        assertEquals(names.get(2), p.currentName());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.VALUE_STRING, p.currentToken());
        assertEquals("Billy-Bob Burger", p.getString());

        assertEquals(PropertyNameMatcher.MATCH_UNKNOWN_NAME, p.nextNameMatch(matcher));
        assertEquals("extra", p.currentName());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.START_ARRAY, p.currentToken());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(0, p.getIntValue());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.END_ARRAY, p.currentToken());

        assertEquals(3, p.nextNameMatch(matcher)); // ("enabled", "a", "longerName", "otherStuff3")
        assertEquals(names.get(3), p.currentName());
        assertEquals(PropertyNameMatcher.MATCH_ODD_TOKEN, p.nextNameMatch(matcher));
        assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.currentToken());
        assertEquals(0.25, p.getDoubleValue());

        assertEquals(PropertyNameMatcher.MATCH_END_OBJECT, p.nextNameMatch(matcher));
        assertToken(JsonToken.END_OBJECT, p.currentToken());

        p.close();
    }
}

package tools.jackson.core.unittest.sym;

import java.util.*;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.sym.BinaryNameMatcher;
import tools.jackson.core.sym.PropertyNameMatcher;
import tools.jackson.core.sym.SimpleNameMatcher;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.Named;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link PropertyNameMatcher} implementations: {@link SimpleNameMatcher}
 * (case-sensitive and -insensitive) and {@link BinaryNameMatcher} (with and
 * without padding of last quad).
 */
public class PropertyNameMatchersTest extends JacksonCoreTestBase
{
    @Test
    public void testSmallMatching()
    {
        // First small (1 - 4)
        _testMatching("single");
        _testMatching("1", "2a");
        // [core#1491]
        _testMatching("aaaabbbbcccc", "aaaabbbbcccc2");
        _testMatching("first", "secondlong", "3rd");
        _testMatching("first", "Second", "third");
        // ... with nulls
        _testMatching(null, "b", null);
    }

    @Test
    public void testMediumMatching()
    {
        _testMatching("a", "bcd", "Fittipaldi", "goober");
        _testMatching("a", "bcd", null, "goober");
        // important: non-null size still small, but full size big(ger)
        _testMatching("a", null, null, "goober", "xyz");

        // then bit larger
        _testMatching("foo", "bar", "foobar", "fubar", "bizzbah", "grimagnoefwemp");

        _testMatching("a", "b", "c", "d", "E", "f", "G", "h");
        _testMatching("a", "b", "d", "E", "f", "G");
        _testMatching("a", "b", null, "d", "E", "f", "G", null);
        _testMatching("areaNames", "audienceSubCategoryNames", "blockNames", "seatCategoryNames", "subTopicNames",
                "subjectNames", "topicNames", "topicSubTopics", "venueNames", "events", "performances");
    }

    @Test
    public void testLargeMatching()
    {
        // And then generate even bigger
        _testMatching(generate("base", 39));
        _testMatching(generate("Of ", 139));
        _testMatching(generate("ACE-", 499));

        // but ALSO make sure to use longer strings -- need longer pre/suffix
        _testMatching(generate2("-longer", 999)); // 9-12 bytes -> 3 quads
        _testMatching(generate("slartibartfast-", 3000));

        // 10-Dec-2026, tatu: these nulls used to be set but never tested
        List<String> names = generate("ACE-", 250);
        names.set(27, null);
        names.set(111, null);
        _testMatching(names);
    }

    static List<String> generate(String base, int count) {
        List<String> result = new ArrayList<>(count);
        while (--count >= 0) {
            String name = base + count;
            // important for interned case
            result.add(name.intern());
        }
        return result;
    }

    static List<String> generate2(String base, int count) {
        List<String> result = new ArrayList<>(count);
        while (--count >= 0) {
            String name = ""+ count + base;
            result.add(name.intern());
        }
        return result;
    }

    private void _testMatching(String... nameArray) {
        _testMatching(Arrays.asList(nameArray));
    }

    private void _testMatching(List<String> names) {
        _testCaseSensitive(names);
        _testCaseInsensitive(names);
        // BinaryNameMatcher does not support `null` names
        if (!names.contains(null)) {
            _testBinary(names, false);
            _testBinary(names, true);
        }
    }

    private void _testCaseSensitive(List<String> names)
    {
        PropertyNameMatcher matcher = SimpleNameMatcher.construct(null, names);
        for (int i = 0; i < names.size(); ++i) {
            String name = names.get(i);
            if (name != null) {
                _expectAnyMatch(matcher, names, i, name);
                // similarly, if different string
                _expectAnyMatch(matcher, names, i, new String(name));
                // but not with suffix
                _expectNonMatch(matcher, name+"FOOBAR");
            }
        }
    }

    private void _testCaseInsensitive(List<String> names)
    {
        final Locale locale = Locale.US;
        PropertyNameMatcher matcher = SimpleNameMatcher.constructCaseInsensitive(locale, named(names), true);
        for (int i = 0; i < names.size(); ++i) {
            String name = names.get(i);
            if (name != null) {
                _expectAnyMatch(matcher, names, i, name);
                _expectAnyMatch(matcher, names, i, new String(name));
                _expectAnyMatch(matcher, names, i, name.toLowerCase());
                _expectAnyMatch(matcher, names, i, name.toUpperCase());

                // but not if different
                _expectNonMatch(matcher, name+"FOOBAR");
            }
        }
    }

    private void _testBinary(List<String> names, boolean pad)
    {
        // note: strings MUST be intern()ed already
        BinaryNameMatcher matcher = BinaryNameMatcher.construct(names, pad);
        // ensure `toString()` is legal (just for funsies)
        assertNotNull(matcher.toString());
        for (int i = 0; i < names.size(); ++i) {
            String name = names.get(i);
            int match = _match(matcher, name, pad);
            if (match != i) {
                fail("Should have found '"+name+"' (index #"+i+" of total of "+names.size()
                        +", pad="+pad+"), didn't: got "+match);
            }
            // secondary: needs to work via backup-lookup
            _expectAnyMatch(matcher, names, i, name);
            // but not with suffix
            match = _match(matcher, name+"FOOBAR", pad);
            if (match != -1) {
                fail("Should NOT have any-matched '"+name+"FOOBAR' (pad="+pad+"); did match as: "+match);
            }
        }
    }

    private void _expectAnyMatch(PropertyNameMatcher matcher, List<String> names, int index,
            String name)
    {
        int match = matcher.matchName(name);
        if (match != index) {
            fail("Should have any-matched #"+index+" (of "+names.size()+") for '"+name+"', did not, got: "+match);
        }
    }

    private void _expectNonMatch(PropertyNameMatcher matcher, String name)
    {
        int match = matcher.matchName(name);
        if (match != PropertyNameMatcher.MATCH_UNKNOWN_NAME) {
            fail("Should NOT have any-matched '"+name+"'; did match with index #"+match);
        }
    }

    private List<Named> named(List<String> names) {
        return names.stream().map(Named::fromString)
                .collect(Collectors.toList());
    }

    static int _match(BinaryNameMatcher matcher, String name, boolean pad)
    {
        int[] quads = BinaryNameMatcher._quads(name, pad);
        switch (quads.length) {
        case 1:
            return matcher.matchByQuad(quads[0]);
        case 2:
            return matcher.matchByQuad(quads[0], quads[1]);
        case 3:
            return matcher.matchByQuad(quads[0], quads[1], quads[2]);
        default:
            return matcher.matchByQuad(quads, quads.length);
        }
    }

    /*
    /**********************************************************************
    /* [core#1798]: names with leading NULs in last partial quad must not
    /* match shorter names, when using padded quads
    /**********************************************************************
     */

    private final static List<String> NAMES_1798 = Arrays.asList("x", "abcde", "abcdefghi",
            "abcdefghijklm", "abcd", "abcdefgh");

    @Test
    public void testPaddedNoMatchForNulPrefixed1798()
    {
        BinaryNameMatcher matcher = BinaryNameMatcher.construct(NAMES_1798, true);
        _verifyPadded1798(matcher);
        assertEquals(-1, _match(matcher, "\0\0x", true));
        assertEquals(-1, _match(matcher, "abcdefgh\0\0i", true));
        assertEquals(-1, _match(matcher, "abcdefghijkl\0m", true));
        // full last quad: not padded, but differs in length (in quads)
        assertEquals(-1, _match(matcher, "\0\0\0x", true));
        assertEquals(-1, _match(matcher, "abcd\0\0\0e", true));

        // and via other factory methods
        List<Named> named = named(NAMES_1798);
        _verifyPadded1798(BinaryNameMatcher.constructFrom(named, false, true));
        _verifyPadded1798(BinaryNameMatcher.constructCaseInsensitive(Locale.ROOT,
                named, false, true));

        // Default (unpadded) mode still matches unpadded quads (but cannot
        // distinguish NUL-prefixed variants)
        matcher = BinaryNameMatcher.construct(NAMES_1798, false);
        for (int i = 0; i < NAMES_1798.size(); ++i) {
            assertEquals(i, _match(matcher, NAMES_1798.get(i), false));
        }
        assertEquals(0, _match(matcher, "\0x", false));
    }

    // Enough names to also use secondary/tertiary/spillover areas
    @Test
    public void testPaddedLarge1798()
    {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 1000; ++i) {
            names.add(("n"+i).intern());
        }
        BinaryNameMatcher matcher = BinaryNameMatcher.construct(names, true);
        for (int i = 0; i < names.size(); ++i) {
            assertEquals(i, _match(matcher, names.get(i), true));
            assertEquals(-1, _match(matcher, "\0"+names.get(i), true));
        }
    }

    private void _verifyPadded1798(BinaryNameMatcher matcher)
    {
        for (int i = 0; i < NAMES_1798.size(); ++i) {
            assertEquals(i, _match(matcher, NAMES_1798.get(i), true));
        }
        assertEquals(-1, _match(matcher, "\0x", true));
        assertEquals(-1, _match(matcher, "abcd\0e", true));
    }

    /*
    /**********************************************************************
    /* [core#1491]: PropertyNameMatcher collision, via parser
    /**********************************************************************
     */

    // Occurs with min of 12 chars (multiples of 4, 16 works).
    // Choice of first N does not matter, nor last (13th);
    // All of below show failure
    private final static String KEY_1 = "aaaabbbbcccc";
    private final static String KEY_2 = "aaaabbbbcccc2";
//    private final String KEY_1 = "a234b234c234";
//    private final String KEY_2 = "a234b234c234x";
//    private final String KEY_1 = "a234b234c234dXYZ";
//    private final String KEY_2 = "a234b234c234dXYZ0";

    private final static String DOC_1491 = """
{
"%s": "v3",
"%s": "v4"
}
""".formatted(KEY_1, KEY_2);

    @Test
    public void testViaParser1491() throws Exception
    {
        final PropertyNameMatcher matcher = JSON_FACTORY.constructNameMatcher(
                List.of(Named.fromString(KEY_1), Named.fromString(KEY_2)), false);

        for (int mode : ALL_MODES) {
            // First, regular reads
            try (JsonParser p = createParser(mode, DOC_1491)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals(KEY_1, p.currentName());
                _assertValue(p, "v3");
                assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
                assertEquals(KEY_2, p.currentName());
                _assertValue(p, "v4");
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }

            // Then, nextName() variants: with matching and wrong name
            for (boolean matching : new boolean[] { true, false }) {
                try (JsonParser p = createParser(mode, DOC_1491)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertEquals(matching, p.nextName(new SerializedString(matching ? KEY_1 : KEY_2)));
                    assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
                    assertEquals(KEY_1, p.currentName());
                    _assertValue(p, "v3");
                    assertEquals(matching, p.nextName(new SerializedString(matching ? KEY_2 : KEY_1)));
                    assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
                    assertEquals(KEY_2, p.currentName());
                    _assertValue(p, "v4");
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                }
            }

            // And finally via PropertyNameMatcher
            try (JsonParser p = createParser(mode, DOC_1491)) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                assertEquals(0, p.nextNameMatch(matcher));
                assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
                assertEquals(KEY_1, p.currentName());
                _assertValue(p, "v3");
                assertEquals(1, p.nextNameMatch(matcher));
                assertToken(JsonToken.PROPERTY_NAME, p.currentToken());
                assertEquals(KEY_2, p.currentName());
                _assertValue(p, "v4");
                assertToken(JsonToken.END_OBJECT, p.nextToken());
            }
        }
    }

    private void _assertValue(JsonParser p, String expected)
    {
        assertToken(JsonToken.VALUE_STRING, p.nextToken());
        assertEquals(expected, p.getString());
    }
}

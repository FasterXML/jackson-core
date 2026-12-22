package tools.jackson.core.unittest.sym;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.core.sym.BinaryNameMatcher;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.sym.SimpleNameMatcher;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static tools.jackson.core.unittest.sym.PropertyNameMatchersTest.generate;
import static tools.jackson.core.unittest.sym.PropertyNameMatchersTest.generate2;

// Specific tests that try to verify proper hashing goodness of
// `BinaryNameMatcher` and `SimpleNameMatcher`
public class NameMatcherHashTest extends JacksonCoreTestBase
{
    // Expected counts: first 4 for `BinaryNameMatcher` (primary, secondary,
    // tertiary, spill-over), last 2 for `SimpleNameMatcher` (secondary, spill)
    @Test
    public void testSuffix() {
        // 14-Nov-2017, tatu: Slightly optimized hashing with shifting, to reduce
        //   default collision counts
        _testSpillEfficiency(generate("", 99), 77, 16, 6, 0, 0, 0);
        _testSpillEfficiency(generate("base", 39), 33, 6, 0, 0, 7, 1);
        _testSpillEfficiency(generate("Of ", 139), 122, 16, 1, 0, 14, 6);
        _testSpillEfficiency(generate("ACE-", 499), 422, 66, 11, 0, 71, 34);
        // similarly, not so great (for SimpleNameMatcher)...
        _testSpillEfficiency(generate("SlartiBartFast#", 3000), 2192, 623, 185, 0, 479, 291);
    }

    @Test
    public void testPrefix() {
        _testSpillEfficiency(generate2("", 99), 77, 16, 6, 0, 0, 0);
        _testSpillEfficiency(generate2("base", 39), 29, 8, 2, 0, 5, 0);
        _testSpillEfficiency(generate2("Of ", 139), 116, 16, 7, 0, 15, 0);
        _testSpillEfficiency(generate2("ACE-", 499), 384, 92, 23, 0, 54, 3);
    }

    @Test
    public void testMisc() {
        _testSpillEfficiency(Arrays.asList(
                "player", "uri", "title", "width",
                "height", "format", "duration", "size",
                "bitrate", "copyright", "persons"),
                11, 0, 0, 0, 1, 0);
        _testSpillEfficiency(Arrays.asList("uri", "title", "width", "height", "size"),
                5, 0, 0, 0, 2, 0);
        _testSpillEfficiency(Arrays.asList("content", "images"),
                2, 0, 0, 0, 0, 0);
    }

    // [core#1841]: names differing only by order of quads 3+ must not share a hash
    @Test
    public void testTrailingQuadOrder() {
        final String[] blocks = { "AAAA", "BBBB", "CCCC", "DDDD" };
        List<String> names = new ArrayList<>();
        _permute("abcdefghijkl", blocks, new boolean[blocks.length], names);
        assertEquals(24, names.size());

        BinaryNameMatcher matcher = BinaryNameMatcher.construct(names, false);
        Set<Integer> hashes = new HashSet<>();
        for (int i = 0; i < names.size(); ++i) {
            int[] q = BinaryNameMatcher._quads(names.get(i));
            assertEquals(7, q.length);
            hashes.add(matcher.calcHash(q, q.length));
            assertEquals(i, matcher.matchByQuad(q, q.length));
        }
        assertEquals(names.size(), hashes.size(), "Hash collisions for permuted trailing quads");
        assertEquals(0, matcher.spilloverQuadCount());
    }

    // [core#1840]: long names hashed same way as by `ByteQuadsCanonicalizer` (with seed of 0)
    @Test
    public void testLongNameHashSameAsByteQuadsCanonicalizer() {
        List<String> names = generate("SlartiBartFast#", 100);
        names.add("x0__________aaaaaaak");
        names.add("x0__________aaabaaat");
        BinaryNameMatcher matcher = BinaryNameMatcher.construct(names, false);
        ByteQuadsCanonicalizer canon = ByteQuadsCanonicalizerTest.seededRoot(0);
        for (String name : names) {
            int[] q = BinaryNameMatcher._quads(name);
            assertEquals(canon.calcHash(q, q.length), matcher.calcHash(q, q.length));
        }
        // and pair that used to collide with weighted-sum of trailing quads
        int[] q1 = BinaryNameMatcher._quads("x0__________aaaaaaak");
        int[] q2 = BinaryNameMatcher._quads("x0__________aaabaaat");
        assertNotEquals(matcher.calcHash(q1, q1.length), matcher.calcHash(q2, q2.length));
    }

    private void _permute(String prefix, String[] blocks, boolean[] used, List<String> result) {
        boolean any = false;
        for (int i = 0; i < blocks.length; ++i) {
            if (!used[i]) {
                any = true;
                used[i] = true;
                _permute(prefix + blocks[i], blocks, used, result);
                used[i] = false;
            }
        }
        if (!any) {
            result.add(prefix);
        }
    }

    private void _testSpillEfficiency(List<String> names,
            int prim, int sec, int ter, int expSpills,
            int expTextSecondary, int expTextSpills)
    {
        final String desc = " ("+names.size()+" names like '"+names.get(0)+"')";
        BinaryNameMatcher quads = BinaryNameMatcher.construct(names, false);
        assertEquals(names.size(), quads.totalCount());

        assertEquals(prim, quads.primaryQuadCount(), "Primary count not matching"+desc);
        assertEquals(sec, quads.secondaryQuadCount(), "Secondary count not matching"+desc);
        assertEquals(ter, quads.tertiaryQuadCount(), "Tertiary count not matching"+desc);
        assertEquals(expSpills, quads.spilloverQuadCount(), "Spill count not matching"+desc);

        SimpleNameMatcher matcher = SimpleNameMatcher.construct(null, names);
        assertEquals(expTextSecondary, matcher.secondaryCount(), "Textual secondary count not matching"+desc);
        assertEquals(expTextSpills, matcher.spillCount(), "Textual spill count not matching"+desc);
    }
}

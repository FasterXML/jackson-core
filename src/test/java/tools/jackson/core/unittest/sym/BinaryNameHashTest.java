package tools.jackson.core.unittest.sym;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.core.sym.BinaryNameMatcher;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

// Specific tests that try to verify proper hashing goodness
public class BinaryNameHashTest extends JacksonCoreTestBase
{
    @Test
    public void testSuffix1() {
        // 14-Nov-2017, tatu: Slightly optimized hashing with shifting, to reduce
        //   default collision counts
        _testSpillEfficiency(generate("", 99), 77, 16, 6, 0);
    }

    @Test
    public void testSuffix2() {
        _testSpillEfficiency(generate("base", 39), 30, 8, 1, 0);
    }

    @Test
    public void testSuffix3() {
        _testSpillEfficiency(generate("Of ", 139), 108, 25, 6, 0);
    }

    @Test
    public void testSuffix4() {
        _testSpillEfficiency(generate("ACE-", 499), 405, 81, 13, 0);
    }

    @Test
    public void testSuffix5() {
        _testSpillEfficiency(generate("SlartiBartFast#", 3000), 2192, 623, 185, 0);
    }

    // [core#1841]: names differing only by order of quads 3+ must not share a hash
    @Test
    public void testTrailingQuadOrder() {
        final String[] blocks = { "AAAA", "BBBB", "CCCC", "DDDD" };
        List<String> names = new ArrayList<>();
        _permute("abcdefghijkl", blocks, new boolean[blocks.length], names);
        assertEquals(24, names.size());

        BinaryNameMatcher matcher = _construct(names);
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
        BinaryNameMatcher matcher = _construct(names);
        TestByteQuadsCanonicalizer canon = TestByteQuadsCanonicalizer.createRoot(0);
        for (String name : names) {
            int[] q = BinaryNameMatcher._quads(name);
            assertEquals(canon.calcHash(q, q.length), matcher.calcHash(q, q.length));
        }
        // and pair that used to collide with weighted-sum of trailing quads
        int[] q1 = BinaryNameMatcher._quads("x0__________aaaaaaak");
        int[] q2 = BinaryNameMatcher._quads("x0__________aaabaaat");
        assertNotEquals(matcher.calcHash(q1, q1.length), matcher.calcHash(q2, q2.length));
    }

    // [core#1936]: 2-quad names hashed same way as by `ByteQuadsCanonicalizer` (with seed of 0)
    @Test
    public void testTwoQuadHashSameAsByteQuadsCanonicalizer() {
        List<String> names = generate("ACE-", 499);
        names.addAll(generate("name", 9999));
        BinaryNameMatcher matcher = _construct(names);
        TestByteQuadsCanonicalizer canon = TestByteQuadsCanonicalizer.createRoot(0);
        for (int i = 0; i < names.size(); ++i) {
            int[] q = BinaryNameMatcher._quads(names.get(i));
            assertEquals(2, q.length);
            assertEquals(canon.calcHash(q[0], q[1]), matcher.calcHash(q[0], q[1]));
            assertEquals(i, matcher.matchByQuad(q[0], q[1]));
        }
        assertEquals(0, matcher.spilloverQuadCount());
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

    @Test
    public void testPrefix1() {
        _testSpillEfficiency(generate2("", 99), 77, 16, 6, 0);
    }
    @Test
    public void testPrefix2() {
        _testSpillEfficiency(generate2("base", 39), 32, 6, 1, 0);
    }
    @Test
    public void testPrefix3() {
        _testSpillEfficiency(generate2("Of ", 139), 105, 21, 11, 2);
    }
    @Test
    public void testPrefix4() {
        _testSpillEfficiency(generate2("ACE-", 499), 398, 77, 24, 0);
    }

    @Test
    public void testMisc11() {
        _testSpillEfficiency(Arrays.asList(
                "player", "uri", "title", "width",
                "height", "format", "duration", "size",
                "bitrate", "copyright", "persons"),
                7, 2, 2, 0);
    }

    public void testMisc5() {
        _testSpillEfficiency(Arrays.asList("uri", "title", "width", "height", "size"),
                4, 1, 0, 0);
    }

    public void testMisc2() {
        _testSpillEfficiency(Arrays.asList("content", "images"),
                2, 0, 0, 0);
    }

    private void _testSpillEfficiency(List<String> names,
            int prim, int sec, int ter,
            int expSpills)
    {
        BinaryNameMatcher quads = _construct(names);
        assertEquals(names.size(), quads.totalCount());

        assertEquals(prim, quads.primaryQuadCount(), "Primary count not matching");
        assertEquals(sec, quads.secondaryQuadCount(), "Secondary count not matching");
        assertEquals(ter, quads.tertiaryQuadCount(), "Tertiary count not matching");
        assertEquals(expSpills, quads.spilloverQuadCount(), "Spill count not matching");
    }

    private List<String> generate(String base, int count) {
        List<String> result = new ArrayList<>(count);
        while (--count >= 0) {
            String name = base + count;
            result.add(name.intern());
        }
        return result;
    }

    private List<String> generate2(String base, int count) {
        List<String> result = new ArrayList<>(count);
        while (--count >= 0) {
            String name = ""+ count + base;
            result.add(name.intern());
        }
        return result;
    }

    private BinaryNameMatcher _construct(List<String> names) {
        return BinaryNameMatcher.construct(names);
        /*
        BinaryNameMatcher m = BinaryNameMatcher.construct(names);
        System.err.println("DEBUG: matcher == "+m);
        for (String n : names) {
            System.err.println(" '"+n+"'");
        }
        return m;
        */
    }
}

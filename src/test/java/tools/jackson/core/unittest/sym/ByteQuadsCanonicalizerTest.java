package tools.jackson.core.unittest.sym;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ByteQuadsCanonicalizer} accessed directly (not via parser).
 */
class ByteQuadsCanonicalizerTest extends JacksonCoreTestBase
{
    /**
     * Sub-class needed to access protected seeded root construction.
     */
    static class SeededCanonicalizer extends ByteQuadsCanonicalizer
    {
        final static int MAX_ENTRIES_FOR_REUSE = ByteQuadsCanonicalizer.MAX_ENTRIES_FOR_REUSE;

        private SeededCanonicalizer(int seed) {
            super(DEFAULT_T_SIZE, seed);
        }
    }

    static ByteQuadsCanonicalizer seededRoot(int seed) {
        return new SeededCanonicalizer(seed);
    }

    // For property names of 4+ quads the trailing quads must be combined in an
    // order-dependent way: two names built from the same quads in a different
    // order should hash to different values, regardless of the table seed.
    @Test
    void tailQuadOrderingAffectsLongNameHash()
    {
        final int[] base = {
                0x61626364, 0x65666768, 0x696a6b6c, // q0..q2
                0x41414141, 0x42424242, 0x43434343, 0x44444444 // tail q3..q6
        };
        final int qlen = base.length;

        for (int seed : new int[] { 1, 137, -523743345, 0x7fffffff, 99 }) {
            ByteQuadsCanonicalizer canon = seededRoot(seed);
            int baseHash = canon.calcHash(base, qlen);

            // swap two trailing quads -> same quads, different order
            int[] swapped = base.clone();
            int tmp = swapped[3]; swapped[3] = swapped[5]; swapped[5] = tmp;
            assertNotEquals(baseHash, canon.calcHash(swapped, qlen),
                    "Reordering trailing quads should change hash (seed=" + seed + ")");

            // and a rotation of the whole tail
            int[] rotated = { base[0], base[1], base[2], base[4], base[5], base[6], base[3] };
            assertNotEquals(baseHash, canon.calcHash(rotated, qlen),
                    "Rotating trailing quads should change hash (seed=" + seed + ")");
        }
    }

    // [core#1840]: tail quads must not contribute to hash independently of seed:
    // names found to collide with one seed should not collide with another
    @Test
    void longNameCollisionsAreSeedDependent()
    {
        final ByteQuadsCanonicalizer canonA = seededRoot(33333);
        final ByteQuadsCanonicalizer canonB = seededRoot(987654321);

        // Pair that collided for every seed when tail was combined as weighted sum
        int[] q1 = calcQuads("x0__________aaaaaaak");
        int[] q2 = calcQuads("x0__________aaabaaat");
        assertNotEquals(canonA.calcHash(q1, q1.length), canonA.calcHash(q2, q2.length));
        assertNotEquals(canonB.calcHash(q1, q1.length), canonB.calcHash(q2, q2.length));

        // And then general case: find collisions for seed A among names that
        // only differ by 2 tail quads, verify they do not collide for seed B.
        // Sorting (hash, index) pairs finds same pairs as tracking last name seen per hash
        final int COUNT = 400_000;
        final int[] q = calcQuads("x0__________aaaaaaaa");
        final int[] tail3 = new int[COUNT], tail4 = new int[COUNT];
        final long[] hashAndIndex = new long[COUNT];
        final Random rnd = new Random(7);
        for (int i = 0; i < COUNT; ++i) {
            q[3] = tail3[i] = rnd.nextInt();
            q[4] = tail4[i] = rnd.nextInt();
            hashAndIndex[i] = ((long) canonA.calcHash(q, q.length) << 32) | i;
        }
        Arrays.sort(hashAndIndex);
        final int[] old = q.clone();
        int collisions = 0;
        for (int i = 1; i < COUNT; ++i) {
            if ((hashAndIndex[i] >> 32) != (hashAndIndex[i-1] >> 32)) {
                continue;
            }
            int prev = (int) hashAndIndex[i-1], curr = (int) hashAndIndex[i];
            if (tail3[prev] == tail3[curr] && tail4[prev] == tail4[curr]) {
                continue;
            }
            ++collisions;
            old[3] = tail3[prev];
            old[4] = tail4[prev];
            q[3] = tail3[curr];
            q[4] = tail4[curr];
            assertNotEquals(canonB.calcHash(old, old.length), canonB.calcHash(q, q.length),
                    "Collision for one seed should not be collision for another");
        }
        // sanity check: 400k names over 32-bit hash should give some collisions
        assertTrue(collisions > 0);
    }

    // [core#1936]: second quad of 2-quad names (5 to 8 bytes) must not contribute to
    // hash independently of seed: names found to collide with one seed should not
    // collide with another
    @Test
    void twoQuadCollisionsAreSeedDependent()
    {
        final ByteQuadsCanonicalizer canonA = seededRoot(33333);
        final ByteQuadsCanonicalizer canonB = seededRoot(987654321);

        // Sorting (hash, index) pairs, as with `longNameCollisionsAreSeedDependent()`
        final int COUNT = 400_000;
        final int[] q1 = new int[COUNT], q2 = new int[COUNT];
        final long[] hashAndIndex = new long[COUNT];
        final Random rnd = new Random(7);
        for (int i = 0; i < COUNT; ++i) {
            q1[i] = rnd.nextInt();
            q2[i] = rnd.nextInt();
            hashAndIndex[i] = ((long) canonA.calcHash(q1[i], q2[i]) << 32) | i;
        }
        Arrays.sort(hashAndIndex);
        int collisions = 0;
        for (int i = 1; i < COUNT; ++i) {
            if ((hashAndIndex[i] >> 32) != (hashAndIndex[i-1] >> 32)) {
                continue;
            }
            int prev = (int) hashAndIndex[i-1], curr = (int) hashAndIndex[i];
            if (q1[prev] == q1[curr] && q2[prev] == q2[curr]) {
                continue;
            }
            ++collisions;
            assertNotEquals(canonB.calcHash(q1[prev], q2[prev]), canonB.calcHash(q1[curr], q2[curr]),
                    "Collision for one seed should not be collision for another");
        }
        // sanity check: 400k names over 32-bit hash should give some collisions
        assertTrue(collisions > 0);
    }

    // [core#1938]: changes to 2 adjacent quads must not cancel each other out for a
    // significant portion of seeds (all cases here used to, for at least 20% of seeds)
    @Test
    void adjacentQuadChangesDoNotCancelOut()
    {
        final int[] base3 = calcQuads("fieldName123");
        _verifyRarelyCollides(base3, _change(base3, 1, 1, 0x21));
        _verifyRarelyCollides(base3, _change(base3, 1, 0x80000000, 0x80010000));

        final int[] base4 = calcQuads("fieldName1234567");
        _verifyRarelyCollides(base4, _change(base4, 1, 1, 0x21));
        _verifyRarelyCollides(base4, _change(base4, 2, 0x80000000, 0x88000000));

        final int[] base5 = calcQuads("customerFieldName123");
        _verifyRarelyCollides(base5, _change(base5, 1, 1, 0x21));
        _verifyRarelyCollides(base5, _change(base5, 2, 0x80000000, 0x88000000));
    }

    private static int[] _change(int[] base, int ix, int xor1, int xor2)
    {
        int[] q = base.clone();
        q[ix] ^= xor1;
        q[ix + 1] ^= xor2;
        return q;
    }

    private static void _verifyRarelyCollides(int[] q1, int[] q2)
    {
        final int seedCount = 1_000;
        final Random rnd = new Random(7);
        int collisions = 0;
        for (int i = 0; i < seedCount; ++i) {
            final ByteQuadsCanonicalizer canon = seededRoot(rnd.nextInt());
            if (_hash(canon, q1) == _hash(canon, q2)) {
                ++collisions;
            }
        }
        assertTrue(collisions < (seedCount / 20),
                "Same names collide for "+collisions+" out of "+seedCount+" seeds");
    }

    private static int _hash(ByteQuadsCanonicalizer canon, int[] q)
    {
        return (q.length == 3) ? canon.calcHash(q[0], q[1], q[2])
                : canon.calcHash(q, q.length);
    }

    // [core#1938]: all bits of the last quad must affect low bits of hash (used as index):
    // names that only differ in upper bits of one of its bytes should not all end up
    // in the same primary slot
    @Test
    void upperBitsOfLastQuadAffectIndex()
    {
        for (String template : new String[] {
                "fieldNam?123", "fieldName123?567", "customerFieldNam?123" }) {
            for (int seed : new int[] { 1, 137, 33333, 987654321 }) {
                ByteQuadsCanonicalizer symbols = seededRoot(seed)
                        .makeChild(JsonFactory.Feature.collectDefaults());
                // characters with same 2 lowest bits
                for (char c : "aeimquyAEIMQUY159".toCharArray()) {
                    String name = template.replace('?', c);
                    int[] q = calcQuads(name);
                    symbols.addName(name, q, q.length);
                }
                assertEquals(17, symbols.size());
                assertTrue(symbols.primaryCount() >= 9,
                        "Only "+symbols.primaryCount()+" of 17 names in primary slots for '"
                        +template+"', seed "+seed);
            }
        }
    }

    // Names must be retained when long name area grows (multiple times).
    // NOTE: 2.x version also verifies number of resizes, unused space; not accessible here
    @Test
    void longNameAreaGrowth() throws Exception
    {
        final int nameCount = 500;
        final int qlen = 5_000; // more than fixed minimum increment (4096)
        ByteQuadsCanonicalizer symbols = seededRoot(137)
                .makeChild(JsonFactory.Feature.collectDefaults());
        final int[] q = new int[qlen];
        Arrays.fill(q, 0x61616161);

        for (int i = 0; i < nameCount; ++i) {
            q[qlen - 1] = i;
            symbols.addName("name"+i, q, qlen);
        }
        assertEquals(nameCount, symbols.size());
        for (int i = 0; i < nameCount; ++i) {
            q[qlen - 1] = i;
            assertEquals("name"+i, symbols.findName(q, qlen));
        }
    }

    // Table must remain usable after being cleared due to reaching maximum size.
    // NOTE: 2.x version also verifies size of long name area; not accessible here
    @Test
    void usableAfterClear() throws Exception
    {
        ByteQuadsCanonicalizer symbols = seededRoot(137)
                .makeChild(JsonFactory.Feature.CANONICALIZE_PROPERTY_NAMES.getMask());
        final int[] q = calcQuads("customerFieldName123");
        int count = 0;
        do {
            assertTrue(count < 100_000, "Table should have been cleared");
            q[q.length - 1] = ++count;
            symbols.addName("name"+count, q, q.length);
        } while (symbols.size() == count);

        // only has the last name added
        assertEquals(1, symbols.size());
        assertEquals("name"+count, symbols.findName(q, q.length));
        q[q.length - 1] = 1;
        assertNull(symbols.findName(q, q.length));
    }

    @Test
    void multiplyByFourFifths()
    {
        // 10-Dec-2026, tatu: Step 7 -> 1009 for faster test runs; plus explicit top-of-range check
        for (int i = 0; i >= 0; i += 1009) {
            _verifyFourFifths(i);
        }
        for (int i = 0; i < 1000; ++i) {
            _verifyFourFifths(Integer.MAX_VALUE - i);
        }
    }

    private void _verifyFourFifths(int i)
    {
        int expected = (int) (i * 0.80);
        int actual = ByteQuadsCanonicalizer.multiplyByFourFifths(i);
        if (expected != actual) {
            fail("Input for 80% of "+i+" differs: expected="+expected+", actual="+actual);
        }
    }

    @Test
    void auxMethodsWithNewSymboTable() throws Exception
    {
        final int A_BYTES = 0x41414141; // "AAAA"
        final int B_BYTES = 0x42424242; // "BBBB"

        ByteQuadsCanonicalizer nc = ByteQuadsCanonicalizer.createRoot()
                .makeChild(JsonFactory.Feature.collectDefaults());
        assertNull(nc.findName(A_BYTES));
        assertNull(nc.findName(A_BYTES, B_BYTES));

        nc.addName("AAAA", new int[] { A_BYTES }, 1);
        assertEquals("AAAA", nc.findName(A_BYTES));
        nc.addName("AAAABBBB", new int[] { A_BYTES, B_BYTES }, 2);
        assertEquals("AAAABBBB", nc.findName(A_BYTES, B_BYTES));

        // and let's then just exercise this method so it gets covered;
        // it's only used for debugging.
        assertNotNull(nc.toString());
    }

    // [core#548]
    @Test
    void quadsIssue548() throws Exception
    {
        Random r = new Random(42);
        ByteQuadsCanonicalizer root = ByteQuadsCanonicalizer.createRoot();
        ByteQuadsCanonicalizer canon = root.makeChild(JsonFactory.Feature.collectDefaults());

        int[] collisions = new int[25];

        // generate collisions
        {
            int maybe = r.nextInt();
            int hash = canon.calcHash(maybe);
            int target = ((hash & (2048-1)) << 2);

            for (int i = 0; i < collisions.length; ) {
                maybe = r.nextInt();
                hash = canon.calcHash(maybe);
                int offset = ((hash & (2048-1)) << 2);

                if (offset == target) {
                    collisions[i++] = maybe;
                }
            }
        }

        // fill spillover area until _needRehash is true.
        for (int i = 0; i < 22 ; i++) {
            canon.addName(Integer.toString(i), collisions[i]);
        }
        // canon._needRehash is now true, since the spillover is full

        // release table to update tableinfo with canon's data
        canon.release();

        // new table pulls data from new tableinfo, that has a full spillover, but set _needRehash to false
        canon = root.makeChild(JsonFactory.Feature.collectDefaults());

        // canon._needRehash == false, so this will try to add another item to the spillover area, even though it is full
        canon.addName(Integer.toString(22), collisions[22]);
    }

    // "Placeholder" variant (added in 2.13): lookups are ok but never find
    // anything; additions are not allowed
    @Test
    void placeholderSymbolTable() throws Exception
    {
        final ByteQuadsCanonicalizer root = seededRoot(137);
        assertEquals(0, root.size());
        assertFalse(root.isCanonicalizing());

        final ByteQuadsCanonicalizer placeholder = root.makeChildOrPlaceholder(0);
        assertEquals(-1, placeholder.size());
        assertFalse(placeholder.isCanonicalizing());

        final int[] quads = calcQuads("abcd1234efgh5678"); // 4 ints

        assertNull(placeholder.findName(quads[0]));
        assertNull(placeholder.findName(quads[0], quads[1]));
        assertNull(placeholder.findName(quads[0], quads[1], quads[2]));
        assertNull(placeholder.findName(quads, quads.length));

        // try all variations
        for (Executable add : List.<Executable>of(
                () -> placeholder.addName("abcd", placeholder.calcHash(quads[0])),
                () -> placeholder.addName("abcd1234",
                        placeholder.calcHash(quads[0], quads[1])),
                () -> placeholder.addName("abcd1234efgh",
                        placeholder.calcHash(quads[0], quads[1], quads[2])),
                () -> placeholder.addName("abcd1234efgh5678",
                        placeholder.calcHash(quads, quads.length)))) {
            verifyException(assertThrows(Exception.class, add),
                    "Cannot add names to Placeholder");
        }

        // Verify nothing changed about state
        assertEquals(-1, placeholder.size());
        assertFalse(placeholder.isCanonicalizing());

        // and that "release" is fine too
        placeholder.release();

        // without changing root state either
        assertEquals(0, root.size());
        assertFalse(root.isCanonicalizing());
    }
}

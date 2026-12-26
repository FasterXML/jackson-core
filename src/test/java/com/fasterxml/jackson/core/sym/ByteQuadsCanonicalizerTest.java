package com.fasterxml.jackson.core.sym;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ByteQuadsCanonicalizerTest
    extends com.fasterxml.jackson.core.JUnit5TestBase
{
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
            ByteQuadsCanonicalizer canon = ByteQuadsCanonicalizer.createRoot(seed);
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
        final ByteQuadsCanonicalizer canonA = ByteQuadsCanonicalizer.createRoot(33333);
        final ByteQuadsCanonicalizer canonB = ByteQuadsCanonicalizer.createRoot(987654321);

        // Pair that collided for every seed when tail was combined as weighted sum
        int[] q1 = calcQuads("x0__________aaaaaaak");
        int[] q2 = calcQuads("x0__________aaabaaat");
        assertNotEquals(canonA.calcHash(q1, q1.length), canonA.calcHash(q2, q2.length));
        assertNotEquals(canonB.calcHash(q1, q1.length), canonB.calcHash(q2, q2.length));

        // And then general case: find collisions for seed A among names that
        // only differ by 2 tail quads, verify they do not collide for seed B
        final Map<Integer, int[]> seen = new HashMap<>();
        final Random rnd = new Random(7);
        int collisions = 0;
        for (int i = 0; i < 400_000; ++i) {
            int[] q = calcQuads("x0__________aaaaaaaa");
            q[3] = rnd.nextInt();
            q[4] = rnd.nextInt();
            int[] old = seen.put(canonA.calcHash(q, q.length), q);
            if (old != null && !Arrays.equals(old, q)) {
                ++collisions;
                assertNotEquals(canonB.calcHash(old, old.length), canonB.calcHash(q, q.length),
                        "Collision for one seed should not be collision for another");
            }
        }
        // sanity check: 400k names over 32-bit hash should give some collisions
        assertTrue(collisions > 0);
    }

    // Second quad of 2-quad names (5 to 8 bytes) must not contribute to hash
    // independently of seed: names found to collide with one seed should not
    // collide with another
    @Test
    void twoQuadCollisionsAreSeedDependent()
    {
        final ByteQuadsCanonicalizer canonA = ByteQuadsCanonicalizer.createRoot(33333);
        final ByteQuadsCanonicalizer canonB = ByteQuadsCanonicalizer.createRoot(987654321);

        final Map<Integer, int[]> seen = new HashMap<>();
        final Random rnd = new Random(7);
        int collisions = 0;
        for (int i = 0; i < 400_000; ++i) {
            int[] q = { rnd.nextInt(), rnd.nextInt() };
            int[] old = seen.put(canonA.calcHash(q[0], q[1]), q);
            if (old != null && !Arrays.equals(old, q)) {
                ++collisions;
                assertNotEquals(canonB.calcHash(old[0], old[1]), canonB.calcHash(q[0], q[1]),
                        "Collision for one seed should not be collision for another");
            }
        }
        // sanity check: 400k names over 32-bit hash should give some collisions
        assertTrue(collisions > 0);
    }

    // Changes to 2 adjacent quads must not cancel each other out for a significant
    // portion of seeds (all cases here used to, for at least 20% of seeds)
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
            final ByteQuadsCanonicalizer canon = ByteQuadsCanonicalizer.createRoot(rnd.nextInt());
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
    void upperBitsOfLastQuadAffectIndex() throws Exception
    {
        for (String template : new String[] {
                "fieldNam?123", "fieldName123?567", "customerFieldNam?123" }) {
            for (int seed : new int[] { 1, 137, 33333, 987654321 }) {
                ByteQuadsCanonicalizer symbols = ByteQuadsCanonicalizer.createRoot(seed)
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

    // Long name area must grow geometrically (no copy per name added), but with limited slack
    @Test
    void longNameAreaGrowth() throws Exception
    {
        final int nameCount = 500;
        final int qlen = 5_000; // more than fixed minimum increment (4096)
        ByteQuadsCanonicalizer symbols = ByteQuadsCanonicalizer.createRoot(137)
                .makeChild(JsonFactory.Feature.collectDefaults());
        final int[] q = new int[qlen];
        Arrays.fill(q, 0x61616161);

        int resizes = 0;
        for (int i = 0; i < nameCount; ++i) {
            final int[] before = symbols._hashArea;
            q[qlen - 1] = i;
            symbols.addName("name"+i, q, qlen);
            if (symbols._hashArea != before) {
                ++resizes;
            }
            int longNames = (i + 1) * qlen;
            int unused = symbols._hashArea.length - symbols._longNameOffset;
            assertTrue(unused <= Math.max(4096, longNames / 4),
                    "Too much unused space: "+unused+" with "+longNames+" used");
        }
        assertTrue(resizes < 50, "Too many resizes: "+resizes);

        assertEquals(nameCount, symbols.size());
        for (int i = 0; i < nameCount; ++i) {
            q[qlen - 1] = i;
            assertEquals("name"+i, symbols.findName(q, qlen));
        }
    }

    // [core#1947]: table with oversized long name area must not be shared via root
    @Test
    void largeLongNameAreaNotReused() throws Exception
    {
        final int flags = JsonFactory.Feature.collectDefaults();
        final int qlen = 10_000;
        final int[] q = new int[qlen];
        Arrays.fill(q, 0x61616161);
        final ByteQuadsCanonicalizer root = ByteQuadsCanonicalizer.createRoot(137);
        final int initialSize = root.makeChild(flags)._hashArea.length;

        // First: below limit, gets shared
        ByteQuadsCanonicalizer symbols = root.makeChild(flags);
        final int okCount = ByteQuadsCanonicalizer.MAX_LONG_NAME_AREA_FOR_REUSE / (2 * qlen);
        for (int i = 0; i < okCount; ++i) {
            q[qlen - 1] = i;
            symbols.addName("name"+i, q, qlen);
        }
        symbols.release();
        assertEquals(okCount, root.size());

        // Then: past limit (with few names), root table is cleared instead
        symbols = root.makeChild(flags);
        final int tooMany = 2 * okCount + 1;
        for (int i = okCount; i < tooMany; ++i) {
            q[qlen - 1] = i;
            symbols.addName("name"+i, q, qlen);
        }
        assertEquals(tooMany, symbols.size());
        assertTrue(tooMany < ByteQuadsCanonicalizer.MAX_ENTRIES_FOR_REUSE);
        symbols.release();
        assertEquals(0, root.size());
        assertEquals(initialSize, root.makeChild(flags)._hashArea.length);

        // and short names are still shared afterwards
        symbols = root.makeChild(flags);
        symbols.addName("abc", new int[] { 0x616263 }, 1);
        symbols.release();
        assertEquals(1, root.size());
    }

    @Test
    void multiplyByFourFifths()
    {
        int i = 0;
        for (; i >= 0; i += 7) {
            int expected = (int) (i * 0.80);
            int actual = ByteQuadsCanonicalizer.multiplyByFourFifths(i);
            if (expected != actual) {
                fail("Input for 80% of "+i+" differs: expected="+expected+", actual="+actual);
            }
        }
    }
}
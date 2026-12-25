package tools.jackson.core.unittest.sym;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.sym.ByteQuadsCanonicalizer;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ByteQuadsCanonicalizerTest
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
            ByteQuadsCanonicalizer canon = TestByteQuadsCanonicalizer.createRoot(seed);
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
        final ByteQuadsCanonicalizer canonA = TestByteQuadsCanonicalizer.createRoot(33333);
        final ByteQuadsCanonicalizer canonB = TestByteQuadsCanonicalizer.createRoot(987654321);

        // Pair that collided for every seed when tail was combined as weighted sum
        int[] q1 = quads("x0__________aaaaaaak");
        int[] q2 = quads("x0__________aaabaaat");
        assertNotEquals(canonA.calcHash(q1, q1.length), canonA.calcHash(q2, q2.length));
        assertNotEquals(canonB.calcHash(q1, q1.length), canonB.calcHash(q2, q2.length));

        // And then general case: find collisions for seed A among names that
        // only differ by 2 tail quads, verify they do not collide for seed B
        final Map<Integer, int[]> seen = new HashMap<>();
        final Random rnd = new Random(7);
        int collisions = 0;
        for (int i = 0; i < 400_000; ++i) {
            int[] q = quads("x0__________aaaaaaaa");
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
        final ByteQuadsCanonicalizer canonA = TestByteQuadsCanonicalizer.createRoot(33333);
        final ByteQuadsCanonicalizer canonB = TestByteQuadsCanonicalizer.createRoot(987654321);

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

    private static int[] quads(String name)
    {
        byte[] b = name.getBytes(StandardCharsets.UTF_8);
        int[] q = new int[b.length / 4];
        for (int i = 0; i < b.length; ++i) {
            q[i >> 2] = (q[i >> 2] << 8) | (b[i] & 0xFF);
        }
        return q;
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
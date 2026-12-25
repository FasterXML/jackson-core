package tools.jackson.core.unittest.sym;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.sym.CharsToNameCanonicalizer;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that directly modify/access underlying low-level symbol tables
 * (instead of indirectly using them via JsonParser).
 */
class TestSymbolTables extends JacksonCoreTestBase
{
    // Test for verifying stability of hashCode, wrt collisions, using
    // synthetic field name generation and character-based input
    @Test
    void syntheticWithChars()
    {
        // pass seed, to keep results consistent:
        CharsToNameCanonicalizer symbols = _charSymbols(-1);
        final int COUNT = 12000;
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, fieldNameFor(i));
        }

        // holy guacamoley... there are way too many. 31 gives 3567 (!), 33 gives 2747
        // ... at least before shuffling. Shuffling helps quite a lot, so:
        _assertCounts(symbols, COUNT, 16384, 3507, 6);

        // and final validation
        symbols.verifyInternalConsistency();
    }

    @Test
    void syntheticWithBytesNew()
    {
        // pass seed, to keep results consistent:
        ByteQuadsCanonicalizer symbols = _byteSymbols(33333);
        assertTrue(symbols.isCanonicalizing());

        final int COUNT = 12000;
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, fieldNameFor(i));
        }
        assertEquals(16384, symbols.bucketCount());

        // fragile, but essential to verify low collision counts;
        // anywhere between 70-80% primary matches, secondary between 10-20%,
        // most of remaining in tertiary, so that spill-over is empty or close to
        _assertCounts(symbols, COUNT, 8517, 2463, 1020, 0);
    }

    // [Issue#145]
    @Test
    void thousandsOfSymbolsWithChars()
    {
        CharsToNameCanonicalizer symbolsCRoot = CharsToNameCanonicalizer.createRoot(JSON_FACTORY);
        int exp = 0;

        for (int doc = 0; doc < 100; ++doc) {
            CharsToNameCanonicalizer symbolsC = symbolsCRoot.makeChild();
            for (int i = 0; i < 250; ++i) {
                assertNotNull(_add(symbolsC, "f_"+doc+"_"+i));
            }
            // validate further, just to make sure
            symbolsC.verifyInternalConsistency();

            symbolsC.release();
            exp += 250;
            if (exp > CharsToNameCanonicalizer.MAX_ENTRIES_FOR_REUSE) {
                exp = 0;
            }
            assertEquals(exp, symbolsCRoot.size());
        }

        // Note: cannot validate root instance, is not set up same way
    }

    // Since 2.6
    @Test
    void thousandsOfSymbolsWithNew()
    {
        ByteQuadsCanonicalizer symbolsBRoot = ByteQuadsCanonicalizerTest.seededRoot(33333);
        int exp = 0;
        ByteQuadsCanonicalizer symbolsB = null;

        // loop to get
        for (int doc = 0; doc < 100; ++doc) {
            symbolsB = symbolsBRoot.makeChild(JsonFactory.Feature.collectDefaults());
            for (int i = 0; i < 250; ++i) {
                String name = "f_"+doc+"_"+i;
                int[] quads = _add(symbolsB, name);
                assertEquals(name, symbolsB.findName(quads, quads.length));
            }
            symbolsB.release();

            exp += 250;
            if (exp > ByteQuadsCanonicalizerTest.SeededCanonicalizer.MAX_ENTRIES_FOR_REUSE) {
                exp = 0;
            }
            assertEquals(exp, symbolsBRoot.size());
        }

        // 05-Feb-2015, tatu: Fragile, but it is important to ensure that collision
        //   rates are not accidentally increased...
        // 70% primary hit rate, 21% secondary, 9% tertiary
        _assertCounts(symbolsB, 6250, 4378, 1322, 550, 0);
    }

    // [core#187]: unexpectedly high number of collisions for straight numbers
    @Test
    void collisionsWithChars187()
    {
        CharsToNameCanonicalizer symbols = _charSymbols(-1);
        final int COUNT = 30000;
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.valueOf(10000 + i));
        }
        // collision count rather high, but has to do; as well as max collision chain length
        _assertCounts(symbols, COUNT, 65536, 6001, 4);
    }

    // [core#187]: unexpectedly high number of collisions for straight numbers
    @Test
    void collisionsWithBytesNew187a()
    {
        ByteQuadsCanonicalizer symbols = _byteSymbols(1);

        final int COUNT = 43000;
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.valueOf(10000 + i));
        }
        assertEquals(65536, symbols.bucketCount());

        // 29-Mar-2015, tatu: To get collision counts down for this
        //    test took quite a bit of tweaking...
        // finally managed to get spillover to 0; other variants produced thousands
        _assertCounts(symbols, COUNT, 31709, 8635, 2656, 0);
    }

    // Another variant, but with 1-quad names
    @Test
    void collisionsWithBytesNew187b()
    {
        ByteQuadsCanonicalizer symbols = _byteSymbols(1);

        final int COUNT = 10000;
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.valueOf(i));
        }
        assertEquals(16384, symbols.bucketCount());

        // fragile, but essential to verify low collision counts;
        // here bit low primary, 55%; secondary higher than usual, above 25%;
        // most of remaining in tertiary, with a bit of spillover
        _assertCounts(symbols, COUNT, 5402, 2744, 1834, 20);
    }

    // [core#191]
    @Test
    void shortQuotedDirectChars()
    {
        final int COUNT = 400;

        CharsToNameCanonicalizer symbols = _charSymbols(-1);
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.format("\\u%04x", i));
        }
        _assertCounts(symbols, COUNT, 1024, 67, 2);
    }

    @Test
    void shortQuotedDirectBytes()
    {
        final int COUNT = 400;
        ByteQuadsCanonicalizer symbols = _byteSymbols(123);
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.format("\\u%04x", i));
        }
        assertEquals(512, symbols.bucketCount());
        _assertCounts(symbols, COUNT, 292, 78, 30, 0);
    }

    // [core#191]
    @Test
    void shortNameCollisionsDirect()
    {
        final int COUNT = 600;

        CharsToNameCanonicalizer symbols = _charSymbols(-1);
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.valueOf((char) i));
        }
        _assertCounts(symbols, COUNT, 1024, 146, 3);
    }

    @Test
    void shortNameCollisionsDirectNew()
    {
        final int COUNT = 700;
        ByteQuadsCanonicalizer symbols = _byteSymbols(333);
        for (int i = 0; i < COUNT; ++i) {
            _add(symbols, String.valueOf((char) i));
        }
        assertEquals(1024, symbols.bucketCount());

        // Primary is good, but secondary spills cluster in nasty way...
        _assertCounts(symbols, COUNT, 564, 122, 14, 0);
    }

    // to verify [jackson-core#213] -- did not fail, but ruled out low-level bug
    @Test
    void longSymbols17Bytes()
    {
        ByteQuadsCanonicalizer symbolsB = _byteSymbols(3);
        CharsToNameCanonicalizer symbolsC = _charSymbols(3);

        for (int i = 1001; i <= 1050; ++i) {
            String id = "lengthmatters"+i;
            _add(symbolsB, id);
            _add(symbolsC, id);
        }
        assertEquals(50, symbolsB.size());
        assertEquals(50, symbolsC.size());
    }

    // [core#1937]: seed must not contribute to hash independently of characters:
    // names found to collide with one seed should not collide with another
    @Test
    void charCollisionsAreSeedDependent()
    {
        final CharsToNameCanonicalizer symbolsA = _charSymbols(33333);
        final CharsToNameCanonicalizer symbolsB = _charSymbols(987654321);

        // Pair that collided for every seed with `hash * 33 + ch` (65*33+98 == 66*33+65)
        assertNotEquals(symbolsA.calcHash("xAbAb"), symbolsA.calcHash("xBABA"));
        assertNotEquals(symbolsB.calcHash("xAbAb"), symbolsB.calcHash("xBABA"));

        // And then general case: find collisions for seed A among names that
        // only differ by last 4 characters (any `char` value: ones from small
        // range do not collide), verify they do not collide for seed B.
        // Sorting (hash, index) pairs finds same pairs as tracking last name seen per hash
        final int COUNT = 400_000;
        final char[] name = "x0__________aaaa".toCharArray();
        final int suffixStart = name.length - 4;
        final char[] suffixes = new char[4 * COUNT];
        final long[] hashAndIndex = new long[COUNT];
        final Random rnd = new Random(7);
        for (int i = 0; i < COUNT; ++i) {
            for (int j = 0; j < 4; ++j) {
                suffixes[4 * i + j] = (char) rnd.nextInt(0x10000);
            }
            System.arraycopy(suffixes, 4 * i, name, suffixStart, 4);
            hashAndIndex[i] = ((long) symbolsA.calcHash(name, 0, name.length) << 32) | i;
        }
        Arrays.sort(hashAndIndex);
        final char[] other = name.clone();
        int collisions = 0;
        for (int i = 1; i < COUNT; ++i) {
            if ((hashAndIndex[i] >> 32) != (hashAndIndex[i-1] >> 32)) {
                continue;
            }
            System.arraycopy(suffixes, 4 * (int) hashAndIndex[i-1], other, suffixStart, 4);
            System.arraycopy(suffixes, 4 * (int) hashAndIndex[i], name, suffixStart, 4);
            if (Arrays.equals(other, name)) {
                continue;
            }
            ++collisions;
            assertNotEquals(symbolsB.calcHash(other, 0, other.length),
                    symbolsB.calcHash(name, 0, name.length));
        }
        // some expected, for 32-bit hash
        assertTrue(collisions > 0, "Should find collisions for seed A");
    }

    // Small set of names of "media item" document
    @Test
    void smallSymbolSet()
    {
        ByteQuadsCanonicalizer symbolsB = _byteSymbols(33333);
        CharsToNameCanonicalizer symbolsC = _charSymbols(33333);

        try (JsonParser p = JSON_FACTORY.createParser(testObjectReadContext(), MEDIA_ITEM_DOC)) {
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                if (t != JsonToken.PROPERTY_NAME) {
                    continue;
                }
                String name = p.currentName();
                int[] quads = calcQuads(name);
                if (symbolsB.findName(quads, quads.length) == null) {
                    symbolsB.addName(name, quads, quads.length);
                }
                _add(symbolsC, name);
            }
        }
        // 77% primary hit rate, 23% secondary
        _assertCounts(symbolsB, 13, 10, 3, 0, 0);

        // usually get 1 collision, but sometimes get lucky with 0; other times less so with 2
        // (with differing shifting for hash etc)
        _assertCounts(symbolsC, 13, 64, 1, 1);
    }

    private final static String MEDIA_ITEM_DOC = """
            {
              "media" : {
                "uri" : "http://foo.com",
                "title" : "Test title 1",
                "width" : 640,
                "height" : 480,
                "format" : "video/mpeg4",
                "duration" : 18000000,
                "size" : 58982400,
                "bitrate" : 262144,
                "persons" : [ ],
                "player" : "native",
                "copyright" : "None"
              },
              "images" : [
                {
                  "uri" : "http://bar.com",
                  "title" : "Test title 1",
                  "width" : 1024,
                  "height" : 768,
                  "size" : "LARGE"
                },
                {
                  "uri" : "http://foobar.org",
                  "title" : "Javaone Keynote",
                  "width" : 320,
                  "height" : 240,
                  "size" : "SMALL"
                } ]
              }""";

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private static CharsToNameCanonicalizer _charSymbols(int seed) {
        return CharsToNameCanonicalizer.createRoot(JSON_FACTORY, seed).makeChild();
    }

    private static ByteQuadsCanonicalizer _byteSymbols(int seed) {
        return ByteQuadsCanonicalizerTest.seededRoot(seed)
                .makeChild(JsonFactory.Feature.collectDefaults());
    }

    private static String _add(CharsToNameCanonicalizer symbols, String name) {
        char[] ch = name.toCharArray();
        return symbols.findSymbol(ch, 0, ch.length, symbols.calcHash(name));
    }

    private int[] _add(ByteQuadsCanonicalizer symbols, String name) {
        int[] quads = calcQuads(name);
        symbols.addName(name, quads, quads.length);
        return quads;
    }

    private static void _assertCounts(CharsToNameCanonicalizer symbols, int size,
            int buckets, int collisions, int maxCollisionLength)
    {
        assertEquals(size, symbols.size());
        assertEquals(buckets, symbols.bucketCount());
        assertEquals(collisions, symbols.collisionCount());
        assertEquals(maxCollisionLength, symbols.maxCollisionLength());
    }

    private static void _assertCounts(ByteQuadsCanonicalizer symbols, int size,
            int primary, int secondary, int tertiary, int spillover)
    {
        assertEquals(size, symbols.size());
        assertEquals(primary, symbols.primaryCount());
        assertEquals(secondary, symbols.secondaryCount());
        assertEquals(tertiary, symbols.tertiaryCount());
        assertEquals(spillover, symbols.spilloverCount());
    }
}

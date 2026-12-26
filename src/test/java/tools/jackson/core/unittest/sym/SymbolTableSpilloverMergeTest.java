package tools.jackson.core.unittest.sym;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonFactoryBuilder;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.sym.CharsToNameCanonicalizer;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that a document rejected for hash collisions in a symbol table
 * does not leave the shared root symbol table in a corrupt state for later parsers.
 * [core#1835]
 */
class SymbolTableSpilloverMergeTest
    extends JacksonCoreTestBase
{
    private final static String[] PREFIXES = { "x0__________", "x1__________" };

    // Same as (non-public) constants of `CharsToNameCanonicalizer`
    private final static int MAX_COLL_CHAIN_LENGTH = 150;
    private final static int MAX_COLL_CHAIN_FOR_REUSE = 75;

    // `CharsToNameCanonicalizer.MAX_COLL_CHAIN_LENGTH` (150) + 50: enough names to
    // overflow collision chain once, but not twice
    private final static int ONE_OVERFLOW_NAME_COUNT = 200;

    private final static int SEED = 33333;

    static class SymbolCountingJsonFactory extends JsonFactory
    {
        private static final long serialVersionUID = 1L;

        SymbolCountingJsonFactory() { }
        SymbolCountingJsonFactory(JsonFactoryBuilder b) { super(b); }

        int charSymbolCount() { return _rootCharSymbols.size(); }
        int charSymbolSeed() { return _rootCharSymbols.hashSeed(); }
        int byteSymbolSeed() { return _byteSymbolCanonicalizer.hashSeed(); }
        int byteSymbolCount() { return _byteSymbolCanonicalizer.size(); }

        // needed for non-blocking and DataInput parsers to be allowed for sub-class
        @Override
        public String getFormatName() { return FORMAT_NAME_JSON; }
    }

    // ByteQuadsCanonicalizer: byte-backed blocking parsers
    @Test
    void failedByteSymbolTableNotMerged() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            for (String prefix : PREFIXES) {
                byte[] doc = _doc(_sameBucketNames(f.byteSymbolSeed(), prefix));
                assertThrows(StreamConstraintsException.class, () -> _parseAll(f, mode, doc));
            }
            _parseAll(f, mode, _validDoc());
        }
    }

    // ByteQuadsCanonicalizer: non-blocking parser
    @Test
    void failedByteSymbolTableNotMergedAsync() throws Exception
    {
        for (int bytesPerRead : new int[] { 1, 1000 }) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            for (String prefix : PREFIXES) {
                byte[] doc = _doc(_sameBucketNames(f.byteSymbolSeed(), prefix));
                assertThrows(StreamConstraintsException.class,
                        () -> _parseAllAsync(f, bytesPerRead, doc));
            }
            _parseAllAsync(f, bytesPerRead, _validDoc());
        }
    }

    // ByteQuadsCanonicalizer: same, but directly against the symbol table
    @Test
    void failedByteSymbolTableNotMergedDirect() throws Exception
    {
        final ByteQuadsCanonicalizer root = TestByteQuadsCanonicalizer.createRoot(SEED);

        final ByteQuadsCanonicalizer failing =
                root.makeChild(JsonFactory.Feature.collectDefaults());
        assertThrows(StreamConstraintsException.class, () -> {
            _addAll(failing, _sameBucketNames(SEED, PREFIXES[0]));
        });
        // Released failing table must not corrupt (or even reach) the root:
        failing.release();
        assertEquals(0, root.size());

        // ... and the root stays usable: a normal child still merges
        final ByteQuadsCanonicalizer ok =
                root.makeChild(JsonFactory.Feature.collectDefaults());
        _addAll(ok, Arrays.asList("a", "b", "c"));
        ok.release();
        assertEquals(3, root.size());
    }

    // ByteQuadsCanonicalizer: table with spill-over area mostly (but not completely)
    // full must not be merged either: later documents would fail when adding
    // more names that end up in spill-over
    @Test
    void mostlySpilledByteSymbolTableNotMerged() throws Exception
    {
        for (int mode : ALL_BINARY_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            final List<String> names = _sameBucketShortNames(f.byteSymbolSeed());

            _parseAll(f, mode, _doc(names.subList(0, 400)));
            assertEquals(0, f.byteSymbolCount());
            _parseAll(f, mode, _doc(names.subList(400, names.size())));
            _parseAll(f, mode, _validDoc());
        }
    }

    @Test
    void mostlySpilledByteSymbolTableNotMergedAsync() throws Exception
    {
        for (int bytesPerRead : new int[] { 1, 1000 }) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            final List<String> names = _sameBucketShortNames(f.byteSymbolSeed());

            _parseAllAsync(f, bytesPerRead, _doc(names.subList(0, 400)));
            assertEquals(0, f.byteSymbolCount());
            _parseAllAsync(f, bytesPerRead, _doc(names.subList(400, names.size())));
            _parseAllAsync(f, bytesPerRead, _validDoc());
        }
    }

    // ByteQuadsCanonicalizer: table with over half of spill-over area in use is
    // not merged; one with less is
    @Test
    void mostlySpilledByteSymbolTableNotMergedDirect() throws Exception
    {
        final List<String> names = _sameBucketShortNames(SEED);
        final ByteQuadsCanonicalizer root = TestByteQuadsCanonicalizer.createRoot(SEED);

        ByteQuadsCanonicalizer child = root.makeChild(JsonFactory.Feature.collectDefaults());
        int ix = 0;
        // spill-over area of 2048-slot table has room for 512 entries
        while (child.bucketCount() < 2048 || child.spilloverCount() <= 256) {
            String name = names.get(ix++);
            child.addName(name, calcQuads(name), 2);
        }
        child.release();
        assertEquals(0, root.size());

        child = root.makeChild(JsonFactory.Feature.collectDefaults());
        _addAll(child, names.subList(0, ix - 1));
        assertEquals(256, child.spilloverCount());
        child.release();
        assertEquals(ix - 1, root.size());
    }

    // CharsToNameCanonicalizer: char-backed parsers
    @Test
    void failedCharSymbolTableNotMerged() throws Exception
    {
        for (int mode : ALL_TEXT_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            for (String prefix : PREFIXES) {
                byte[] doc = _doc(charCollidingNames(f.charSymbolSeed(), prefix, 512));
                assertThrows(StreamConstraintsException.class, () -> _parseAll(f, mode, doc));
            }
            _parseAll(f, mode, _validDoc());
        }
    }

    // CharsToNameCanonicalizer: nor should table with overflowed (but not failed)
    // collision chain be merged
    @Test
    void overflowedCharSymbolTableNotMerged() throws Exception
    {
        for (int mode : ALL_TEXT_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            _parseAll(f, mode, _doc(charCollidingNames(f.charSymbolSeed(), PREFIXES[0],
                    ONE_OVERFLOW_NAME_COUNT)));
            assertEquals(0, f.charSymbolCount());

            // but other tables still are
            _parseAll(f, mode, _doc(Arrays.asList("a", "b", "c")));
            assertEquals(3, f.charSymbolCount());
        }
    }

    // CharsToNameCanonicalizer: nor table with long collision chain that has
    // not overflowed; one with chain of up to MAX_COLL_CHAIN_FOR_REUSE is
    @Test
    void longChainCharSymbolTableNotMerged() throws Exception
    {
        final int maxChain = MAX_COLL_CHAIN_LENGTH;
        final int maxShared = MAX_COLL_CHAIN_FOR_REUSE;
        for (int mode : ALL_TEXT_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            // first name goes in primary slot, the rest in collision chain:
            // longest chain that does not overflow
            _parseAll(f, mode, _doc(charCollidingNames(f.charSymbolSeed(),
                    PREFIXES[0], maxChain + 1)));
            assertEquals(0, f.charSymbolCount());
            // one over what is shared
            _parseAll(f, mode, _doc(charCollidingNames(f.charSymbolSeed(),
                    PREFIXES[0], maxShared + 2)));
            assertEquals(0, f.charSymbolCount());

            _parseAll(f, mode, _doc(charCollidingNames(f.charSymbolSeed(),
                    PREFIXES[0], maxShared + 1)));
            assertEquals(maxShared + 1, f.charSymbolCount());
        }
    }

    // CharsToNameCanonicalizer: long (but shared) chain in root must not prevent
    // names of later documents from being shared
    @Test
    void longChainInCharRootPurged() throws Exception
    {
        final int maxShared = MAX_COLL_CHAIN_FOR_REUSE;
        for (int mode : ALL_TEXT_MODES) {
            final SymbolCountingJsonFactory f = new SymbolCountingJsonFactory();
            final List<String> colliding = charCollidingNames(f.charSymbolSeed(),
                    PREFIXES[0], maxShared + 2);
            // last name extends the chain past what is shared
            final byte[] doc = _doc(Arrays.asList("a", "b", "c", colliding.get(maxShared + 1)));
            _parseAll(f, mode, _doc(colliding.subList(0, maxShared + 1)));
            assertEquals(maxShared + 1, f.charSymbolCount());

            // not merged, but root is cleared
            _parseAll(f, mode, doc);
            assertEquals(0, f.charSymbolCount());
            // so that names are shared again
            _parseAll(f, mode, doc);
            assertEquals(4, f.charSymbolCount());

            // but root without long chain is retained
            _parseAll(f, mode, _doc(colliding));
            assertEquals(4, f.charSymbolCount());
        }
    }

    private void _addAll(ByteQuadsCanonicalizer symbols, List<String> names)
    {
        for (String name : names) {
            int[] q = calcQuads(name);
            symbols.addName(name, q, q.length);
        }
    }

    private void _parseAll(JsonFactory f, int mode, byte[] doc)
    {
        try (JsonParser p = createParser(f, mode, doc)) {
            while (p.nextToken() != null) { }
        }
    }

    private void _parseAllAsync(JsonFactory f, int bytesPerRead, byte[] doc)
    {
        AsyncReaderWrapper r = AsyncTestBase.asyncForBytes(f, bytesPerRead, doc, 0);
        try {
            while (r.nextToken() != null) { }
        } finally {
            r.close();
        }
    }

    // Names (of 4+ quads) that share low bits of hash for given seed, and so
    // end up in the same primary bucket, eventually filling the spill-over area
    private List<String> _sameBucketNames(int seed, String prefix)
    {
        return _sameBucketNames(seed, prefix, 0);
    }

    // Same, but with names of 8 bytes (2 full quads)
    private List<String> _sameBucketShortNames(int seed)
    {
        // start from first 7-character value
        return _sameBucketNames(seed, "k", 36 * 36 * 36 * 36 * 36 * 36);
    }

    private List<String> _sameBucketNames(int seed, String prefix, int start)
    {
        final ByteQuadsCanonicalizer hasher = TestByteQuadsCanonicalizer.createRoot(seed);
        final int mask = 0x7FF; // same bucket for tables of up to 2048 slots
        List<String> result = new ArrayList<>();
        for (int i = start; result.size() < 700; ++i) {
            String name = prefix + Integer.toString(i, 36);
            int[] q = calcQuads(name);
            int hash = (q.length == 2) ? hasher.calcHash(q[0], q[1])
                    : hasher.calcHash(q, q.length);
            if ((hash & mask) == 0) {
                result.add(name);
            }
        }
        return result;
    }

    // Names that end up in the same slot of char-based symbol table for given
    // seed, and so in the same collision chain
    // 25-Dec-2026, pjfanning: [core#1937] used to be sequences of "Ab" and "BA", which
    //   hashed the same regardless of seed
    static List<String> charCollidingNames(int seed, String prefix, int count)
    {
        final CharsToNameCanonicalizer hasher =
                CharsToNameCanonicalizer.createRoot(new JsonFactory(), seed);
        final int mask = 0xFFF; // same slot for tables of up to 4096 slots
        List<String> result = new ArrayList<>();
        for (int i = 0; result.size() < count; ++i) {
            String name = prefix + Integer.toString(i, 36);
            // same shuffling as `CharsToNameCanonicalizer._hashToIndex()`
            int hash = hasher.calcHash(name);
            hash += (hash >>> 15);
            hash ^= (hash << 7);
            hash += (hash >>> 3);
            if ((hash & mask) == 0) {
                result.add(name);
            }
        }
        return result;
    }

    private byte[] _validDoc()
    {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 3000; ++i) {
            names.add("field" + i);
        }
        return _doc(names);
    }

    static byte[] _doc(List<String> names)
    {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < names.size(); ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(names.get(i)).append("\":0");
        }
        return utf8Bytes(sb.append('}').toString());
    }
}

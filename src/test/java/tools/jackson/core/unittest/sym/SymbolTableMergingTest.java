package tools.jackson.core.unittest.sym;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonFactoryBuilder;
import tools.jackson.core.json.ReaderBasedJsonParser;
import tools.jackson.core.json.UTF8StreamJsonParser;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.sym.CharsToNameCanonicalizer;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for verifying that {@link JsonParser} instances properly
 * merge back symbols to the root symbol table; and that tables of documents
 * rejected for hash collisions do not ([core#1835]).
 */
@SuppressWarnings("serial")
class SymbolTableMergingTest
    extends JacksonCoreTestBase
{
    /**
     * To peek into state of "root" symbol tables (parent of all symbol
     * tables for parsers constructed by this factory) we need to
     * add some methods.
     */
    final static class MyJsonFactory extends JsonFactory
    {
        MyJsonFactory() { }
        MyJsonFactory(JsonFactoryBuilder b) { super(b); }

        public int byteSymbolCount() { return _byteSymbolCanonicalizer.size(); }
        public int charSymbolCount() { return _rootCharSymbols.size(); }
        public int byteSymbolSeed() { return _byteSymbolCanonicalizer.hashSeed(); }
        public int charSymbolSeed() { return _rootCharSymbols.hashSeed(); }

        public int symbolCount(boolean useBytes) {
            return useBytes ? byteSymbolCount() : charSymbolCount();
        }

        // needed for non-blocking and DataInput parsers to be allowed for sub-class
        @Override
        public String getFormatName() { return FORMAT_NAME_JSON; }
    }

    final static String JSON = "{ \"a\" : 3, \"aaa\" : 4, \"_a\" : 0 }";
    final static String STALE_SMALL_DOC = a2q("{'a':1}");
    final static String STALE_LARGE_DOC = a2q("{'a':1,'b':2,'c':3}");

    private final static boolean[] BYTES_AND_CHARS = { true, false };

    @Test
    void symbolsMergedOnClose() throws Exception
    {
        for (boolean useBytes : BYTES_AND_CHARS) {
            MyJsonFactory f = new MyJsonFactory();
            JsonParser p = _getParser(f, JSON, useBytes);
            // Let's check 2 names
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());

            // shouldn't update before close or EOF:
            assertEquals(0, f.symbolCount(useBytes));
            p.close();
            // but should after close
            assertEquals(2, f.symbolCount(useBytes));
        }
    }

    @Test
    void symbolsMergedOnEOF() throws Exception
    {
        for (boolean useBytes : BYTES_AND_CHARS) {
            MyJsonFactory f = new MyJsonFactory();
            JsonParser p = _getParser(f, JSON, useBytes);
            while (p.nextToken() != null) {
                // shouldn't update before hitting end
                assertEquals(0, f.symbolCount(useBytes));
            }
            // but now should have it after hitting EOF
            assertEquals(3, f.symbolCount(useBytes));
            p.close();
            assertEquals(3, f.symbolCount(useBytes));
        }
    }

    @Test
    void staleSymbolsWithClose() throws Exception
    {
        for (boolean useBytes : BYTES_AND_CHARS) {
            MyJsonFactory f = new MyJsonFactory();

            JsonParser smaller = _getParser(f, STALE_SMALL_DOC, useBytes);
            assertToken(JsonToken.START_OBJECT, smaller.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, smaller.nextToken());

            JsonParser larger = _getParser(f, STALE_LARGE_DOC, useBytes);
            while (larger.nextToken() != null) { }
            larger.close();
            assertEquals(3, f.symbolCount(useBytes));

            smaller.close();
            assertEquals(3, f.symbolCount(useBytes));
        }
    }

    @Test
    void hashCalc() throws Exception
    {
        CharsToNameCanonicalizer sym = CharsToNameCanonicalizer.createRoot(JSON_FACTORY);
        char[] str1 = "foo".toCharArray();
        char[] str2 = " foo ".toCharArray();

        assertEquals(sym.calcHash(str1, 0, 3), sym.calcHash(str2, 1, 3));
    }

    // [core#1949]: Root table must be limited by both number and total length of names
    @Test
    void hugeNamesNotRetained() throws Exception
    {
        final int nameLen = 40_000;
        // Same for `ByteQuadsCanonicalizer.MAX_HASH_AREA_FOR_REUSE` (in ints, so 1 MB) and
        // `CharsToNameCanonicalizer.MAX_NAME_CHARS_FOR_REUSE`; neither accessible from here
        final int maxTotalLen = 0x100000;
        for (boolean useBytes : BYTES_AND_CHARS) {
            _testWithTooBigTable(useBytes, maxTotalLen / nameLen, nameLen);
        }
    }

    @Test
    void tooManyNamesNotRetained() throws Exception
    {
        _testWithTooBigTable(true,
                ByteQuadsCanonicalizerTest.SeededCanonicalizer.MAX_ENTRIES_FOR_REUSE, 20);
        _testWithTooBigTable(false, CharsToNameCanonicalizer.MAX_ENTRIES_FOR_REUSE, 20);
    }

    private void _testWithTooBigTable(boolean useBytes, int maxCount, int nameLen)
    {
        MyJsonFactory f = new MyJsonFactory();

        // Names from other documents retained when a document exceeds the limit
        _parseUniqueNames(f, useBytes, 0, 200, 20);
        assertEquals(200, f.symbolCount(useBytes));
        _parseUniqueNames(f, useBytes, 1, maxCount + 1, nameLen);
        assertEquals(200, f.symbolCount(useBytes));

        // Below limit, gets shared
        final int okCount = maxCount * 3 / 4;
        _parseUniqueNames(f, useBytes, 2, okCount, nameLen);
        assertEquals(200 + okCount, f.symbolCount(useBytes));

        // But if limit exceeded with root table already large, it is cleared
        _parseUniqueNames(f, useBytes, 3, maxCount / 2, nameLen);
        assertEquals(0, f.symbolCount(useBytes));

        // and short names are still shared afterwards
        _parseUniqueNames(f, useBytes, 4, 200, 20);
        assertEquals(200, f.symbolCount(useBytes));

        // Document that only exceeds limit with names from others: shared when repeated
        f = new MyJsonFactory();
        _parseUniqueNames(f, useBytes, 0, maxCount * 2 / 5, nameLen);
        final int docCount = maxCount * 7 / 10;
        _parseUniqueNames(f, useBytes, 1, docCount, nameLen);
        assertEquals(0, f.symbolCount(useBytes));
        for (int i = 0; i < 2; ++i) {
            _parseUniqueNames(f, useBytes, 1, docCount, nameLen);
            assertEquals(docCount, f.symbolCount(useBytes));
        }
    }

    // [core#1949]: ... but limits should not affect documents with names of reasonable
    // length (number of names just below `MAX_ENTRIES_FOR_REUSE`)
    @Test
    void manyNamesRetained() throws Exception
    {
        for (boolean useBytes : BYTES_AND_CHARS) {
            final int docCount = useBytes ? 59 : 119;
            final int nameLen = useBytes ? 100 : 80;
            MyJsonFactory f = new MyJsonFactory();
            for (int i = 1; i <= docCount; ++i) {
                _parseUniqueNames(f, useBytes, i, 100, nameLen);
                assertEquals(100 * i, f.symbolCount(useBytes));
            }
        }
    }

    private void _parseUniqueNames(MyJsonFactory f, boolean useBytes,
            int docId, int nameCount, int nameLen)
    {
        final String pad = "x".repeat(nameLen - 8);
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < nameCount; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(String.format("%04d%04d", docId, i)).append(pad).append("\":0");
        }
        String doc = sb.append('}').toString();
        try (JsonParser p = useBytes
                ? f.createParser(ObjectReadContext.empty(), utf8Bytes(doc))
                : f.createParser(ObjectReadContext.empty(), doc)) {
            while (p.nextToken() != null) { }
        }
    }

    private JsonParser _getParser(MyJsonFactory f, String doc, boolean useBytes)
    {
        JsonParser p;
        if (useBytes) {
            p = f.createParser(ObjectReadContext.empty(), utf8Bytes(doc));
            assertEquals(UTF8StreamJsonParser.class, p.getClass());
        } else {
            p = f.createParser(ObjectReadContext.empty(), doc);
            assertEquals(ReaderBasedJsonParser.class, p.getClass());
        }
        assertEquals(0, f.symbolCount(useBytes));
        return p;
    }

    /*
    /**********************************************************
    /* Tests for [core#1835]: a document rejected for hash collisions
    /* must not leave the shared root symbol table in a corrupt state
    /* for later parsers
    /**********************************************************
     */

    private final static String[] PREFIXES = { "x0__________", "x1__________" };

    // for 2-quad names
    private final static String SHORT_PREFIX = "x0__";

    // Same as (non-public) constants of `CharsToNameCanonicalizer`
    private final static int MAX_COLL_CHAIN_LENGTH = 150;
    private final static int MAX_COLL_CHAIN_FOR_REUSE = 75;

    // `CharsToNameCanonicalizer.MAX_COLL_CHAIN_LENGTH` (150) + 50: enough names to
    // overflow collision chain once, but not twice
    private final static int ONE_OVERFLOW_NAME_COUNT = 200;

    private final static int SEED = 33333;

    private final static int[] ASYNC_BYTES_PER_READ = { 1, 1000 };

    // ByteQuadsCanonicalizer: byte-backed blocking and non-blocking parsers.
    // 10-Dec-2026, tatu: Share one factory (failed tables leave root empty) so that
    //   colliding names (costly to find) are generated just once per prefix
    @Test
    void failedByteSymbolTableNotMerged() throws Exception
    {
        final MyJsonFactory f = new MyJsonFactory();
        for (String prefix : PREFIXES) {
            final byte[] doc = _doc(_sameBucketNames(f.byteSymbolSeed(), prefix));
            for (int mode : ALL_BINARY_MODES) {
                assertThrows(StreamConstraintsException.class, () -> _parseAll(f, mode, doc));
            }
            for (int bytesPerRead : ASYNC_BYTES_PER_READ) {
                assertThrows(StreamConstraintsException.class,
                        () -> _parseAllAsync(f, bytesPerRead, doc));
            }
        }
        assertEquals(0, f.byteSymbolCount());

        // Root must remain usable; distinct (same-length) names for each parser
        // so that all add new names
        char tag = 'a';
        for (int mode : ALL_BINARY_MODES) {
            _parseAll(f, mode, _validDoc("fiel" + tag++));
        }
        for (int bytesPerRead : ASYNC_BYTES_PER_READ) {
            _parseAllAsync(f, bytesPerRead, _validDoc("fiel" + tag++));
        }
    }

    // ByteQuadsCanonicalizer: same, but directly against the symbol table
    @Test
    void failedByteSymbolTableNotMergedDirect() throws Exception
    {
        final ByteQuadsCanonicalizer root = ByteQuadsCanonicalizerTest.seededRoot(SEED);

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

    // [core#1936]: ByteQuadsCanonicalizer: table with spill-over area mostly (but not
    // completely) full must not be merged either: later documents would fail when
    // adding more names that end up in spill-over
    @Test
    void mostlySpilledByteSymbolTableNotMerged() throws Exception
    {
        final MyJsonFactory f = new MyJsonFactory();
        final List<String> names = _sameBucketNames(f.byteSymbolSeed(), SHORT_PREFIX);
        final byte[] doc1 = _doc(names.subList(0, 400));
        final byte[] doc2 = _doc(names.subList(400, names.size()));

        for (int mode : ALL_BINARY_MODES) {
            _parseAll(f, mode, doc1);
            assertEquals(0, f.byteSymbolCount());
            _parseAll(f, mode, doc2);
            assertEquals(0, f.byteSymbolCount());
        }
        for (int bytesPerRead : ASYNC_BYTES_PER_READ) {
            _parseAllAsync(f, bytesPerRead, doc1);
            assertEquals(0, f.byteSymbolCount());
            _parseAllAsync(f, bytesPerRead, doc2);
            assertEquals(0, f.byteSymbolCount());
        }
        _parseAll(f, MODE_INPUT_STREAM, _validDoc("field"));
        assertEquals(3000, f.byteSymbolCount());
    }

    // [core#1936]: ByteQuadsCanonicalizer: table with over half of spill-over area
    // in use is not merged; one with less is
    @Test
    void mostlySpilledByteSymbolTableNotMergedDirect() throws Exception
    {
        final List<String> names = _sameBucketNames(SEED, SHORT_PREFIX);
        final ByteQuadsCanonicalizer root = ByteQuadsCanonicalizerTest.seededRoot(SEED);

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
            final MyJsonFactory f = new MyJsonFactory();
            for (String prefix : PREFIXES) {
                byte[] doc = _doc(charCollidingNames(f.charSymbolSeed(), prefix, 512));
                assertThrows(StreamConstraintsException.class, () -> _parseAll(f, mode, doc));
            }
            _parseAll(f, mode, _validDoc("field"));
        }
    }

    // CharsToNameCanonicalizer: nor should table with overflowed (but not failed)
    // collision chain be merged
    @Test
    void overflowedCharSymbolTableNotMerged() throws Exception
    {
        for (int mode : ALL_TEXT_MODES) {
            final MyJsonFactory f = new MyJsonFactory();
            _parseAll(f, mode, _doc(charCollidingNames(f.charSymbolSeed(),
                    PREFIXES[0], ONE_OVERFLOW_NAME_COUNT)));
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
            final MyJsonFactory f = new MyJsonFactory();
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
            final MyJsonFactory f = new MyJsonFactory();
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
        try (AsyncReaderWrapper r = AsyncTestBase.asyncForBytes(f, bytesPerRead, doc, 0)) {
            while (r.nextToken() != null) { }
        }
    }

    private final static char[] NAME_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    // Names (of 2 or 4 quads: 4- or 12-byte prefix, 4-char suffix) that share low bits of hash
    // for given seed, and so end up in the same primary bucket, eventually filling
    // the spill-over area.
    // 10-Dec-2026, tatu: Quads built directly (and Strings only for matches) for
    //   faster test runs, as ~2000 candidates are needed per match
    private List<String> _sameBucketNames(int seed, String prefix)
    {
        final ByteQuadsCanonicalizer hasher = ByteQuadsCanonicalizerTest.seededRoot(seed);
        final int mask = 0x7FF; // same bucket for tables of up to 2048 slots
        final int prefixQuads = prefix.length() / 4;
        final int[] q = Arrays.copyOf(calcQuads(prefix), prefixQuads + 1);
        final char[] suffix = new char[4];
        List<String> result = new ArrayList<>();
        for (int i = 0; result.size() < 700; ++i) {
            int last = 0;
            for (int j = 0; j < 4; ++j) {
                suffix[j] = NAME_CHARS[(i >> (18 - 6 * j)) & 0x3F];
                last = (last << 8) | suffix[j];
            }
            q[prefixQuads] = last;
            int hash = (q.length == 2) ? hasher.calcHash(q[0], q[1])
                    : hasher.calcHash(q, q.length);
            if ((hash & mask) == 0) {
                result.add(prefix + new String(suffix));
            }
        }
        return result;
    }

    // Names (prefix, 4-char suffix) that end up in the same slot of char-based
    // symbol table for given seed, and so in the same collision chain
    // 25-Dec-2026, pjfanning: [core#1937] used to be sequences of "Ab" and "BA", which
    //   hashed the same regardless of seed
    static List<String> charCollidingNames(int seed, String prefix, int count)
    {
        final CharsToNameCanonicalizer hasher =
                CharsToNameCanonicalizer.createRoot(new JsonFactory(), seed);
        final int mask = 0xFFF; // same slot for tables of up to 4096 slots
        final char[] name = (prefix + "____").toCharArray();
        final int suffixStart = prefix.length();
        List<String> result = new ArrayList<>();
        for (int i = 0; result.size() < count; ++i) {
            for (int j = 0; j < 4; ++j) {
                name[suffixStart + j] = NAME_CHARS[(i >> (18 - 6 * j)) & 0x3F];
            }
            // same shuffling as `CharsToNameCanonicalizer._hashToIndex()`
            int hash = hasher.calcHash(name, 0, name.length);
            hash += (hash >>> 15);
            hash ^= (hash << 7);
            hash += (hash >>> 3);
            if ((hash & mask) == 0) {
                result.add(new String(name));
            }
        }
        return result;
    }

    private byte[] _validDoc(String namePrefix)
    {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 3000; ++i) {
            names.add(namePrefix + i);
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

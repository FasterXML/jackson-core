package com.fasterxml.jackson.core.sym;

import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.json.ReaderBasedJsonParser;
import com.fasterxml.jackson.core.json.UTF8StreamJsonParser;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for verifying that {@link JsonParser} instances properly
 * merge back symbols to the root symbol table
 */
@SuppressWarnings("serial")
class SymbolTableMergingTest
        extends com.fasterxml.jackson.core.JUnit5TestBase
{
    /**
     * To peek into state of "root" symbol tables (parent of all symbol
     * tables for parsers constructed by this factory) we need to
     * add some methods.
     */
    final static class MyJsonFactory extends JsonFactory
    {
        public int byteSymbolCount() { return _byteSymbolCanonicalizer.size(); }
        public int charSymbolCount() { return _rootCharSymbols.size(); }
    }

    final static String JSON = "{ \"a\" : 3, \"aaa\" : 4, \"_a\" : 0 }";

    private final static int HUGE_NAME_LEN = 40_000;

    @Test
    void byteSymbolsWithClose() throws Exception
    {
        _testWithClose(true);
    }

    @Test
    void byteSymbolsWithEOF() throws Exception
    {
        MyJsonFactory f = new MyJsonFactory();
        JsonParser jp = _getParser(f, JSON, true);
        while (jp.nextToken() != null) {
            // shouldn't update before hitting end
            assertEquals(0, f.byteSymbolCount());
        }
        // but now should have it after hitting EOF
        assertEquals(3, f.byteSymbolCount());
        jp.close();
        assertEquals(3, f.byteSymbolCount());
    }

    @Test
    void hashCalc() throws Exception
    {
        CharsToNameCanonicalizer sym = CharsToNameCanonicalizer.createRoot(new JsonFactory());
        char[] str1 = "foo".toCharArray();
        char[] str2 = " foo ".toCharArray();

        assertEquals(sym.calcHash(str1, 0, 3), sym.calcHash(str2, 1, 3));
    }

    @Test
    void charSymbolsWithClose() throws Exception
    {
        _testWithClose(false);
    }

    @Test
    void charSymbolsWithEOF() throws Exception
    {
        MyJsonFactory f = new MyJsonFactory();
        JsonParser jp = _getParser(f, JSON, false);
        while (jp.nextToken() != null) {
            // shouldn't update before hitting end
            assertEquals(0, f.charSymbolCount());
        }
        // but now should have it
        assertEquals(3, f.charSymbolCount());
        jp.close();
        assertEquals(3, f.charSymbolCount());
    }

    // Root table must be limited by both number and total length of names
    @Test
    void byteSymbolsWithHugeNames() throws Exception
    {
        _testWithTooBigTable(true,
                (ByteQuadsCanonicalizer.MAX_HASH_AREA_FOR_REUSE << 2) / HUGE_NAME_LEN, HUGE_NAME_LEN);
    }

    @Test
    void charSymbolsWithHugeNames() throws Exception
    {
        _testWithTooBigTable(false,
                CharsToNameCanonicalizer.MAX_NAME_CHARS_FOR_REUSE / HUGE_NAME_LEN, HUGE_NAME_LEN);
    }

    @Test
    void byteSymbolsWithTooManyNames() throws Exception
    {
        _testWithTooBigTable(true, ByteQuadsCanonicalizer.MAX_ENTRIES_FOR_REUSE, 20);
    }

    @Test
    void charSymbolsWithTooManyNames() throws Exception
    {
        _testWithTooBigTable(false, CharsToNameCanonicalizer.MAX_ENTRIES_FOR_REUSE, 20);
    }

    // ... but limits should not affect documents with names of reasonable length
    // (number of names just below `MAX_ENTRIES_FOR_REUSE`)
    @Test
    void byteSymbolsWithManyNames() throws Exception
    {
        _testWithManyNames(true, 59, 100);
    }

    @Test
    void charSymbolsWithManyNames() throws Exception
    {
        _testWithManyNames(false, 119, 80);
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _testWithClose(boolean useBytes) throws IOException
    {
        MyJsonFactory f = new MyJsonFactory();
        JsonParser jp = _getParser(f, JSON, useBytes);
        // Let's check 2 names
        assertToken(JsonToken.START_OBJECT, jp.nextToken());
        assertToken(JsonToken.FIELD_NAME, jp.nextToken());
        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
        assertToken(JsonToken.FIELD_NAME, jp.nextToken());

        // shouldn't update before close or EOF:
        assertEquals(0, _symbolCount(f, useBytes));
        jp.close();
        // but should after close
        assertEquals(2, _symbolCount(f, useBytes));
    }

    private void _testWithTooBigTable(boolean useBytes, int maxCount, int nameLen) throws IOException
    {
        MyJsonFactory f = new MyJsonFactory();

        // Names from other documents retained when a document exceeds the limit
        _parseUniqueNames(f, useBytes, 0, 200, 20);
        assertEquals(200, _symbolCount(f, useBytes));
        _parseUniqueNames(f, useBytes, 1, maxCount + 1, nameLen);
        assertEquals(200, _symbolCount(f, useBytes));

        // Below limit, gets shared
        final int okCount = maxCount * 3 / 4;
        _parseUniqueNames(f, useBytes, 2, okCount, nameLen);
        assertEquals(200 + okCount, _symbolCount(f, useBytes));

        // But if limit exceeded with root table already large, it is cleared
        _parseUniqueNames(f, useBytes, 3, maxCount / 2, nameLen);
        assertEquals(0, _symbolCount(f, useBytes));

        // and short names are still shared afterwards
        _parseUniqueNames(f, useBytes, 4, 200, 20);
        assertEquals(200, _symbolCount(f, useBytes));

        // Document that only exceeds limit with names from others: shared when repeated
        f = new MyJsonFactory();
        _parseUniqueNames(f, useBytes, 0, maxCount * 2 / 5, nameLen);
        final int docCount = maxCount * 7 / 10;
        _parseUniqueNames(f, useBytes, 1, docCount, nameLen);
        assertEquals(0, _symbolCount(f, useBytes));
        for (int i = 0; i < 2; ++i) {
            _parseUniqueNames(f, useBytes, 1, docCount, nameLen);
            assertEquals(docCount, _symbolCount(f, useBytes));
        }
    }

    private void _testWithManyNames(boolean useBytes, int docCount, int nameLen) throws IOException
    {
        MyJsonFactory f = new MyJsonFactory();
        for (int i = 1; i <= docCount; ++i) {
            _parseUniqueNames(f, useBytes, i, 100, nameLen);
            assertEquals(100 * i, _symbolCount(f, useBytes));
        }
    }

    private int _symbolCount(MyJsonFactory f, boolean useBytes) {
        return useBytes ? f.byteSymbolCount() : f.charSymbolCount();
    }

    private void _parseUniqueNames(MyJsonFactory f, boolean useBytes,
            int docId, int nameCount, int nameLen) throws IOException
    {
        char[] pad = new char[nameLen - 8];
        Arrays.fill(pad, 'x');
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < nameCount; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(String.format("%04d%04d", docId, i)).append(pad).append("\":0");
        }
        String doc = sb.append('}').toString();
        try (JsonParser p = useBytes ? f.createParser(utf8Bytes(doc)) : f.createParser(doc)) {
            while (p.nextToken() != null) { }
        }
    }

    private JsonParser _getParser(MyJsonFactory f, String doc, boolean useBytes) throws IOException
    {
        JsonParser jp;
        if (useBytes) {
            jp = f.createParser(doc.getBytes("UTF-8"));
            assertEquals(UTF8StreamJsonParser.class, jp.getClass());
            assertEquals(0, f.byteSymbolCount());
        } else {
            jp = f.createParser(doc);
            assertEquals(ReaderBasedJsonParser.class, jp.getClass());
            assertEquals(0, f.charSymbolCount());
        }
        return jp;
    }
}

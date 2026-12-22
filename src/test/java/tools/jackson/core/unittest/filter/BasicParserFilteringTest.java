package tools.jackson.core.unittest.filter;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.util.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.JsonTokenId;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.TreeNode;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("resource")
class BasicParserFilteringTest extends JacksonCoreTestBase
{
    static class NameMatchFilter extends TokenFilter
    {
        private final Set<String> _names;

        public NameMatchFilter(String... names) {
            _names = new HashSet<>(Arrays.asList(names));
        }

        @Override
        public TokenFilter includeElement(int index) {
            return this;
        }

        @Override
        public TokenFilter includeProperty(String name) {
            if (_names.contains(name)) {
                return TokenFilter.INCLUDE_ALL;
            }
            return this;
        }

        @Override
        protected boolean _includeScalar() { return false; }
    }

    static class StrictNameMatchFilter extends TokenFilter
    {
        private final Set<String> _names;

        public StrictNameMatchFilter(String... names) {
            _names = new HashSet<>(Arrays.asList(names));
        }

        @Override
        public TokenFilter includeProperty(String name) {
            if (_names.contains(name)) {
                return TokenFilter.INCLUDE_ALL;
            }
            return null;
        }
    }

    static class IndexMatchFilter extends TokenFilter
    {
        private final BitSet _indices;

        public IndexMatchFilter(int... ixs) {
            _indices = new BitSet();
            for (int ix : ixs) {
                _indices.set(ix);
            }
        }

        @Override
        public TokenFilter includeProperty(String name) {
            return this;
        }

        @Override
        public TokenFilter includeElement(int index) {
            if (_indices.get(index)) {
                return TokenFilter.INCLUDE_ALL;
            }
            return null;
        }

        @Override
        protected boolean _includeScalar() { return false; }
    }

    static class NoArraysFilter extends TokenFilter
    {
        @Override
        public TokenFilter filterStartArray() {
            return null;
        }
    }

    static class NoObjectsFilter extends TokenFilter
    {
        @Override
        public TokenFilter filterStartObject() {
            return null;
        }
    }

    static class LoggingFilter extends TokenFilter
    {
        final TokenFilter _parent;
        final ArrayList<String> _log;

        LoggingFilter(final TokenFilter parent) {
            _parent = parent;
            _log = new ArrayList<>();
        }

        LoggingFilter(final TokenFilter parent, final ArrayList<String> log) {
            _parent = parent;
            _log = log;
        }

        TokenFilter rewrap(final TokenFilter filter) {
            if (filter == null) {
                return null;
            } else if (filter == TokenFilter.INCLUDE_ALL) {
                return TokenFilter.INCLUDE_ALL;
            }
            return new LoggingFilter(filter, _log);
        }

        @Override
        public TokenFilter includeElement(final int index) {
            _log.add("includeElement: " + index);
            return rewrap(_parent.includeElement(index));
        }

        @Override
        public TokenFilter includeProperty(final String name) {
            _log.add("includeProperty: " + name);
            return rewrap(_parent.includeProperty(name));
        }

        @Override
        public TokenFilter filterStartObject() {
            _log.add("filterStartObject");
            return rewrap(_parent.filterStartObject());
        }

        @Override
        public TokenFilter filterStartArray() {
            _log.add("filterStartArray");
            return rewrap(_parent.filterStartArray());
        }

        @Override
        public void filterFinishObject() {
            _log.add("filterFinishObject");
            _parent.filterFinishObject();
        }

        @Override
        public void filterFinishArray() {
            _log.add("filterFinishArray");
            _parent.filterFinishArray();
        }

        /**
         * @TODO: remove this method, as it is not needed
        @Override
        protected boolean _includeScalar() {
            _log.add("_includeScalar");
        }
        */
    }

    static final TokenFilter INCLUDE_EMPTY_IF_NOT_FILTERED = new TokenFilter() {
        @Override
        public boolean includeEmptyArray(boolean contentsFiltered) {
            return !contentsFiltered;
        }

        @Override
        public boolean includeEmptyObject(boolean contentsFiltered) {
            return !contentsFiltered;
        }

        @Override
        public boolean _includeScalar() {
            return false;
        }
    };

    static final TokenFilter INCLUDE_EMPTY = new TokenFilter() {
        @Override
        public boolean includeEmptyArray(boolean contentsFiltered) {
            return true;
        }

        @Override
        public boolean includeEmptyObject(boolean contentsFiltered) {
            return true;
        }

        @Override
        public boolean _includeScalar() {
            return false;
        }
    };

    /*
    /**********************************************************
    /* Test methods
    /**********************************************************
     */

    private final static String SIMPLE = a2q(
            "{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':0.25},'b':true}");

    private final static String SIMPLE_INT = a2q(
            "{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4},'b':true}");

    @Test
    void nonFiltering() throws Exception
    {
        assertEquals(SIMPLE, readAndWrite(JSON_FACTORY.createParser(ObjectReadContext.empty(), SIMPLE)));
    }

    @Test
    void singleMatchFilteringWithoutPath() throws Exception
    {
        _assert(SIMPLE, new NameMatchFilter("value"), Inclusion.ONLY_INCLUDE_ALL, false, "3", 1);
    }

    @Test
    void singleMatchFilteringWithPath() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        _assert(SIMPLE_INT, new NameMatchFilter("a"), PATH, false, "{'a':123}", 1);
        _assert(SIMPLE_INT, new NameMatchFilter("value"), PATH, false, "{'ob':{'value':3}}", 1);
        _assert("{'a':123,'ob':{'value0':2,'value':3,'value2':4},'array':[1,2],'b':true}",
                new NameMatchFilter("ob"), PATH, false,
                "{'ob':{'value0':2,'value':3,'value2':4}}", 1);
    }

    @Test
    void notAllowMultipleMatches() throws Exception
    {
        // without path
        _assert("{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4,'value':{'value0':2}},'b':true}",
                new NameMatchFilter("value"), Inclusion.ONLY_INCLUDE_ALL, false, "3", 1);
        _assert("{'a':123,'array':[1,2],'array':[3,4],'ob':{'value0':2,'value':3,'value2':4,'value':{'value0':2}},'value':'val','b':true}",
                new IndexMatchFilter(1), Inclusion.ONLY_INCLUDE_ALL, false, "2", 1);

        // with path
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        _assert("{'a':123,'array':[1,2],'array':[3,4],'ob':{'value':3,'array':[5,6],'value':{'value0':2}},'value':'val','b':true}",
                new IndexMatchFilter(1), PATH, false, "{'array':[2]}", 1);
        _assert("{'a':123,'ob':{'value':3,'array':[1,2],'value':{'value0':2}},'array':[3,4]}",
                new IndexMatchFilter(1), PATH, false, "{'ob':{'array':[2]}}", 1);
        _assert("{'ob':{'value':3,'ob':{'value':2}},'value':'val'}",
                new NameMatchFilter("value"), PATH, false, "{'ob':{'value':3}}", 1);
        _assert("{'a':123,'array':[1,2],'ob':{'value1':1},'ob2':{'ob':{'value2':2}},'value':'val','b':true}",
                new NameMatchFilter("ob"), PATH, false, "{'ob':{'value1':1}}", 1);
    }

    @Test
    void allowMultipleMatches() throws Exception
    {
        final String JSON = "{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4,'value':{'value0':2}},'value':'val','b':true}";
        _assert(JSON, new NameMatchFilter("value"), Inclusion.ONLY_INCLUDE_ALL, true,
                "3 {'value0':2} 'val'", 3);
        _assert(JSON, new NameMatchFilter("value"), Inclusion.INCLUDE_ALL_AND_PATH, true,
                "{'ob':{'value':3,'value':{'value0':2}},'value':'val'}", 3);
        _assert("{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'array':[3,4],'value':{'value0':2}},'value':'val','b':true}",
                new IndexMatchFilter(1), Inclusion.INCLUDE_ALL_AND_PATH, true,
                "{'array':[2],'ob':{'array':[4]}}", 2);
    }

    @Test
    void multipleMatchFilteringWithPath() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        _assert(SIMPLE, new NameMatchFilter("value0", "value2"), PATH, true,
                "{'ob':{'value0':2,'value2':0.25}}", 2);
        _assert("{'a':123,'ob':{'value0':2,'value':3,'value2':4},'b':true}",
                new NameMatchFilter("b", "value"), PATH, true, "{'ob':{'value':3},'b':true}", 2);
        _assert("{'root':{'a0':true,'a':{'value':3},'b':{'value':'foo'}},'b0':false}",
                new NameMatchFilter("value"), PATH, true,
                "{'root':{'a':{'value':3},'b':{'value':'foo'}}}", 2);
    }

    // [core#1651]: buffered START_OBJECT must create Object (not Array) context
    @Test
    void includeNonNullWithNestedObjectContext() throws Exception
    {
        JsonParser p = _filter("{'a':{'b':1}}", new TokenFilter() { },
                Inclusion.INCLUDE_NON_NULL, true);

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertTrue(p.streamReadContext().inObject());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("a", p.currentName());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertTrue(p.streamReadContext().inObject());
        assertEquals("a", p.currentName());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("b", p.currentName());

        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(1, p.getIntValue());

        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertNull(p.nextToken());
    }

    // [core#1651]: buffered START_OBJECT with INCLUDE_ALL filter must replay
    // the enclosing (buffered) Property name
    @Test
    void includeNonNullWithBufferedIncludeAllObject() throws Exception
    {
        _assert("{'a':{'b':1}}", new StrictNameMatchFilter("a"), Inclusion.INCLUDE_NON_NULL, true,
                "{'a':{'b':1}}", -1);
    }

    // INCLUDE_NON_NULL: name of a fully matched property must be returned
    // along with its value, also when an earlier sibling property was excluded
    @Test
    void includeNonNullNameAfterExcludedProperty() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p = new FilteringParserDelegate(createParser(JSON_FACTORY, mode, a2q("{'a':1,'b':2}")),
                    new StrictNameMatchFilter("b"), Inclusion.INCLUDE_NON_NULL, true);
            assertEquals(a2q("{'b':2}"), readAndWrite(p));

            p = new FilteringParserDelegate(createParser(JSON_FACTORY, mode, a2q("{'a':1,'b':2}")),
                    new StrictNameMatchFilter("b"), Inclusion.INCLUDE_NON_NULL, true);
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
            assertEquals("b", p.currentName());
            assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
            assertEquals(2, p.getIntValue());
            assertToken(JsonToken.END_OBJECT, p.nextToken());
            if (mode != MODE_DATA_INPUT) {
                assertNull(p.nextToken());
            }
            p.close();

            p = new FilteringParserDelegate(createParser(JSON_FACTORY, mode,
                    a2q("{'a':{'x':1},'b':'secret','c':3}")),
                    new StrictNameMatchFilter("b", "c"), Inclusion.INCLUDE_NON_NULL, true);
            assertEquals(a2q("{'b':'secret','c':3}"), readAndWrite(p));
        }
    }

    @Test
    void noMatchFiltering() throws Exception
    {
        // as-is, then 3 times in array, then 3 times wrapped in arrays in array
        for (String wrap : new String[] { "%s", "[%1$s,%1$s,%1$s]", "[[%1$s],[%1$s],[%1$s]]" }) {
            final String doc = String.format(wrap, SIMPLE_INT);
            _assert(doc, new NameMatchFilter("invalid"), Inclusion.INCLUDE_NON_NULL, true,
                    String.format(wrap, "{'array':[],'ob':{}}"), 0);
            _assert(doc, new StrictNameMatchFilter("invalid"), Inclusion.INCLUDE_NON_NULL, true,
                    String.format(wrap, "{}"), 0);
        }
    }

    @Test
    void valueOmitsFieldName() throws Exception
    {
        _assert("{'a':123,'array':[1,2]}", new NoArraysFilter(), Inclusion.INCLUDE_NON_NULL, true,
                "{'a':123}", 1);
        _assert("['a',{'value0':3,'b':{'value':4}},123]", new NoObjectsFilter(), Inclusion.INCLUDE_NON_NULL, true,
                "['a',123]", 2);
    }

    @Test
    void indexMatchWithPath() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        _assert(SIMPLE, new IndexMatchFilter(1), PATH, true, "{'array':[2]}", 1);
        _assert(SIMPLE, new IndexMatchFilter(0), PATH, true, "{'array':[1]}", 1);
        _assert(SIMPLE, new IndexMatchFilter(0, 1), PATH, true, "{'array':[1,2]}", 2);
        _assert("{'a':123,'array':[1,2,3,4,5],'b':[1,2,3]}", new IndexMatchFilter(1, 3), PATH, true,
                "{'array':[2,4],'b':[2]}", 3);
    }

    @Test
    void tokensSingleMatchWithPath() throws Exception
    {
        JsonParser p0 = JSON_FACTORY.createParser(ObjectReadContext.empty(), SIMPLE);
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );

        assertFalse(p.hasCurrentToken());
        assertNull(p.currentToken());
        assertEquals(JsonTokenId.ID_NO_TOKEN, p.currentTokenId());
        assertFalse(p.isExpectedStartObjectToken());
        assertFalse(p.isExpectedStartArrayToken());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertEquals(JsonToken.START_OBJECT, p.currentToken());
        assertEquals(JsonTokenId.ID_START_OBJECT, p.currentTokenId());
        assertTrue(p.isExpectedStartObjectToken());
        assertFalse(p.isExpectedStartArrayToken());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals(JsonToken.PROPERTY_NAME, p.currentToken());
        assertTrue(p.hasToken(JsonToken.PROPERTY_NAME));
        assertTrue(p.hasTokenId(JsonTokenId.ID_PROPERTY_NAME));
        assertEquals("ob", p.currentName());

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        assertEquals("ob", p.currentName());

        assertEquals(p0.currentLocation(), p.currentLocation());

        assertToken(JsonToken.PROPERTY_NAME, p.nextToken());
        assertEquals("value", p.currentName());
        assertEquals("value", p.getString());

        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
        assertEquals(JsonToken.VALUE_NUMBER_INT, p.currentToken());
        assertEquals(JsonParser.NumberType.INT, p.getNumberType());
        assertEquals(3, p.getIntValue());
        assertEquals(3, p.getValueAsInt());
        assertEquals(3, p.getValueAsInt(7));
        assertEquals(3L, p.getLongValue());
        assertEquals(3L, p.getValueAsLong());
        assertEquals(3L, p.getValueAsLong(6L));
        assertEquals((double)3, p.getDoubleValue());
        assertEquals((double)3, p.getValueAsDouble());
        assertEquals((double)3, p.getValueAsDouble(0.5));
        assertEquals((short)3, p.getShortValue());
        assertEquals((byte)3, p.getByteValue());
        assertEquals((float)3, p.getFloatValue());
        assertEquals(BigInteger.valueOf(3L), p.getBigIntegerValue());
        assertEquals(Integer.valueOf(3), p.getNumberValue());
        assertTrue(p.getValueAsBoolean());
        assertTrue(p.getValueAsBoolean(false));

        assertEquals("value", p.currentName());

        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(JsonToken.END_OBJECT, p.currentToken());

        assertToken(JsonToken.END_OBJECT, p.nextToken());
        assertEquals(JsonToken.END_OBJECT, p.currentToken());

        p.clearCurrentToken();
        assertNull(p.currentToken());

        p.close();
    }

    @Test
    void skippingForSingleWithPath() throws Exception
    {
        JsonParser p = _filter(SIMPLE, new NameMatchFilter("value"), Inclusion.INCLUDE_ALL_AND_PATH, false);
        assertToken(JsonToken.START_OBJECT, p.nextToken());
        p.skipChildren();
        assertEquals(JsonToken.END_OBJECT, p.currentToken());
        assertNull(p.nextToken());
    }

    @Test
    void includeEmpty() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        final String[][] docs = new String[][] {
            // input, output for INCLUDE_EMPTY_IF_NOT_FILTERED, output for INCLUDE_EMPTY
            { "{'empty_array':[],'filtered_array':[5]}",
                "{'empty_array':[]}", "{'empty_array':[],'filtered_array':[]}" },
            { "{'empty_object':{},'filtered_object':{'foo':5}}",
                "{'empty_object':{}}", "{'empty_object':{},'filtered_object':{}}" },
            { "{'object_with_empty_array':{'foo':[]},'object_with_filtered_array':{'foo':[5]}}",
                "{'object_with_empty_array':{'foo':[]}}",
                "{'object_with_empty_array':{'foo':[]},'object_with_filtered_array':{'foo':[]}}" },
            { "{'array_with_empty_object':[{}],'array_with_filtered_object':[{'foo':5}]}",
                "{'array_with_empty_object':[{}]}",
                "{'array_with_empty_object':[{}],'array_with_filtered_object':[{}]}" },
        };
        for (String[] doc : docs) {
            _assert(doc[0], INCLUDE_EMPTY_IF_NOT_FILTERED, PATH, false, doc[1], -1);
            _assert(doc[0], INCLUDE_EMPTY, PATH, false, doc[2], -1);
        }
        _assert("[5, {'empty_array':[],'filtered_array':[5]}]", INCLUDE_EMPTY_IF_NOT_FILTERED, PATH, false,
                "[{'empty_array':[]}]", -1);
        // exclude last Array inside Array
        _assert("['skipped', [], ['skipped']]", INCLUDE_EMPTY_IF_NOT_FILTERED, PATH, true,
                "[[]]", -1);
    }

    // `nextToken()` must leave `currentToken()` pointing at the token it just
    // returned, also for empty Array/Object replayed from buffered context
    @Test
    void includeEmptyCurrentToken() throws Exception
    {
        final Inclusion ONLY_ALL = Inclusion.ONLY_INCLUDE_ALL;
        final String[] docs = new String[] {
                "{'empty_object':{},'filtered_object':{'foo':5}}",
                "{'empty_array':[],'filtered_array':[5]}",
                "['skipped',[],['skipped']]",
                "[5,{'empty_array':[],'filtered_array':[5]}]",
        };
        for (String doc : docs) {
            FilteringParserDelegate p = _filter(doc, INCLUDE_EMPTY, ONLY_ALL, true);
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                assertSame(t, p.currentToken(), "Doc "+a2q(doc));
            }
            p.close();
        }

        // ... and so the filtered stream stays copyable
        _assert(docs[0], INCLUDE_EMPTY, ONLY_ALL, true, "{} {}", -1);
        _assert(docs[1], INCLUDE_EMPTY, ONLY_ALL, true, "[] []", -1);
        _assert(docs[2], INCLUDE_EMPTY, ONLY_ALL, true, "[] []", -1);
        _assert(docs[3], INCLUDE_EMPTY, ONLY_ALL, true, "[] [] []", -1);
    }

    @Test
    void excludeObjectInArray() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        // at the beginning
        _assert("{'parent':[{'exclude':false},{'include':true}]}", new NameMatchFilter("include"),
                PATH, false, "{'parent':[{'include':true}]}", -1);
        // at the end
        _assert("{'parent':[{'include':true},{'exclude':false}]}", new NameMatchFilter("include"),
                PATH, false, "{'parent':[{'include':true}]}", -1);
        // in the middle
        _assert("{'parent':[{'include-1':1},{'skip':0},{'include-2':2}]}",
                new NameMatchFilter("include-1", "include-2"), PATH, true,
                "{'parent':[{'include-1':1},{'include-2':2}]}", -1);
    }

    @Test
    void callbacksFromFilteringParserDelegate1() throws Exception {
        LoggingFilter loggingFilter = new LoggingFilter(new JsonPointerBasedFilter("/parent"));
        _assert("{'parent':{'child':1}}", loggingFilter, Inclusion.ONLY_INCLUDE_ALL, true,
                "{'child':1}", -1);
        assertEquals(
                Arrays.asList("filterStartObject", "includeProperty: parent", "filterFinishObject"),
                loggingFilter._log);
    }

    // [jackson-core#1616]: `readValueAsTree()` (and other read methods) must drive
    // databind through the delegate's own (filtered) token stream, NOT the raw
    // underlying parser -- otherwise filtering is silently bypassed.
    @Test
    void readValueAsTreeRespectsFiltering() throws Exception
    {
        CountingReadContext ctxt = new CountingReadContext();
        // Raw input is 6 tokens; filtered down to `{'b':2}` it is 4
        JsonParser p0 = JSON_FACTORY.createParser(ctxt, a2q("{'a':1,'b':2}"));
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("b"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );

        p.readValueAsTree();
        assertEquals(4, ctxt.tokenCount,
                "readValueAsTree() must read the filtered token stream, not the raw parser");
        p.close();
    }

    // Helper context whose databind callback drains (and counts) every token of
    // the parser handed to it; mimics how real databind drives the parser.
    static class CountingReadContext extends ObjectReadContext.Base {
        int tokenCount;

        @Override
        public <T extends TreeNode> T readTree(JsonParser p) {
            tokenCount = 0;
            while (p.nextToken() != null) {
                ++tokenCount;
            }
            return null;
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    // Also used by other filtering tests in this package
    static String readAndWrite(JsonParser p) throws IOException
    {
        StringWriter sw = new StringWriter(100);
        JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), sw);
        try {
            while (p.nextToken() != null) {
                g.copyCurrentEvent(p);
            }
        } catch (Exception e) {
            g.flush();
            fail("Unexpected problem during `readAndWrite`. Output so far: '"+sw+"'; problem: "+e);
        }
        p.close();
        g.close();
        return sw.toString();
    }

    private FilteringParserDelegate _filter(String json, TokenFilter filter, Inclusion inclusion,
            boolean multipleMatches)
    {
        return new FilteringParserDelegate(JSON_FACTORY.createParser(ObjectReadContext.empty(), a2q(json)),
                filter, inclusion, multipleMatches);
    }

    // Reads (apostrophe-quoted) `json` through filtering parser, verifies
    // output and, unless `expMatches` is negative, match count
    private void _assert(String json, TokenFilter filter, Inclusion inclusion,
            boolean multipleMatches, String exp, int expMatches) throws IOException
    {
        FilteringParserDelegate p = _filter(json, filter, inclusion, multipleMatches);
        assertEquals(a2q(exp), readAndWrite(p));
        if (expMatches >= 0) {
            assertEquals(expMatches, p.getMatchCount());
        }
    }
}

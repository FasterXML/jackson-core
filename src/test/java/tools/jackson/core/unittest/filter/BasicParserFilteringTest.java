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
import tools.jackson.core.json.JsonFactory;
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

    private final JsonFactory JSON_F = newStreamFactory();

    private final String SIMPLE = """
            {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":0.25},"b":true}""";

    @Test
    void nonFiltering() throws Exception
    {
        JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
        String result = readAndWrite(JSON_F, p);
        assertEquals(SIMPLE, result);
    }

    @Test
    void singleMatchFilteringWithoutPath() throws Exception
    {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
               new NameMatchFilter("value"),
                   Inclusion.ONLY_INCLUDE_ALL,
                   false // multipleMatches
                );
        String result = readAndWrite(JSON_F, p);
        assertEquals("3", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void singleMatchFilteringWithPath1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("a"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"a":123}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void singleMatchFilteringWithPath2() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value":3}}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void singleMatchFilteringWithPath3() throws Exception
    {
        String jsonString = """
                {"a":123,"ob":{"value0":2,"value":3,"value2":4},"array":[1,2],"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("ob"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value0":2,"value":3,"value2":4}}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void notAllowMultipleMatchesWithoutPath1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4,"value":{"value0":2}},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
               new NameMatchFilter("value"),
                   Inclusion.ONLY_INCLUDE_ALL,
                   false // multipleMatches -false
                );
        String result = readAndWrite(JSON_F, p);
        assertEquals("3", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void notAllowMultipleMatchesWithoutPath2() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"array":[3,4],"ob":{"value0":2,"value":3,"value2":4,"value":{"value0":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new IndexMatchFilter(1),
                Inclusion.ONLY_INCLUDE_ALL,
                false // multipleMatches -false
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("2", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void notAllowMultipleMatchesWithPath1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"array":[3,4],"ob":{"value":3,"array":[5,6],"value":{"value0":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new IndexMatchFilter(1),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches -false
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"array":[2]}""", result);
        assertEquals(1, p.getMatchCount());
    }


    @Test
    void notAllowMultipleMatchesWithPath2() throws Exception
    {
        String jsonString = """
                {"a":123,"ob":{"value":3,"array":[1,2],"value":{"value0":2}},"array":[3,4]}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new IndexMatchFilter(1),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches -false
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"array":[2]}}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void notAllowMultipleMatchesWithPath3() throws Exception
    {
        String jsonString = """
                {"ob":{"value":3,"ob":{"value":2}},"value":"val"}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches -false
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value":3}}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void notAllowMultipleMatchesWithPath4() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value1":1},"ob2":{"ob":{"value2":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("ob"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches -false
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value1":1}}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void allowMultipleMatchesWithoutPath() throws Exception
    {
        String jsonString = """
            {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4,
            "value":{"value0":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
               new NameMatchFilter("value"),
                   Inclusion.ONLY_INCLUDE_ALL,
                   true // multipleMatches - true
                );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                3 {"value0":2} "val\"""", result);
        assertEquals(3, p.getMatchCount());
    }

    @Test
    void allowMultipleMatchesWithPath1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4,"value":{"value0":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                true // multipleMatches - true
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value":3,"value":{"value0":2}},"value":"val"}""", result);
        assertEquals(3, p.getMatchCount());
    }

    @Test
    void allowMultipleMatchesWithPath2() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"array":[3,4],"value":{"value0":2}},"value":"val","b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new IndexMatchFilter(1),
                Inclusion.INCLUDE_ALL_AND_PATH,
                true // multipleMatches - true
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"array":[2],"ob":{"array":[4]}}""", result);
        assertEquals(2, p.getMatchCount());
    }

    @Test
    void multipleMatchFilteringWithPath1() throws Exception
    {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value0", "value2"),
                Inclusion.INCLUDE_ALL_AND_PATH, true /* multipleMatches */ );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value0":2,"value2":0.25}}""", result);
        assertEquals(2, p.getMatchCount());

    }

    @Test
    void multipleMatchFilteringWithPath2() throws Exception
    {
        String INPUT = """
                {"a":123,"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), INPUT);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("b", "value"),
                Inclusion.INCLUDE_ALL_AND_PATH, true);

        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value":3},"b":true}""", result);
        assertEquals(2, p.getMatchCount());
    }

    @Test
    void multipleMatchFilteringWithPath3() throws Exception
    {
        final String JSON = """
                {"root":{"a0":true,"a":{"value":3},"b":{"value":"foo"}},"b0":false}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), JSON);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH, true);
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"root":{"a":{"value":3},"b":{"value":"foo"}}}""", result);
        assertEquals(2, p.getMatchCount());
    }

    // [core#1651]: buffered START_OBJECT must create Object (not Array) context
    @Test
    void includeNonNullWithNestedObjectContext() throws Exception
    {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(),
                a2q("{'a':{'b':1}}"));
        JsonParser p = new FilteringParserDelegate(p0,
                new TokenFilter() { },
                Inclusion.INCLUDE_NON_NULL,
                true // multipleMatches
        );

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
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(),
                a2q("{'a':{'b':1}}"));
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
                new StrictNameMatchFilter("a"),
                Inclusion.INCLUDE_NON_NULL, true);
        String result = readAndWrite(JSON_F, p);
        assertEquals(a2q("{'a':{'b':1}}"), result);
    }

    // INCLUDE_NON_NULL: name of a fully matched property must be returned
    // along with its value, also when an earlier sibling property was excluded
    @Test
    void includeNonNullNameAfterExcludedProperty() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p0 = createParser(JSON_F, mode, a2q("{'a':1,'b':2}"));
            FilteringParserDelegate p = new FilteringParserDelegate(p0,
                    new StrictNameMatchFilter("b"),
                    Inclusion.INCLUDE_NON_NULL, true);
            assertEquals(a2q("{'b':2}"), readAndWrite(JSON_F, p));
        }
    }

    @Test
    void includeNonNullNameAfterExcludedPropertyTokens() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p0 = createParser(JSON_F, mode, a2q("{'a':1,'b':2}"));
            JsonParser p = new FilteringParserDelegate(p0,
                    new StrictNameMatchFilter("b"),
                    Inclusion.INCLUDE_NON_NULL, true);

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
        }
    }

    @Test
    void includeNonNullNameAfterExcludedObjectProperty() throws Exception
    {
        for (int mode : ALL_MODES) {
            JsonParser p0 = createParser(JSON_F, mode,
                    a2q("{'a':{'x':1},'b':'secret','c':3}"));
            FilteringParserDelegate p = new FilteringParserDelegate(p0,
                    new StrictNameMatchFilter("b", "c"),
                    Inclusion.INCLUDE_NON_NULL, true);
            assertEquals(a2q("{'b':'secret','c':3}"), readAndWrite(JSON_F, p));
        }
    }

    @Test
    void noMatchFiltering1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new NameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"array":[],"ob":{}}""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void noMatchFiltering2() throws Exception
    {
        String object = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        String jsonString = String.format("[%s,%s,%s]", object, object, object);
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new NameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                [{"array":[],"ob":{}},{"array":[],"ob":{}},{"array":[],"ob":{}}]""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void noMatchFiltering3() throws Exception
    {
        String object = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        String jsonString = String.format("[[%s],[%s],[%s]]", object, object, object);
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new NameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                [[{"array":[],"ob":{}}],[{"array":[],"ob":{}}],[{"array":[],"ob":{}}]]""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void noMatchFiltering4() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new StrictNameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {}""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void noMatchFiltering5() throws Exception
    {
        String object = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        String jsonString = String.format("[%s,%s,%s]", object, object, object);
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new StrictNameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                [{},{},{}]""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void noMatchFiltering6() throws Exception
    {
        String object = """
                {"a":123,"array":[1,2],"ob":{"value0":2,"value":3,"value2":4},"b":true}""";
        String jsonString = String.format("[[%s],[%s],[%s]]", object, object, object);
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new StrictNameMatchFilter("invalid"),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                [[{}],[{}],[{}]]""", result);
        assertEquals(0, p.getMatchCount());
    }

    @Test
    void valueOmitsFieldName1() throws Exception
    {
        String jsonString = """
                {"a":123,"array":[1,2]}""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new NoArraysFilter(),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"a":123}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void valueOmitsFieldName2() throws Exception
    {
        String jsonString = """
                ["a",{"value0":3,"b":{"value":4}},123]""";
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), jsonString);
        FilteringParserDelegate p = new FilteringParserDelegate(p0,
            new NoObjectsFilter(),
            Inclusion.INCLUDE_NON_NULL,
            true // multipleMatches
        );
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                ["a",123]""", result);
        assertEquals(2, p.getMatchCount());
    }

    @Test
    void indexMatchWithPath1() throws Exception
    {
        FilteringParserDelegate p = new FilteringParserDelegate(JSON_F.createParser(ObjectReadContext.empty(), SIMPLE),
                new IndexMatchFilter(1), Inclusion.INCLUDE_ALL_AND_PATH, true);
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"array":[2]}""", result);
        assertEquals(1, p.getMatchCount());

        p = new FilteringParserDelegate(JSON_F.createParser(ObjectReadContext.empty(), SIMPLE),
                new IndexMatchFilter(0), Inclusion.INCLUDE_ALL_AND_PATH, true);
        result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"array":[1]}""", result);
        assertEquals(1, p.getMatchCount());
    }

    @Test
    void indexMatchWithPath2() throws Exception
    {
        FilteringParserDelegate p = new FilteringParserDelegate(JSON_F.createParser(ObjectReadContext.empty(), SIMPLE),
                new IndexMatchFilter(0, 1), Inclusion.INCLUDE_ALL_AND_PATH, true);
        assertEquals("""
                {"array":[1,2]}""", readAndWrite(JSON_F, p));
        assertEquals(2, p.getMatchCount());

        String JSON = """
                {"a":123,"array":[1,2,3,4,5],"b":[1,2,3]}""";
        p = new FilteringParserDelegate(JSON_F.createParser(ObjectReadContext.empty(), JSON),
                new IndexMatchFilter(1, 3), Inclusion.INCLUDE_ALL_AND_PATH, true);
        assertEquals("""
                {"array":[2,4],"b":[2]}""", readAndWrite(JSON_F, p));
        assertEquals(3, p.getMatchCount());
    }

    @Test
    void basicSingleMatchFilteringWithPath() throws Exception
    {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );

// {'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4},'b':true}
        String result = readAndWrite(JSON_F, p);
        assertEquals("""
                {"ob":{"value":3}}""", result);
    }

    @Test
    void tokensSingleMatchWithPath() throws Exception
    {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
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

// {'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4},'b':true}
//      String result = readAndWrite(JSON_F, p);
//      assertEquals("""{"ob":{"value":3}}""", result);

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
//        assertEquals("ob", p.getText());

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
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), SIMPLE);
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter("value"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );

        assertToken(JsonToken.START_OBJECT, p.nextToken());
        p.skipChildren();
        assertEquals(JsonToken.END_OBJECT, p.currentToken());
        assertNull(p.nextToken());
    }

    private String readAndWrite(JsonFactory f, JsonParser p) throws IOException
    {
        StringWriter sw = new StringWriter(100);
        JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), sw);
        //g.disable(StreamWriteFeature.AUTO_CLOSE_CONTENT);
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
            JsonParser p = new FilteringParserDelegate(
                    JSON_F.createParser(ObjectReadContext.empty(), a2q(doc)),
                    INCLUDE_EMPTY, ONLY_ALL, true);
            JsonToken t;
            while ((t = p.nextToken()) != null) {
                assertSame(t, p.currentToken(), "Doc "+a2q(doc));
            }
            p.close();
        }

        // ... and so the filtered stream stays copyable
        final String[] exps = new String[] { "{} {}", "[] []", "[] []", "[] [] []" };
        for (int i = 0; i < docs.length; ++i) {
            JsonParser p = new FilteringParserDelegate(
                    JSON_F.createParser(ObjectReadContext.empty(), a2q(docs[i])),
                    INCLUDE_EMPTY, ONLY_ALL, true);
            assertEquals(a2q(exps[i]), readAndWrite(JSON_F, p));
        }
    }

    @Test
    void includeEmptyArrayIfNotFiltered() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"empty_array":[],"filtered_array":[5]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"empty_array":[]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"empty_array":[],"filtered_array":[5]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"empty_array":[],"filtered_array":[]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyObjectIfNotFiltered() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"empty_object":{},"filtered_object":{"foo":5}}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"empty_object":{}}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyObject() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"empty_object":{},"filtered_object":{"foo":5}}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"empty_object":{},"filtered_object":{}}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyArrayInObjectIfNotFiltered() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"object_with_empty_array":{"foo":[]},"object_with_filtered_array":{"foo":[5]}}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"object_with_empty_array":{"foo":[]}}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyArrayInObject() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"object_with_empty_array":{"foo":[]},"object_with_filtered_array":{"foo":[5]}}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals(
                """
                        {"object_with_empty_array":{"foo":[]},"object_with_filtered_array":{"foo":[]}}""",
                readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyObjectInArrayIfNotFiltered() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"array_with_empty_object":[{}],"array_with_filtered_object":[{"foo":5}]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"array_with_empty_object":[{}]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyObjectInArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"array_with_empty_object":[{}],"array_with_filtered_object":[{"foo":5}]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals(
                """
                        {"array_with_empty_object":[{}],"array_with_filtered_object":[{}]}""",
                readAndWrite(JSON_F, p));
    }

    @Test
    void includeEmptyArrayIfNotFilteredAfterFiltered() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                [5, {"empty_array":[],"filtered_array":[5]}]""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                [{"empty_array":[]}]""", readAndWrite(JSON_F, p));
    }

    @Test
    void excludeObjectAtTheBeginningOfArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"parent":[{"exclude":false},{"include":true}]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter(new String[] { "include" } ),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"parent":[{"include":true}]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void excludeObjectAtTheEndOfArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"parent":[{"include":true},{"exclude":false}]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter(new String[] { "include" } ),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
        );
        assertEquals("""
                {"parent":[{"include":true}]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void excludeObjectInMiddleOfArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"parent":[{"include-1":1},{"skip":0},{"include-2":2}]}""");
        JsonParser p = new FilteringParserDelegate(p0,
                new NameMatchFilter(new String[]{"include-1", "include-2"}),
                Inclusion.INCLUDE_ALL_AND_PATH,
                true // multipleMatches
        );
        assertEquals("""
                {"parent":[{"include-1":1},{"include-2":2}]}""", readAndWrite(JSON_F, p));
    }

    @Test
    void excludeLastArrayInsideArray() throws Exception {
        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                ["skipped", [], ["skipped"]]""");
        JsonParser p = new FilteringParserDelegate(p0,
                INCLUDE_EMPTY_IF_NOT_FILTERED,
                Inclusion.INCLUDE_ALL_AND_PATH,
                true // multipleMatches
        );
        assertEquals("""
                [[]]""", readAndWrite(JSON_F, p));
    }

    @Test
    void callbacksFromFilteringParserDelegate1() throws Exception {
        LoggingFilter loggingFilter = new LoggingFilter(new JsonPointerBasedFilter("/parent"));

        JsonParser p0 = JSON_F.createParser(ObjectReadContext.empty(), """
                {"parent":{"child":1}}""");
        JsonParser p = new FilteringParserDelegate(p0,
                loggingFilter,
                Inclusion.ONLY_INCLUDE_ALL,
                true
        );
        assertEquals("""
                {"child":1}""", readAndWrite(JSON_F, p));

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
        JsonParser p0 = JSON_F.createParser(ctxt, a2q("{'a':1,'b':2}"));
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
}

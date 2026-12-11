package tools.jackson.core.unittest.filter;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Low-level tests for explicit, hand-written tests for generator-side
 * filtering.
 */
@SuppressWarnings("resource")
class BasicGeneratorFilteringTest extends JacksonCoreTestBase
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

    static class NameExcludeFilter extends TokenFilter
    {
        private final Set<String> _names;
        private final boolean _inclArrays;

        public NameExcludeFilter(boolean inclArrays, String... names) {
            _names = new HashSet<>(Arrays.asList(names));
            _inclArrays = inclArrays;
        }

        @Override
        public TokenFilter includeElement(int index) {
            return _inclArrays ? this : null;
        }

        @Override
        public TokenFilter includeProperty(String name) {
            if (_names.contains(name)) {
                return null;
            }
            // but need to pass others provisionally
            return this;
        }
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
    /**********************************************************************
    /* Test methods
    /**********************************************************************
     */

    private final static String SIMPLE = "{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':4},'b':true}";

    @Test
    void nonFiltering() throws Exception
    {
        StringWriter w = new StringWriter();
        writeJsonDoc(JSON_FACTORY, SIMPLE, createGenerator(w));
        assertEquals(a2q(SIMPLE), w.toString());
    }

    @Test
    void singleMatchFiltering() throws Exception
    {
        // 21-Apr-2015, tatu: note that there were plans to actually
        //     allow "immediate parent inclusion" for matches on property
        //    names. This behavior was NOT included in release however, so
        //    (instead of `{"value":3}`):
        _assertFiltered(SIMPLE, new NameMatchFilter("value"), Inclusion.ONLY_INCLUDE_ALL, false,
                "3", -1);

        StringWriter w = new StringWriter();
        NameMatchFilter filter = new NameMatchFilter("value");
        FilteringGeneratorDelegate gen = new FilteringGeneratorDelegate(createGenerator(w),
                filter, Inclusion.INCLUDE_ALL_AND_PATH, false);
        // Hmmh. Should we get access to eventual target?
        assertSame(w, gen.streamWriteOutputTarget());
        assertNotNull(gen.getFilterContext());
        assertSame(filter, gen.getFilter());
        writeJsonDoc(JSON_FACTORY, SIMPLE, gen);
        assertEquals(a2q("{'ob':{'value':3}}"), w.toString());
        assertEquals(1, gen.getMatchCount());

        // with skipped array
        _assertFiltered("{'array':[1,[2,3]],'ob':[{'value':'bar'}],'b':{'foo':[1,'foo']}}",
                new NameMatchFilter("value"), Inclusion.INCLUDE_ALL_AND_PATH, false,
                "{'ob':[{'value':'bar'}]}", 1);
    }

    // Alternative take, using slightly different calls for FIELD_NAME, START_ARRAY
    @Test
    void singleMatchFilteringWithPathAlternate1() throws Exception {
        _testSingleMatchFilteringWithPathAlternate1(false);
        _testSingleMatchFilteringWithPathAlternate1(true);
    }

    private void _testSingleMatchFilteringWithPathAlternate1(boolean exclude) throws Exception
    {
        StringWriter w = new StringWriter();
        TokenFilter tf = exclude
                ? new NameExcludeFilter(true, "value", "a")
                : new NameMatchFilter("value");
        FilteringGeneratorDelegate gen = _filtered(w, tf);

        gen.writeStartObject();
        gen.writeName(new SerializedString("a"));
        gen.writeNumber(123);

        gen.writeName("array");
        gen.writeStartArray(2);
        gen.writeNumber("1");
        gen.writeNumber((short) 2);
        gen.writeEndArray();

        gen.writeName(new SerializedString("ob"));
        gen.writeStartObject();
        gen.writeNumberProperty("value0", 2);
        gen.writeName(new SerializedString("value"));
        gen.writeStartArray(1);
        gen.writeString(new SerializedString("x")); // just to vary generation method
        gen.writeEndArray();
        gen.writeStringProperty("value2", "foo");

        gen.writeEndObject();

        gen.writeBooleanProperty("b", true);

        gen.writeEndObject();
        gen.close();

        if (exclude) {
            assertEquals(a2q("{'array':[1,2],'ob':{'value0':2,'value2':'foo'},'b':true}"), w.toString());
            assertEquals(5, gen.getMatchCount());
        } else {
            assertEquals(a2q("{'ob':{'value':['x']}}"), w.toString());
            assertEquals(1, gen.getMatchCount());
        }
    }

    @Test
    void singleMatchFilteringWithPathRawBinary() throws Exception
    {
        StringWriter w = new StringWriter();
        FilteringGeneratorDelegate gen = new FilteringGeneratorDelegate(createGenerator(w),
                new NameMatchFilter("array"),
                Inclusion.INCLUDE_ALL_AND_PATH,
                false // multipleMatches
                );

        gen.writeStartObject();

        gen.writeName("header");
        gen.writeStartArray();
        gen.writeBinary(new byte[] { 1 });
        gen.writeRawValue(new SerializedString("1"));
        gen.writeRawValue("2");
        gen.writeEndArray();

        gen.writeName("array");

        gen.writeStartArray();
        gen.writeBinary(new byte[] { 1 });
        gen.writeNumber((short) 1);
        gen.writeNumber(2);
        gen.writeNumber((long) 3);
        gen.writeNumber(BigInteger.valueOf(4));
        gen.writeRaw(" ");
        gen.writeNumber(new BigDecimal("5.0"));
        gen.writeRaw(new SerializedString(" /*x*/"));
        gen.writeNumber(6.25f);
        gen.writeNumber(7.5);
        gen.writeEndArray();

        gen.writeArrayPropertyStart("extra");
        gen.writeNumber((short) 1);
        gen.writeNumber(2);
        gen.writeNumber((long) 3);
        gen.writeNumber(BigInteger.valueOf(4));
        gen.writeNumber(new BigDecimal("5.0"));
        gen.writeNumber(6.25f);
        gen.writeNumber(7.5);
        gen.writeEndArray();

        gen.writeEndObject();
        gen.close();

        assertEquals(a2q("{'array':['AQ==',1,2,3,4 ,5.0 /*x*/,6.25,7.5]}"), w.toString());
        assertEquals(1, gen.getMatchCount());
    }

    @Test
    void multipleMatchFilteringWithPath() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        _assertFiltered(SIMPLE, new NameMatchFilter("value0", "value2"), PATH, true,
                "{'ob':{'value0':2,'value2':4}}", 2);
        // also try with alternate filter implementation: first including arrays
        _assertFiltered(SIMPLE, new NameExcludeFilter(true, "ob"), PATH, true,
                "{'a':123,'array':[1,2],'b':true}", -1);
        // then excluding them
        _assertFiltered(SIMPLE, new NameExcludeFilter(false, "ob"), PATH, true,
                "{'a':123,'b':true}", -1);

        _assertFiltered(SIMPLE, new NameMatchFilter("array", "b", "value"), PATH, true,
                "{'array':[1,2],'ob':{'value':3},'b':true}", 3);

        final String JSON = "{'root':{'a0':true,'a':{'value':3},'b':{'value':'abc'}},'b0':false}";
        _assertFiltered(JSON, new NameMatchFilter("value"), PATH, true,
                "{'root':{'a':{'value':3},'b':{'value':'abc'}}}", 2);
        _assertFiltered(JSON, new NameMatchFilter("b0"), PATH, true,
                "{'b0':false}", 1);
    }

    @Test
    void noMatchFiltering() throws Exception
    {
        final String object = "{'root':{'a0':true,'b':{'value':4}},'b0':false}";
        // as-is, then 3 times in array, then 3 times wrapped in arrays in array
        for (String wrap : new String[] { "%s", "[%1$s,%1$s,%1$s]", "[[%1$s],[%1$s],[%1$s]]" }) {
            final String doc = String.format(wrap, object);
            _assertFiltered(doc, new NameMatchFilter("invalid"), Inclusion.INCLUDE_NON_NULL, true,
                    String.format(wrap, "{'root':{'b':{}}}"), 0);
            _assertFiltered(doc, new StrictNameMatchFilter("invalid"), Inclusion.INCLUDE_NON_NULL, true,
                    String.format(wrap, "{}"), 0);
        }
        _assertFiltered("{'root':{'a0':true,'a':{'value':3},'b':{'value':4}},'b0':false}",
                new StrictNameMatchFilter("invalid"), Inclusion.INCLUDE_NON_NULL, true,
                "{}", 0);
    }

    @Test
    void valueOmitsFieldName() throws Exception
    {
        _assertFiltered("{'root':['a'],'b0':false}", new NoArraysFilter(),
                Inclusion.INCLUDE_NON_NULL, true, "{'b0':false}", 1);
        _assertFiltered("['a',{'root':{'b':{'value':4}},'b0':false}]", new NoObjectsFilter(),
                Inclusion.INCLUDE_NON_NULL, true, "['a']", 1);
    }

    @Test
    void indexMatchWithPath() throws Exception
    {
        final Inclusion PATH = Inclusion.INCLUDE_ALL_AND_PATH;
        final String JSON = "{'a':123,'array':[1,2],'ob':{'value0':2,'value':3,'value2':'abc'},'b':true}";
        _assertFiltered(JSON, new IndexMatchFilter(1), PATH, true, "{'array':[2]}", -1);
        _assertFiltered(JSON, new IndexMatchFilter(0), PATH, true, "{'array':[1]}", 1);
        _assertFiltered(SIMPLE, new IndexMatchFilter(0, 1), PATH, true, "{'array':[1,2]}", 2);
        _assertFiltered("{'a':123,'misc':[1,2, null, true, false, 'abc', 123],'ob':null,'b':true}",
                new IndexMatchFilter(1, 3, 5), PATH, true, "{'misc':[2,true,'abc']}", 3);
        _assertFiltered("{'misc':[1,2, null, 0.25, false, 'abc', 11234567890]}",
                new IndexMatchFilter(2, 6), PATH, true, "{'misc':[null,11234567890]}", 2);
        _assertFiltered("{'misc':[1,0.25,11234567890]}",
                new IndexMatchFilter(1), PATH, true, "{'misc':[0.25]}", 1);
    }

    @Test
    void writeStartObjectWithObject() throws Exception
    {
        assertEquals(a2q("{'field1':{},'field2':1.0}"), _write(TokenFilter.INCLUDE_ALL, gen -> {
            gen.writeStartObject(new Object(), 2);
            gen.writeName("field1");
            gen.writeStartObject("val");
            gen.writeEndObject();
            gen.writeName("field2");
            gen.writeNumber(new BigDecimal("1.0"));
            gen.writeEndObject();
        }));
    }

    // [core#580], [core#588]
    @Test
    void rawValueDelegation() throws Exception
    {
        assertEquals("[1,3,/* comment */,42]", _write(TokenFilter.INCLUDE_ALL, gen -> {
            gen.writeStartArray();
            gen.writeRawValue(new char[] { '1'}, 0, 1);
            gen.writeRawValue("123", 2, 1);
            gen.writeRaw(',');
            gen.writeRaw("/* comment");
            gen.writeRaw("... */".toCharArray(), 3, 3);
            gen.writeRaw(" ,42", 1, 3);
            gen.writeEndArray();
        }));
        assertEquals(a2q("{'f1':1,'f2':12.3,'f3':3}"), _write(TokenFilter.INCLUDE_ALL, gen -> {
            gen.writeStartObject();
            gen.writeNumberProperty("f1", 1);
            gen.writeName("f2");
            gen.writeRawValue(new char[]{'1', '2', '.', '3', '-'}, 0, 4);
            gen.writeNumberProperty("f3", 3);
            gen.writeEndObject();
        }));
    }

    @Test
    void includeEmptyArray() throws Exception
    {
        Consumer<JsonGenerator> body = gen -> {
            gen.writeStartObject();
            gen.writeArrayPropertyStart("empty_array");
            gen.writeEndArray();
            gen.writeArrayPropertyStart("filtered_array");
            gen.writeNumber(6);
            gen.writeEndArray();
            gen.writeEndObject();
        };
        assertEquals(a2q("{'empty_array':[]}"), _write(INCLUDE_EMPTY_IF_NOT_FILTERED, body));
        assertEquals(a2q("{'empty_array':[],'filtered_array':[]}"), _write(INCLUDE_EMPTY, body));
    }

    @Test
    void includeEmptyObject() throws Exception
    {
        Consumer<JsonGenerator> body = gen -> {
            gen.writeStartObject();
            gen.writeName("empty_object");
            gen.writeStartObject();
            gen.writeEndObject();
            gen.writeObjectPropertyStart("filtered_object");
            gen.writeNumberProperty("foo", 6);
            gen.writeEndObject();
            gen.writeEndObject();
        };
        assertEquals(a2q("{'empty_object':{}}"), _write(INCLUDE_EMPTY_IF_NOT_FILTERED, body));
        assertEquals(a2q("{'empty_object':{},'filtered_object':{}}"), _write(INCLUDE_EMPTY, body));
    }

    @Test
    void includeEmptyArrayInObject() throws Exception
    {
        Consumer<JsonGenerator> body = gen -> {
            gen.writeStartObject();
            gen.writeObjectPropertyStart("object_with_empty_array");
            gen.writeArrayPropertyStart("foo");
            gen.writeEndArray();
            gen.writeEndObject();
            gen.writeObjectPropertyStart("object_with_filtered_array");
            gen.writeArrayPropertyStart("foo");
            gen.writeNumber(5);
            gen.writeEndArray();
            gen.writeEndObject();
            gen.writeEndObject();
        };
        assertEquals(a2q("{'object_with_empty_array':{'foo':[]}}"),
                _write(INCLUDE_EMPTY_IF_NOT_FILTERED, body));
        assertEquals(a2q("{'object_with_empty_array':{'foo':[]},'object_with_filtered_array':{'foo':[]}}"),
                _write(INCLUDE_EMPTY, body));
    }

    @Test
    void includeEmptyObjectInArray() throws Exception
    {
        Consumer<JsonGenerator> body = gen -> {
            gen.writeStartObject();
            gen.writeArrayPropertyStart("array_with_empty_object");
            gen.writeStartObject();
            gen.writeEndObject();
            gen.writeEndArray();
            gen.writeArrayPropertyStart("array_with_filtered_object");
            gen.writeStartObject();
            gen.writeNumberProperty("foo", 5);
            gen.writeEndObject();
            gen.writeEndArray();
            gen.writeEndObject();
        };
        assertEquals(a2q("{'array_with_empty_object':[{}]}"),
                _write(INCLUDE_EMPTY_IF_NOT_FILTERED, body));
        assertEquals(a2q("{'array_with_empty_object':[{}],'array_with_filtered_object':[{}]}"),
                _write(INCLUDE_EMPTY, body));
    }

    @Test
    void includeEmptyTopLevel() throws Exception
    {
        assertEquals("{}", _write(INCLUDE_EMPTY_IF_NOT_FILTERED, gen -> {
            gen.writeStartObject();
            gen.writeEndObject();
        }));
        assertEquals("[]", _write(INCLUDE_EMPTY_IF_NOT_FILTERED, gen -> {
            gen.writeStartArray();
            gen.writeEndArray();
        }));
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    // Filtering generator with `INCLUDE_ALL_AND_PATH`, multiple matches allowed
    private FilteringGeneratorDelegate _filtered(Writer w, TokenFilter filter) throws IOException {
        return new FilteringGeneratorDelegate(createGenerator(w), filter,
                Inclusion.INCLUDE_ALL_AND_PATH, true);
    }

    private String _write(TokenFilter filter, Consumer<JsonGenerator> body) throws IOException {
        StringWriter w = new StringWriter();
        try (JsonGenerator gen = _filtered(w, filter)) {
            body.accept(gen);
        }
        return w.toString();
    }

    // Copies (apostrophe-quoted) `json` through filtering generator, verifies
    // output and, unless `expMatches` is negative, match count
    private void _assertFiltered(String json, TokenFilter filter, Inclusion inclusion,
            boolean multipleMatches, String exp, int expMatches) throws IOException
    {
        StringWriter w = new StringWriter();
        FilteringGeneratorDelegate gen = new FilteringGeneratorDelegate(createGenerator(w),
                filter, inclusion, multipleMatches);
        writeJsonDoc(JSON_FACTORY, json, gen);
        assertEquals(a2q(exp), w.toString());
        if (expMatches >= 0) {
            assertEquals(expMatches, gen.getMatchCount());
        }
    }
}

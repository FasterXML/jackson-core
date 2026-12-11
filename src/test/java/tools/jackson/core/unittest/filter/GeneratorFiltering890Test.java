package tools.jackson.core.unittest.filter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonPointer;
import tools.jackson.core.filter.FilteringGeneratorDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.filter.TokenFilter.Inclusion;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

// for [core#890]
class GeneratorFiltering890Test
    extends JacksonCoreTestBase
{
    private static final class OrTokenFilter extends TokenFilter {

        private final List<? extends TokenFilter> delegates;

        private OrTokenFilter(final List<? extends TokenFilter> delegates) {
            this.delegates = delegates;
        }

        static OrTokenFilter create(final String... jsonPointers) {
            return new OrTokenFilter(Stream.of(jsonPointers).map(p -> new JsonPointerBasedFilter(JsonPointer.compile(p), true)).collect(Collectors.toList()));
        }

        @Override
        public TokenFilter includeElement(final int index) {
            return executeDelegates(delegate -> delegate.includeElement(index));
        }

        @Override
        public TokenFilter includeProperty(final String name) {
            return executeDelegates(delegate -> delegate.includeProperty(name));
        }

        @Override
        public TokenFilter filterStartArray() {
            return this;
        }

        @Override
        public TokenFilter filterStartObject() {
            return this;
        }

        private TokenFilter executeDelegates(final UnaryOperator<TokenFilter> operator) {
            List<TokenFilter> nextDelegates = null;
            for (final TokenFilter delegate : delegates) {
                final TokenFilter next = operator.apply(delegate);
                if (null == next) {
                    continue;
                }
                if (TokenFilter.INCLUDE_ALL == next) {
                    return TokenFilter.INCLUDE_ALL;
                }

                if (null == nextDelegates) {
                    nextDelegates = new ArrayList<>(delegates.size());
                }
                nextDelegates.add(next);
            }
            return null == nextDelegates ? null : new OrTokenFilter(nextDelegates);
        }
    }

    @Test
    void issue890() throws Exception
    {
        assertEquals(a2q("[{'id':1}]"), _write("/0/id"));
        assertEquals(a2q("[{'id':1,'stuff':[{'name':'first'}]}]"),
                _write("/0/id", "/0/stuff/0/name"));
        // full array
        assertEquals(a2q("[{'id':1,'stuff':[{'name':'first'},{'name':'second'}]},"
                +"{'id':2,'stuff':[{'name':'third'},{'name':'fourth'}]}]"),
                _write("//id", "//stuff//name"));
    }

    private static String _write(String... jsonPointers) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = new FilteringGeneratorDelegate(createGenerator(out),
                OrTokenFilter.create(jsonPointers), Inclusion.INCLUDE_ALL_AND_PATH, true)) {
            g.writeStartArray();
            writeOuterObject(g, 1, "first", "a", "second", "b");
            writeOuterObject(g, 2, "third", "c", "fourth", "d");
            g.writeEndArray();
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static void writeOuterObject(final JsonGenerator g, final int id, final String name1, final String type1, final String name2, final String type2) throws IOException
    {
        g.writeStartObject();
        g.writeName("id");
        g.writeNumber(id);
        g.writeName("stuff");
        g.writeStartArray();
        writeInnerObject(g, name1, type1);
        writeInnerObject(g, name2, type2);
        g.writeEndArray();
        g.writeEndObject();
    }

    private static void writeInnerObject(final JsonGenerator g, final String name, final String type) throws IOException
    {
        g.writeStartObject();
        g.writeName("name");
        g.writeString(name);
        g.writeName("type");
        g.writeString(type);
        g.writeEndObject();
    }
}

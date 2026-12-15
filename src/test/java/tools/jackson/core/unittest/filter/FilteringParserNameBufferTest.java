package tools.jackson.core.unittest.filter;

import java.io.StringWriter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.filter.FilteringParserDelegate;
import tools.jackson.core.filter.JsonPointerBasedFilter;
import tools.jackson.core.filter.TokenFilter;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.async.NonBlockingByteArrayJsonParser;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.JsonParserDelegate;

import static org.junit.jupiter.api.Assertions.*;

class FilteringParserNameBufferTest extends JacksonCoreTestBase
{
    @Test
    void namesAcrossInputModes() throws Exception {
        String[] names = { "", "abcdefgh", "x", "b".repeat(31), "c".repeat(32),
                "d".repeat(33), "id",
                "\uD55C\uAE00\uD83D\uDE00", "quote\"slash\\line\n", "" };
        String doc = document(names);
        for (int mode : ALL_MODES) {
            try (FilteringParserDelegate p = filtered(createParser(mode, doc))) {
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                char[] previous = null;
                for (int i = 0; i < names.length; ++i) {
                    assertTrue(p.nextName(new SerializedString(names[i])));
                    assertFalse(p.hasStringCharacters());
                    char[] buffer = assertName(p, names[i]);
                    if (previous != null && previous.length < names[i].length()) {
                        assertNotSame(previous, buffer, "Insufficient capacity must grow");
                    } else if (previous != null) {
                        assertSame(previous, buffer, "Capacity should be reused");
                    }
                    previous = buffer;
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertEquals("value" + i, new String(p.getStringCharacters(),
                            p.getStringOffset(), p.getStringLength()));
                }
                assertToken(JsonToken.END_OBJECT, p.nextToken());
                assertNull(p.nextToken());
            }
        }
    }

    @Test
    void bufferedPathUsesExposedName() throws Exception {
        String doc = "{\"discard\":0,\"outer\":{\"middle\":{\"leaf\":7,\"skip\":8}}}";
        for (int mode : ALL_MODES) {
            for (boolean multiple : new boolean[] { false, true }) {
                try (FilteringParserDelegate p = new FilteringParserDelegate(
                        createParser(mode, doc), new JsonPointerBasedFilter("/outer/middle/leaf"),
                        TokenFilter.Inclusion.INCLUDE_ALL_AND_PATH, multiple)) {
                    for (String name : new String[] { "outer", "middle", "leaf" }) {
                        assertToken(JsonToken.START_OBJECT, p.nextToken());
                        assertEquals(name, p.nextName());
                        assertFalse(p.hasStringCharacters());
                        assertName(p, name);
                    }
                }
            }
        }
    }

    @Test
    void clearAndSkipDoNotExposeStaleNames() throws Exception {
        String doc = "{\"first\":{\"hidden\":1},\"second\":2}";
        for (int mode : ALL_MODES) {
            try (FilteringParserDelegate p = filtered(createParser(mode, doc))) {
                p.nextToken();
                assertEquals("first", p.nextName());
                assertName(p, "first");
                p.clearCurrentToken();
                assertNull(p.currentToken());
                assertToken(JsonToken.START_OBJECT, p.nextToken());
                p.skipChildren();
                assertEquals("second", p.nextName());
                assertFalse(p.hasStringCharacters());
                assertName(p, "second");
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextValue());
                assertEquals(2, p.getIntValue());
            }
        }
    }

    @Test
    void bufferedEmptyContainersUseExposedNames() throws Exception {
        String doc = a2q("{'first':{},'second':[]}");
        for (int mode : ALL_MODES) {
            try (FilteringParserDelegate p = new FilteringParserDelegate(createParser(mode, doc),
                    BasicParserFilteringTest.INCLUDE_EMPTY, TokenFilter.Inclusion.INCLUDE_ALL_AND_PATH, true)) {
                p.nextToken();
                for (String name : new String[] { "first", "second" }) {
                    assertEquals(name, p.nextName());
                    assertFalse(p.hasStringCharacters());
                    assertName(p, name);
                    p.nextToken();
                    p.skipChildren();
                }
            }
        }
    }

    @Test
    void fullyFedAsyncParser() throws Exception {
        byte[] doc = utf8Bytes(document(new String[] { "first", "\uD55C\uAE00\uD83D\uDE00", "" }));
        NonBlockingByteArrayJsonParser delegate = (NonBlockingByteArrayJsonParser)
                JSON_FACTORY.createNonBlockingByteArrayParser(ObjectReadContext.empty());
        delegate.feedInput(doc, 0, doc.length);
        delegate.endOfInput();
        try (FilteringParserDelegate p = new FilteringParserDelegate(delegate, TokenFilter.INCLUDE_ALL,
                TokenFilter.Inclusion.ONLY_INCLUDE_ALL, true, true)) {
            p.nextToken();
            for (String name : new String[] { "first", "\uD55C\uAE00\uD83D\uDE00", "" }) {
                assertEquals(name, p.nextName());
                assertFalse(p.hasStringCharacters());
                assertName(p, name);
                p.nextToken();
            }
            assertToken(JsonToken.END_OBJECT, p.nextToken());
            assertNull(p.nextToken());
        }
    }

    @Test
    void stringAccessIsLazyAndCloseClearsCachedState() throws Exception {
        FilteringParserDelegate p = filtered(createParser(MODE_READER,
                document(new String[] { "name" })));
        try {
            p.nextToken();
            p.nextToken();
            assertEquals("name", p.getString());
            assertFalse(p.hasStringCharacters());
            p.getStringCharacters();
            assertTrue(p.hasStringCharacters());
        } finally {
            p.close();
        }
        assertTrue(p.isClosed());
        // Checks cached state only; the private buffer reference is not observable here.
        assertFalse(p.hasStringCharacters());
    }

    @Test
    void failedCloseClearsCachedState() throws Exception {
        JsonParser delegate = new JsonParserDelegate(createParser(MODE_READER, "{\"name\":0}")) {
            @Override
            public void close() {
                super.close();
                throw new IllegalStateException("Close failure");
            }
        };
        FilteringParserDelegate p = filtered(delegate);
        p.nextToken();
        p.nextToken();
        assertName(p, "name");
        assertThrows(IllegalStateException.class, p::close);
        assertTrue(p.isClosed());
        assertFalse(p.hasStringCharacters());
    }

    private FilteringParserDelegate filtered(JsonParser p) {
        return new FilteringParserDelegate(p, TokenFilter.INCLUDE_ALL,
                TokenFilter.Inclusion.ONLY_INCLUDE_ALL, true);
    }

    private char[] assertName(JsonParser p, String name) {
        assertEquals(name, p.currentName());
        char[] buffer = p.getStringCharacters();
        assertEquals(0, p.getStringOffset());
        assertEquals(name.length(), p.getStringLength());
        assertEquals(name, new String(buffer, p.getStringOffset(), p.getStringLength()));
        assertTrue(p.hasStringCharacters());
        assertSame(buffer, p.getStringCharacters());
        return buffer;
    }

    private String document(String[] names) throws Exception {
        StringWriter out = new StringWriter();
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), out)) {
            g.writeStartObject();
            for (int i = 0; i < names.length; ++i) {
                g.writeName(names[i]);
                g.writeString("value" + i);
            }
            g.writeEndObject();
        }
        return out.toString();
    }
}

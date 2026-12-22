package tools.jackson.core.unittest.json;

import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.exc.StreamWriteException;

import static org.junit.jupiter.api.Assertions.fail;

class GeneratorFailTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    // [core#167]: no error for writing field name twice
    @Test
    void dupFieldNameWrites() throws Exception
    {
        _verifyFailure("Cannot write a property name, expecting a value", g -> {
            g.writeStartObject();
            g.writeName("a");
            g.writeName("b");
        });
    }

    // [core#177]
    // Also: should not try writing JSON String if field name expected
    // (in future maybe take one as alias... but not yet)
    @Test
    void failOnWritingStringNotFieldName() throws Exception
    {
        _verifyFailure("Cannot write a String", g -> {
            g.writeStartObject();
            g.writeString("a");
        });
        _verifyFailure("Cannot write a String", g -> {
            g.writeStartObject();
            g.writeString(new StringReader("a"), -1);
        });
    }

    // for [core#282]
    @Test
    void failOnWritingFieldNameInRoot() throws Exception
    {
        _verifyFailure("Cannot write a property name", g -> g.writeName("a"));
    }

    @Test
    void failOnWritingStringFromReaderWithTooFewCharacters() throws Exception
    {
        final String testStr = "aaaaaaaaa";
        _verifyFailure("Didn't read enough from reader", g -> {
            g.writeStartObject();
            g.writeName("a");
            g.writeString(new StringReader(testStr), testStr.length() + 1);
        });
    }

    @Test
    void failOnWritingStringFromNullReader() throws Exception
    {
        _verifyFailure("null reader", g -> {
            g.writeStartObject();
            g.writeName("a");
            g.writeString(null, -1);
        });
    }

    /*
    /**********************************************************
    /* Internal methods
    /**********************************************************
     */

    // Verify that given writes fail, with both byte- and char-backed generators
    private void _verifyFailure(String expMsg, Consumer<JsonGenerator> writes)
    {
        for (boolean useWriter : new boolean[] { false, true }) {
            ByteArrayOutputStream bout = new ByteArrayOutputStream();
            JsonGenerator gen = useWriter
                    ? JSON_FACTORY.createGenerator(ObjectWriteContext.empty(),
                            new OutputStreamWriter(bout, StandardCharsets.UTF_8))
                    : JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), bout, JsonEncoding.UTF8);
            try {
                writes.accept(gen);
                gen.flush();
                fail("Should not have let "+gen.getClass().getName()+" succeed: output = "+utf8String(bout));
            } catch (StreamWriteException e) {
                verifyException(e, expMsg);
            }
            gen.close();
        }
    }
}

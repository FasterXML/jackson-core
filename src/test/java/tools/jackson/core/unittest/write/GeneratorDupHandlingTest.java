package tools.jackson.core.unittest.write;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.fail;

class GeneratorDupHandlingTest
    extends JacksonCoreTestBase
{
    private final static TokenStreamFactory STRICT_F = JsonFactory.builder()
            .enable(StreamWriteFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    @Test
    void testSimpleDups()
    {
        _testSimpleDups(true);
        _testSimpleDups(false);
    }

    @SuppressWarnings("resource")
    private void _testSimpleDups(boolean useStream)
    {
        // First: fine, when not checking
        _writeSimple0(_generator(JSON_FACTORY, useStream), "a");
        _writeSimple1(_generator(JSON_FACTORY, useStream), "b");

        // but not when checking
        try (JsonGenerator g1 = _generator(STRICT_F, useStream)) {
            _writeSimple0(g1, "a");
            fail("Should have gotten exception");
        } catch (StreamWriteException e) {
            verifyException(e, "duplicate Object property \"a\"");
        }

        try (JsonGenerator g2 = _generator(STRICT_F, useStream)) {
            _writeSimple1(g2, "x");
            fail("Should have gotten exception");
        } catch (StreamWriteException e) {
            verifyException(e, "duplicate Object property \"x\"");
        }
    }

    private JsonGenerator _generator(TokenStreamFactory f, boolean useStream)
    {
        return useStream ?
                f.createGenerator(ObjectWriteContext.empty(), new ByteArrayOutputStream())
                : f.createGenerator(ObjectWriteContext.empty(), new StringWriter());
    }

    private void _writeSimple0(JsonGenerator g, String name)
    {
        g.writeStartObject();
        g.writeNumberProperty(name, 1);
        g.writeNumberProperty(name, 2);
        g.writeEndObject();
        g.close();
    }

    private void _writeSimple1(JsonGenerator g, String name)
    {
        g.writeStartArray();
        g.writeNumber(3);
        g.writeStartObject();
        g.writeNumberProperty("foo", 1);
        g.writeNumberProperty("bar", 1);
        g.writeNumberProperty(name, 1);
        g.writeNumberProperty("bar2", 1);
        g.writeNumberProperty(name, 2);
        g.writeEndObject();
        g.writeEndArray();
        g.close();
    }
}

package tools.jackson.core.unittest.write;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.PrettyPrinter;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.util.Instantiatable;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Shared helpers for generator tests: write content with Writer- and/or
 * OutputStream-backed generators and return output as String.
 */
final class WriteTestHelper
{
    private WriteTestHelper() { }

    static String write(TokenStreamFactory f, boolean useBytes, Consumer<JsonGenerator> body) {
        return write(f, ObjectWriteContext.empty(), useBytes, body);
    }

    static String write(TokenStreamFactory f, ObjectWriteContext ctxt, boolean useBytes,
            Consumer<JsonGenerator> body)
    {
        if (useBytes) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (JsonGenerator g = f.createGenerator(ctxt, bytes)) {
                body.accept(g);
            }
            return bytes.toString(StandardCharsets.UTF_8);
        }
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = f.createGenerator(ctxt, sw)) {
            body.accept(g);
        }
        return sw.toString();
    }

    /**
     * Writes content with both Writer- and OutputStream-backed generators,
     * verifies that outputs are identical and returns the output.
     */
    static String writeBoth(TokenStreamFactory f, Consumer<JsonGenerator> body) {
        return writeBoth(f, ObjectWriteContext.empty(), body);
    }

    static String writeBoth(TokenStreamFactory f, ObjectWriteContext ctxt,
            Consumer<JsonGenerator> body)
    {
        final String fromChars = write(f, ctxt, false, body);
        assertEquals(fromChars, write(f, ctxt, true, body),
                "Output of OutputStream-backed generator differs from Writer-backed one");
        return fromChars;
    }

    /**
     * Context that gives given pretty printer (a new instance for each generator
     * if it is {@link Instantiatable})
     */
    static ObjectWriteContext prettyContext(final PrettyPrinter pp) {
        return new ObjectWriteContext.Base() {
            @SuppressWarnings("unchecked")
            @Override
            public PrettyPrinter getPrettyPrinter() {
                if (pp instanceof Instantiatable) {
                    return ((Instantiatable<PrettyPrinter>) pp).createInstance();
                }
                return pp;
            }
        };
    }
}

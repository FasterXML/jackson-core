package tools.jackson.core.unittest.write;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.io.OutputDecorator;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.*;
import tools.jackson.core.unittest.testutil.ByteOutputStreamForTesting;
import tools.jackson.core.unittest.testutil.StringWriterForTesting;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests that verify aspect of closing a
 * {@link JsonGenerator} instance. This includes both closing
 * of physical resources (target), and logical content
 * (json content tree)
 *<p>
 * Specifically, features
 * {@link StreamWriteFeature#AUTO_CLOSE_TARGET}
 * and
 * {@link StreamWriteFeature#AUTO_CLOSE_CONTENT}
 * are tested.
 */
class GeneratorCloseTest extends JacksonCoreTestBase
{
    @Test
    void isClosed() throws Exception
    {
        for (boolean useBytes : new boolean[] { false, true }) {
            JsonGenerator g = useBytes
                    ? JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new ByteArrayOutputStream(), JsonEncoding.UTF8)
                    : JSON_FACTORY.createGenerator(ObjectWriteContext.empty(), new StringWriter());
            assertFalse(g.isClosed());
            g.writeStartArray();
            g.writeNumber(-1);
            g.writeEndArray();
            assertFalse(g.isClosed());
            g.close();
            assertTrue(g.isClosed());
            g.close();
            assertTrue(g.isClosed());
        }
    }

    /**
     * Checks that target is closed by {@code close()} only if auto-close
     * is enabled (which is the default).
     */
    @SuppressWarnings("resource")
    @Test
    void autoCloseTarget() throws Exception
    {
        // Check the default settings
        assertTrue(JSON_FACTORY.isEnabled(StreamWriteFeature.AUTO_CLOSE_TARGET));

        for (boolean autoClose : new boolean[] { false, true }) {
            JsonFactory f = JSON_FACTORY.rebuild()
                    .configure(StreamWriteFeature.AUTO_CLOSE_TARGET, autoClose)
                    .build();
            assertEquals(autoClose, f.isEnabled(StreamWriteFeature.AUTO_CLOSE_TARGET));

            StringWriterForTesting sw = new StringWriterForTesting();
            JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), sw);
            // shouldn't be closed to begin with...
            assertFalse(sw.isClosed());
            g.writeNumber(39);
            g.close();
            assertEquals(autoClose, sw.isClosed());

            ByteOutputStreamForTesting bytes = new ByteOutputStreamForTesting();
            g = f.createGenerator(ObjectWriteContext.empty(), bytes, JsonEncoding.UTF8);
            assertFalse(bytes.isClosed());
            g.writeNumber(39);
            g.close();
            assertEquals(autoClose, bytes.isClosed());
        }
    }

    @Test
    void autoCloseArraysAndObjects() throws Exception
    {
        // let's verify default setting, first:
        assertTrue(JSON_FACTORY.isEnabled(StreamWriteFeature.AUTO_CLOSE_CONTENT));
        JsonFactory noAutoClose = JsonFactory.builder()
                .disable(StreamWriteFeature.AUTO_CLOSE_CONTENT)
                .build();

        assertEquals("[]", WriteTestHelper.write(JSON_FACTORY, false, g -> g.writeStartArray()));
        assertEquals("{}", WriteTestHelper.write(JSON_FACTORY, false, g -> g.writeStartObject()));
        // and if disabled, shouldn't close
        assertEquals("[", WriteTestHelper.write(noAutoClose, false, g -> g.writeStartArray()));
        assertEquals("{", WriteTestHelper.write(noAutoClose, false, g -> g.writeStartObject()));
    }

    @SuppressWarnings("resource")
    @Test
    void autoFlushOrNot() throws Exception
    {
        assertTrue(JSON_FACTORY.isEnabled(StreamWriteFeature.FLUSH_PASSED_TO_STREAM));
        // then disable and we should not see flushing again...
        for (boolean flush : new boolean[] { true, false }) {
            JsonFactory f = JSON_FACTORY.rebuild()
                    .configure(StreamWriteFeature.FLUSH_PASSED_TO_STREAM, flush)
                    .build();
            final int expFlushes = flush ? 1 : 0;

            // first with a Writer
            StringWriterForTesting sw = new StringWriterForTesting();
            JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), sw);
            g.writeStartArray();
            g.writeEndArray();
            assertEquals(0, sw.flushCount);
            g.flush();
            assertEquals(expFlushes, sw.flushCount);
            g.close();
            assertEquals("[]", sw.toString());

            // and then with OutputStream
            ByteOutputStreamForTesting bytes = new ByteOutputStreamForTesting();
            g = f.createGenerator(ObjectWriteContext.empty(), bytes, JsonEncoding.UTF8);
            g.writeStartArray();
            g.writeEndArray();
            assertEquals(0, bytes.flushCount);
            g.flush();
            assertEquals(expFlushes, bytes.flushCount);
            assertEquals(2, bytes.toByteArray().length);
            g.close();
            assertEquals(2, bytes.toByteArray().length);
        }
    }

    // Content buffered by the encoding Writer Jackson creates for non-UTF-8
    // OutputStream targets must not be lost, even when generator is configured
    // to neither close nor flush the caller-owned stream
    @Test
    void nonUtf8OutputStreamNotLosingContent() throws Exception
    {
        for (JsonEncoding enc : new JsonEncoding[] {
                JsonEncoding.UTF16_BE, JsonEncoding.UTF16_LE,
                JsonEncoding.UTF32_BE, JsonEncoding.UTF32_LE }) {
            for (boolean autoClose : new boolean[] { true, false }) {
                for (boolean flush : new boolean[] { true, false }) {
                    JsonFactory f = JsonFactory.builder()
                            .configure(StreamWriteFeature.AUTO_CLOSE_TARGET, autoClose)
                            .configure(StreamWriteFeature.FLUSH_PASSED_TO_STREAM, flush)
                            .build();
                    ByteOutputStreamForTesting output = new ByteOutputStreamForTesting();
                    JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), output, enc);
                    g.writeStartObject();
                    g.writeNumberProperty("a", 1);
                    g.writeEndObject();
                    g.close();

                    String desc = enc+", autoClose="+autoClose+", flush="+flush;
                    assertEquals(a2q("{'a':1}"),
                            new String(output.toByteArray(), enc.getJavaName()), desc);
                    assertEquals(autoClose, output.isClosed(), desc);
                }
            }
        }
    }

    // Failure to flush pending encoded content on close must not mask earlier
    // failure, and generator must still be marked as closed
    @Test
    void nonUtf8FailingTargetKeepsOriginalFailure() throws Exception
    {
        JsonFactory f = JsonFactory.builder()
                .configure(StreamWriteFeature.AUTO_CLOSE_TARGET, false)
                .configure(StreamWriteFeature.FLUSH_PASSED_TO_STREAM, false)
                .outputDecorator(new FailingWriterDecorator())
                .build();
        JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(),
                new ByteOutputStreamForTesting(), JsonEncoding.UTF16_BE);
        g.writeStartObject();
        g.writeEndObject();

        JacksonException e = assertThrows(JacksonException.class, g::close);
        assertEquals("write failed", e.getCause().getMessage());
        assertEquals(1, e.getSuppressed().length);
        assertEquals("flush failed", e.getSuppressed()[0].getCause().getMessage());
        assertTrue(g.isClosed());
    }

    static class FailingWriterDecorator extends OutputDecorator
    {
        private static final long serialVersionUID = 1L;

        @Override
        public OutputStream decorate(IOContext ctxt, OutputStream out) {
            return out;
        }

        @Override
        public Writer decorate(IOContext ctxt, Writer w) {
            return new FilterWriter(w) {
                @Override
                public void write(int c) throws IOException {
                    throw new IOException("write failed");
                }

                @Override
                public void write(char[] cbuf, int off, int len) throws IOException {
                    throw new IOException("write failed");
                }

                @Override
                public void write(String str, int off, int len) throws IOException {
                    throw new IOException("write failed");
                }

                @Override
                public void flush() throws IOException {
                    throw new IOException("flush failed");
                }
            };
        }
    }
}

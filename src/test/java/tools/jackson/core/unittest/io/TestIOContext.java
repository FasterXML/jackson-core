package tools.jackson.core.unittest.io;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import tools.jackson.core.ErrorReportConfiguration;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.io.ContentReference;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.util.BufferRecycler;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TestIOContext
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    @Test
    void allocations() throws Exception
    {
        IOContext ctxt = new IOContext(StreamReadConstraints.defaults(),
                StreamWriteConstraints.defaults(),
                ErrorReportConfiguration.defaults(),
                new BufferRecycler(),
                ContentReference.rawReference("N/A"), true,
                JsonEncoding.UTF8);

        _verifyAllocRelease(ctxt::allocReadIOBuffer, ctxt::releaseReadIOBuffer, new byte[1]);
        _verifyAllocRelease(ctxt::allocWriteEncodingBuffer, ctxt::releaseWriteEncodingBuffer, new byte[1]);
        _verifyAllocRelease(ctxt::allocTokenBuffer, ctxt::releaseTokenBuffer, new char[1]);
        _verifyAllocRelease(ctxt::allocConcatBuffer, ctxt::releaseConcatBuffer, new char[1]);
        _verifyAllocRelease(() -> ctxt.allocNameCopyBuffer(100), ctxt::releaseNameCopyBuffer, new char[1]);
        ctxt.close();
    }

    private <T> void _verifyAllocRelease(Supplier<T> alloc, Consumer<T> release, T smallerBuffer)
    {
        // First succeeds:
        assertNotNull(alloc.get());
        // second fails
        verifyException(assertThrows(IllegalStateException.class, alloc::get), "second time");
        // Also: can't succeed with different buffer
        verifyException(assertThrows(IllegalArgumentException.class,
                () -> release.accept(smallerBuffer)), "smaller than original");
        // but call with null is a NOP for convenience
        release.accept(null);
    }
}


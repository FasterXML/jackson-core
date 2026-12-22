package tools.jackson.core.json;

import java.io.*;

import tools.jackson.core.*;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;

/**
 * Specialization of {@link UTF8DataInputJsonParser} that tracks the number of
 * bytes read and enforces the
 * {@link tools.jackson.core.StreamReadConstraints#getMaxDocumentLength()} limit.
 *<p>
 * Enforcement is achieved by overriding {@link #readUnsignedByte()}: every
 * call validates number of bytes read so far (tracked by base class), so that
 * limit is enforced on all read paths (not just {@link #nextToken()}) and as soon
 * as it is exceeded.
 *
 * @since 3.2
 */
public class UTF8DataInputWithDocLengthJsonParser
    extends UTF8DataInputJsonParser
{
    /**
     * @deprecated Since 3.4 not used: base class tracks bytes read
     */
    @Deprecated // since 3.4
    protected long _bytesRead;

    public UTF8DataInputWithDocLengthJsonParser(ObjectReadContext readCtxt, IOContext ctxt,
            int stdFeatures, int formatFeatures, DataInput inputData,
            ByteQuadsCanonicalizer sym, int firstByte)
    {
        super(readCtxt, ctxt, stdFeatures, formatFeatures, inputData, sym, firstByte);
    }

    @Override
    protected int readUnsignedByte() throws IOException {
        final int b = super.readUnsignedByte();
        _streamReadConstraints.validateDocumentLength(_inputBytesProcessed);
        return b;
    }
}

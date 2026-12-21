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
 * Byte tracking is achieved by overriding {@link #readUnsignedByte()}: every
 * call increments {@link #_bytesRead} and validates it, so that limit is
 * enforced on all read paths (not just {@link #nextToken()}) and as soon
 * as it is exceeded.
 *
 * @since 3.2
 */
public class UTF8DataInputWithDocLengthJsonParser
    extends UTF8DataInputJsonParser
{
    /**
     * Running total of bytes read from {@link #_inputData}.
     */
    protected long _bytesRead;

    public UTF8DataInputWithDocLengthJsonParser(ObjectReadContext readCtxt, IOContext ctxt,
            int stdFeatures, int formatFeatures, DataInput inputData,
            ByteQuadsCanonicalizer sym, int firstByte)
    {
        super(readCtxt, ctxt, stdFeatures, formatFeatures, inputData, sym, firstByte);
        // Count first byte (read by factory). NOTE: possible UTF-8 BOM (3 bytes),
        // skipped before this constructor, is not tracked.
        _bytesRead = (firstByte < 0) ? 0 : 1;
    }

    @Override
    protected int readUnsignedByte() throws IOException {
        // Count only after successful read (not on EOF); validate on every byte
        // so that no accessor can read past the limit
        final int b = super.readUnsignedByte();
        _streamReadConstraints.validateDocumentLength(++_bytesRead);
        return b;
    }
}

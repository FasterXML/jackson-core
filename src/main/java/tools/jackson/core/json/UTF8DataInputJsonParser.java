package tools.jackson.core.json;

import java.io.*;

import tools.jackson.core.*;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.io.CharTypes;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.util.*;

import static tools.jackson.core.JsonTokenId.*;

/**
 * This is a concrete implementation of {@link JsonParser}, which is
 * based on a {@link java.io.DataInput} as the input source.
 *<p>
 * Due to limitations in look-ahead (basically there's none), as well
 * as overhead of reading content mostly byte-by-byte,
 * there are some
 * minor differences from regular streaming parsing. Specifically:
 *<ul>
 * <li>Input location offsets not being tracked, as offsets would need to
 *   be updated for each read from all over the place. If caller wants
 *   this information, it has to track this with {@link DataInput}.
 *   This also affects column number, so the only location information
 *   available is the row (line) number (but even that is approximate in
 *   case of two-byte linefeeds -- it should work with single CR or LF tho)
 *  </li>
 * <li>No white space validation:
 *    checks are simplified NOT to check for control characters.
 *  </li>
 * </ul>
 */
public class UTF8DataInputJsonParser
    extends JsonParserBase
{
    final static byte BYTE_LF = (byte) '\n';

    // This is the main input-code lookup table, fetched eagerly
    private final static int[] _icUTF8 = CharTypes.getInputCodeUtf8();

    // Latin1 encoding is not supported, but we do use 8-bit subset for
    // pre-processing task, to simplify first pass, keep it fast.
    protected final static int[] _icLatin1 = CharTypes.getInputCodeLatin1();

    /*
    /**********************************************************************
    /* Configuration
    /**********************************************************************
     */

    /**
     * Symbol table that contains Object Property names encountered so far
     */
    protected final ByteQuadsCanonicalizer _symbols;

    /*
    /**********************************************************************
    /* Parsing state
    /**********************************************************************
     */

    /**
     * Temporary buffer used for name parsing.
     */
    protected int[] _quadBuffer = new int[16];

    /**
     * Flag that indicates that the current token has not yet
     * been fully processed, and needs to be finished for
     * some access (or skipped to obtain the next token)
     */
    protected boolean _tokenIncomplete;

    /**
     * Temporary storage for partially parsed name bytes.
     */
    private int _quad1;

    /*
    /**********************************************************************
    /* Current input data
    /**********************************************************************
     */

    protected DataInput _inputData;

    /**
     * Sometimes we need buffering for just a single byte we read but
     * have to "push back"
     */
    protected int _nextByte = -1;

    // Includes bytes consumed during bootstrapping and any buffered lookahead.
    long _inputBytesProcessed;

    /**
     * Row at which current property name starts: needed since value following
     * name is parsed along with it (and {@code _tokenInputRow} refers to value)
     */
    private int _nameStartRow;

    private long _nameStartByteOffset;

    /*
    /**********************************************************************
    /* Life-cycle
    /**********************************************************************
     */

    public UTF8DataInputJsonParser(ObjectReadContext readCtxt, IOContext ctxt,
            int stdFeatures, int formatFeatures, DataInput inputData,
            ByteQuadsCanonicalizer sym,
            int firstByte)
    {
        super(readCtxt, ctxt, stdFeatures, formatFeatures);
        _symbols = sym;
        _inputData = inputData;
        _nextByte = firstByte;
        _inputBytesProcessed = (firstByte < 0) ? 0 : 1;
    }

    /*
    /**********************************************************************
    /* Overrides for life-cycle
    /**********************************************************************
     */

    @Override
    public int releaseBuffered(OutputStream out) {
        return 0;
    }

    @Override
    public Object streamReadInputSource() {
        return _inputData;
    }

    @Override
    public boolean willInternPropertyNames() {
        return _symbols.willInternStrings();
    }

    /*
    /**********************************************************************
    /* Overrides, low-level reading
    /**********************************************************************
     */

    @Override
    protected void _closeInput() { }

    /**
     * Read the next unsigned byte from the input.
     * Subclasses may override to track byte counts for document length enforcement.
     *
     * @since 3.2
     */
    protected int readUnsignedByte() throws IOException {
        int value = _inputData.readUnsignedByte();
        ++_inputBytesProcessed;
        return value;
    }

    /**
     * Method called to release internal buffers owned by the base
     * reader. This may be called along with {@link #_closeInput} (for
     * example, when explicitly closing this reader instance), or
     * separately (if need be).
     */
    @Override
    protected void _releaseBuffers()
    {
        super._releaseBuffers();
        // Merge found symbols, if any:
        _symbols.release();
    }

    /*
    /**********************************************************************
    /* Public API, data access
    /**********************************************************************
     */

    @Override
    public String getString() throws JacksonException
    {
        if (_currToken == JsonToken.VALUE_STRING) {
            if (_tokenIncomplete) {
                _tokenIncomplete = false;
                return _finishAndReturnString(); // only strings can be incomplete
            }
            return _textBuffer.contentsAsString();
        }
        return _getText2(_currToken);
    }

    @Override
    public int getString(Writer writer) throws JacksonException
    {
        JsonToken t = _currToken;
        try {
            if (t == JsonToken.VALUE_STRING) {
                if (_tokenIncomplete) {
                    _tokenIncomplete = false;
                    _finishString(); // only strings can be incomplete
                }
                return _textBuffer.contentsToWriter(writer);
            }
            if (t == JsonToken.PROPERTY_NAME) {
                String n = _streamReadContext.currentName();
                writer.write(n);
                return n.length();
            }
            if (t != null) {
                if (t.isNumeric()) {
                    return _textBuffer.contentsToWriter(writer);
                }
                char[] ch = t.asCharArray();
                writer.write(ch);
                return ch.length;
            }
        } catch (IOException e) {
            throw _wrapIOFailure(e);
        }
        return 0;
    }

    @Override
    public long readString(Writer writer) throws JacksonException
    {
        if (_currToken == JsonToken.VALUE_STRING) {
            try {
                if (_tokenIncomplete) {
                    try {
                        return _streamString(writer);
                    } catch (EOFException e) {
                        return _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
                    }
                }
                long len = _textBuffer.contentsToWriter(writer);
                _textBuffer.resetWithEmpty();
                return len;
            } catch (IOException e) {
                throw _wrapIOFailure(e);
            }
        }
        return getString(writer);
    }

    // // // Let's override default impls for improved performance
    @Override
    public String getValueAsString() throws JacksonException
    {
        if (_currToken == JsonToken.VALUE_STRING) {
            if (_tokenIncomplete) {
                _tokenIncomplete = false;
                return _finishAndReturnString(); // only strings can be incomplete
            }
            return _textBuffer.contentsAsString();
        }
        if (_currToken == JsonToken.PROPERTY_NAME) {
            return currentName();
        }
        return super.getValueAsString(null);
    }

    @Override
    public String getValueAsString(String defValue) throws JacksonException
    {
        if (_currToken == JsonToken.VALUE_STRING) {
            if (_tokenIncomplete) {
                _tokenIncomplete = false;
                return _finishAndReturnString(); // only strings can be incomplete
            }
            return _textBuffer.contentsAsString();
        }
        if (_currToken == JsonToken.PROPERTY_NAME) {
            return currentName();
        }
        return super.getValueAsString(defValue);
    }

    @Override
    public int getValueAsInt() throws JacksonException
    {
        JsonToken t = _currToken;
        if ((t == JsonToken.VALUE_NUMBER_INT) || (t == JsonToken.VALUE_NUMBER_FLOAT)) {
            // inlined 'getIntValue()'
            if ((_numTypesValid & NR_INT) == 0) {
                if (_numTypesValid == NR_UNKNOWN) {
                    return _parseIntValue();
                }
                if ((_numTypesValid & NR_INT) == 0) {
                    convertNumberToInt();
                }
            }
            return _numberInt;
        }
        return super.getValueAsInt(0);
    }

    @Override
    public int getValueAsInt(int defValue) throws JacksonException
    {
        JsonToken t = _currToken;
        if ((t == JsonToken.VALUE_NUMBER_INT) || (t == JsonToken.VALUE_NUMBER_FLOAT)) {
            // inlined 'getIntValue()'
            if ((_numTypesValid & NR_INT) == 0) {
                if (_numTypesValid == NR_UNKNOWN) {
                    return _parseIntValue();
                }
                if ((_numTypesValid & NR_INT) == 0) {
                    convertNumberToInt();
                }
            }
            return _numberInt;
        }
        return super.getValueAsInt(defValue);
    }

    protected final String _getText2(JsonToken t) throws JacksonException
    {
        if (t == null) {
            return null;
        }
        switch (t.id()) {
        case ID_PROPERTY_NAME:
            return _streamReadContext.currentName();

        case ID_STRING:
            // fall through
        case ID_NUMBER_INT:
        case ID_NUMBER_FLOAT:
            return _textBuffer.contentsAsString();
        default:
        	return t.asString();
        }
    }

    @Override
    public char[] getStringCharacters() throws JacksonException
    {
        if (_currToken != null) { // null only before/after document
            switch (_currToken.id()) {

            case ID_PROPERTY_NAME:
                return currentNameInBuffer();
            case ID_STRING:
                if (_tokenIncomplete) {
                    _tokenIncomplete = false;
                    _finishString(); // only strings can be incomplete
                }
                // fall through
            case ID_NUMBER_INT:
            case ID_NUMBER_FLOAT:
                // 23-Nov-2026, ubeddulla: [core#1837] validate `maxStringLength`, same as `getString()`
                return _textBuffer.getTextBufferValidated();

            default:
                return _currToken.asCharArray();
            }
        }
        return null;
    }

    @Override
    public int getStringLength() throws JacksonException
    {
        if (_currToken == JsonToken.VALUE_STRING) {
            if (_tokenIncomplete) {
                _tokenIncomplete = false;
                _finishString(); // only strings can be incomplete
            }
            return _textBuffer.size();
        }
        if (_currToken == JsonToken.PROPERTY_NAME) {
            return _streamReadContext.currentName().length();
        }
        if (_currToken != null) { // null only before/after document
            if (_currToken.isNumeric()) {
                return _textBuffer.size();
            }
            return _currToken.asCharArray().length;
        }
        return 0;
    }

    @Override
    public int getStringOffset() throws JacksonException
    {
        // Most have offset of 0, only some may have other values:
        if (_currToken != null) {
            switch (_currToken.id()) {
            case ID_PROPERTY_NAME:
                return 0;
            case ID_STRING:
                if (_tokenIncomplete) {
                    _tokenIncomplete = false;
                    _finishString(); // only strings can be incomplete
                }
                // fall through
            case ID_NUMBER_INT:
            case ID_NUMBER_FLOAT:
                return _textBuffer.getTextOffset();
            default:
            }
        }
        return 0;
    }

    @Override
    public byte[] getBinaryValue(Base64Variant b64variant) throws JacksonException
    {
        if (_currToken != JsonToken.VALUE_STRING &&
                (_currToken != JsonToken.VALUE_EMBEDDED_OBJECT || _binaryValue == null)) {
            _reportError("Current token ("+_currToken+") not VALUE_STRING or VALUE_EMBEDDED_OBJECT, cannot access as binary");
        }
        /* To ensure that we won't see inconsistent data, better clear up
         * state...
         */
        if (_tokenIncomplete) {
            try {
                _binaryValue = _decodeBase64(b64variant);
            } catch (IllegalArgumentException e) {
                throw _constructReadException("Failed to decode VALUE_STRING as base64 (%s): %s",
                        b64variant, e.getMessage());
            } catch (EOFException e) {
                return _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
            } catch (IOException e) {
                throw _wrapIOFailure(e);
            }
            // Incomplete cleared by `_decodeBase64()` only when reaching end of value;
            // allows for accessing other textual content in error cases
        } else { // may actually require conversion...
            if (_binaryValue == null) {
                @SuppressWarnings("resource")
                ByteArrayBuilder builder = _getByteArrayBuilder();
                _decodeBase64(getString(), builder, b64variant);
                _binaryValue = builder.toByteArray();
            }
        }
        return _binaryValue;
    }

    @Override
    public int readBinaryValue(Base64Variant b64variant, OutputStream out) throws JacksonException
    {
        // if we have already read the token, just use whatever we may have
        if (!_tokenIncomplete || _currToken != JsonToken.VALUE_STRING) {
            byte[] b = getBinaryValue(b64variant);
            try {
                out.write(b);
            } catch (IOException e) {
                throw _wrapIOFailure(e);
            }
            return b.length;
        }
        // otherwise do "real" incremental parsing...
        byte[] buf = _ioContext.allocBase64Buffer();
        try {
            return _readBinary(b64variant, out, buf);
        } catch (EOFException e) {
            return _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
        } catch (IOException e) {
            throw _wrapIOFailure(e);
        } finally {
            _ioContext.releaseBase64Buffer(buf);
        }
    }

    protected int _readBinary(Base64Variant b64variant, OutputStream out,
            byte[] buffer)
        throws IOException
    {
        int outputPtr = 0;
        final int outputEnd = buffer.length - 3;
        int outputCount = 0;

        while (true) {
            // first, we'll skip preceding white space, if any
            int ch;
            do {
                ch = readUnsignedByte();
            } while (ch <= INT_SPACE);
            int bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) { // reached the end, fair and square?
                if (ch == INT_QUOTE) {
                    break;
                }
                bits = _decodeBase64Escape(b64variant, ch, 0);
                if (bits < 0) { // white space to skip
                    continue;
                }
            }

            // enough room? If not, flush
            if (outputPtr > outputEnd) {
                outputCount += outputPtr;
                out.write(buffer, 0, outputPtr);
                outputPtr = 0;
            }

            int decodedData = bits;

            // then second base64 char; can't get padding yet, nor ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) {
                bits = _decodeBase64Escape(b64variant, ch, 1);
            }
            decodedData = (decodedData << 6) | bits;

            // third base64 char; can be padding, but not ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);

            // First branch: can get padding (-> 1 byte)
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    // could also just be 'missing'  padding
                    if (ch == INT_QUOTE) {
                        decodedData >>= 4;
                        buffer[outputPtr++] = (byte) decodedData;
                        if (b64variant.requiresPaddingOnRead()) {
                            _handleBase64MissingPadding(b64variant);
                        }
                        break;
                    }
                    bits = _decodeBase64Escape(b64variant, ch, 2);
                }
                if (bits == Base64Variant.BASE64_VALUE_PADDING) {
                    // Ok, must get padding
                    ch = readUnsignedByte();
                    if (!b64variant.usesPaddingChar(ch)) {
                        if ((ch != INT_BACKSLASH)
                                || _decodeBase64Escape(b64variant, ch, 3) != Base64Variant.BASE64_VALUE_PADDING) {
                            _reportInvalidBase64Char(b64variant, ch, 3, "expected padding character '"+b64variant.getPaddingChar()+"'");
                        }
                    }
                    // Got 12 bits, only need 8, need to shift
                    decodedData >>= 4;
                    buffer[outputPtr++] = (byte) decodedData;
                    continue;
                }
            }
            // Nope, 2 or 3 bytes
            decodedData = (decodedData << 6) | bits;
            // fourth and last base64 char; can be padding, but not ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    // could also just be 'missing'  padding
                    if (ch == INT_QUOTE) {
                        decodedData >>= 2;
                        buffer[outputPtr++] = (byte) (decodedData >> 8);
                        buffer[outputPtr++] = (byte) decodedData;
                        if (b64variant.requiresPaddingOnRead()) {
                            _handleBase64MissingPadding(b64variant);
                        }
                        break;
                    }
                    bits = _decodeBase64Escape(b64variant, ch, 3);
                }
                if (bits == Base64Variant.BASE64_VALUE_PADDING) {
                    /* With padding we only get 2 bytes; but we have
                     * to shift it a bit so it is identical to triplet
                     * case with partial output.
                     * 3 chars gives 3x6 == 18 bits, of which 2 are
                     * dummies, need to discard:
                     */
                    decodedData >>= 2;
                    buffer[outputPtr++] = (byte) (decodedData >> 8);
                    buffer[outputPtr++] = (byte) decodedData;
                    continue;
                }
            }
            // otherwise, our triplet is now complete
            decodedData = (decodedData << 6) | bits;
            buffer[outputPtr++] = (byte) (decodedData >> 16);
            buffer[outputPtr++] = (byte) (decodedData >> 8);
            buffer[outputPtr++] = (byte) decodedData;
        }
        _tokenIncomplete = false;
        if (outputPtr > 0) {
            outputCount += outputPtr;
            out.write(buffer, 0, outputPtr);
        }
        return outputCount;
    }

    /*
    /**********************************************************************
    /* Public API, traversal, basic
    /**********************************************************************
     */

    /**
     * @return Next token from the stream, if any found, or null
     *   to indicate end-of-input
     */
    @Override
    public JsonToken nextToken() throws JacksonException {
        if (_closed) {
            return null;
        }
        // First: Object property names are special -- we will always tokenize
        // (part of) value along with property name to simplify
        // state handling. If so, can and need to use secondary token:
        try {
            if (_currToken == JsonToken.PROPERTY_NAME) {
                return _nextAfterName();
            }
            return _nextToken();
        } catch (IOException e) {
            throw _wrapReadFailure(e);
        }
    }

    private final JsonToken _nextToken() throws IOException
    {
        // But if we didn't already have a name, and (partially?) decode number,
        // need to ensure no numeric information is leaked
        _numTypesValid = NR_UNKNOWN;
        if (_tokenIncomplete) {
            _skipString(); // only strings can be partial
        }
        int i = _skipWS(true);
        if (i < 0) { // end-of-input
            // Close/release things like input source, symbol table and recyclable buffers
            close();
            return _updateTokenToNull();
        }
        // clear any data retained so far
        _binaryValue = null;
        _tokenInputRow = _currInputRow;
        _tokenInputTotal = _inputBytesProcessed - 1;

        // Closing scope?
        if ((i | 0x20) == INT_RCURLY) { // ~ '}]'
            _closeScope(i);
            return _currToken;
        }

        // Nope: do we then expect a comma?
        if (_streamReadContext.expectComma()) {
            if (i != INT_COMMA) {
                _reportUnexpectedChar(i, "was expecting comma to separate "+_streamReadContext.typeDesc()+" entries");
            }
            i = _skipWS(false);
            _tokenInputRow = _currInputRow;
            _tokenInputTotal = _inputBytesProcessed - 1;

            // Was that a trailing comma?
            if (isEnabled(JsonReadFeature.ALLOW_TRAILING_COMMA)) {
                if ((i | 0x20) == INT_RCURLY) { // ~ '}]'
                    _closeScope(i);
                    return _currToken;
                }
            }
        }

        /* And should we now have a name? Always true for
         * Object contexts, since the intermediate 'expect-value'
         * state is never retained.
         */
        if (!_streamReadContext.inObject()) {
            return _nextTokenNotInObject(i);
        }
        // So first parse the property name itself:
        String n = _parseNameOrEOF(i);
        _streamReadContext.setCurrentName(n);
        _updateToken(JsonToken.PROPERTY_NAME);

        i = _skipColon();
        _nameStartRow = _tokenInputRow;
        _nameStartByteOffset = _tokenInputTotal;
        _tokenInputRow = _currInputRow;
        _tokenInputTotal = _inputBytesProcessed - 1;

        // Ok: we must have a value... what is it? Strings are very common, check first:
        if (i == INT_QUOTE) {
            _tokenIncomplete = true;
            _nextToken = JsonToken.VALUE_STRING;
            return _currToken;
        }
        JsonToken t;

        switch (i) {
        case '-':
            t = _parseNegNumber();
            break;
        case '+':
            if (isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
                t = _parsePosNumber();
            } else {
                t = _handleUnexpectedValue(i);
            }
            break;
        case '.': // as per [core#611]
            t = _parseFloatThatStartsWithPeriod(false, false);
            break;
        case '0':
        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            t = _parseUnsignedNumber(i);
            break;
        case 'f':
            _matchToken("false", 1);
             t = JsonToken.VALUE_FALSE;
            break;
        case 'n':
            _matchToken("null", 1);
            t = JsonToken.VALUE_NULL;
            break;
        case 't':
            _matchToken("true", 1);
            t = JsonToken.VALUE_TRUE;
            break;
        case '[':
            t = JsonToken.START_ARRAY;
            break;
        case '{':
            t = JsonToken.START_OBJECT;
            break;

        default:
            t = _handleUnexpectedValue(i);
        }
        _nextToken = t;
        return _currToken;
    }

    private final JsonToken _nextTokenNotInObject(int i) throws IOException
    {
        if (i == INT_QUOTE) {
            _tokenIncomplete = true;
            return _updateToken(JsonToken.VALUE_STRING);
        }
        switch (i) {
        case '[':
            createChildArrayContext(_tokenInputRow, _tokenInputCol);
            return _updateToken(JsonToken.START_ARRAY);
        case '{':
            createChildObjectContext(_tokenInputRow, _tokenInputCol);
            return _updateToken(JsonToken.START_OBJECT);
        case 't':
            _matchToken("true", 1);
            return _updateToken(JsonToken.VALUE_TRUE);
        case 'f':
            _matchToken("false", 1);
            return _updateToken(JsonToken.VALUE_FALSE);
        case 'n':
            _matchToken("null", 1);
            return _updateToken(JsonToken.VALUE_NULL);
        case '-':
            return _updateToken(_parseNegNumber());
        case '+':
            if (isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
                return _updateToken(_parsePosNumber());
            }
            return _updateToken(_handleUnexpectedValue(i));
        case '.': // as per [core#611]
            return _updateToken(_parseFloatThatStartsWithPeriod(false, false));
        case '0':
        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            return _updateToken(_parseUnsignedNumber(i));
        }
        return _updateToken(_handleUnexpectedValue(i));
    }

    private final JsonToken _nextAfterName() throws IOException
    {
        _nameCopied = false; // need to invalidate if it was copied
        JsonToken t = _nextToken;
        _nextToken = null;

        // Also: may need to start new context?
        if (t == JsonToken.START_ARRAY) {
            createChildArrayContext(_tokenInputRow, _tokenInputCol);
        } else if (t == JsonToken.START_OBJECT) {
            createChildObjectContext(_tokenInputRow, _tokenInputCol);
        }
        return _updateToken(t);
    }

    @Override
    public void finishToken() throws JacksonException {
        // No current token if Base64 decoding failed on `maxStringLength`: may be in the
        // middle of value, to be skipped by `nextToken()`
        if (_tokenIncomplete && (_currToken != null)) {
            _tokenIncomplete = false;
            _finishString(); // only strings can be incomplete
        }
    }

    /*
    /**********************************************************************
    /* Public API, traversal, nextXxxValue/nextName
    /**********************************************************************
     */

    // Cannot implement without look-ahead...
//    public boolean nextName(SerializableString str) throws JacksonException

    @Override
    public String nextName() throws JacksonException {
        try {
            return _nextName();
        } catch (IOException e) {
            throw _wrapReadFailure(e);
        }
    }

    private final String _nextName() throws IOException
    {
        // // // Note: this is almost a verbatim copy of nextToken()

        _numTypesValid = NR_UNKNOWN;
        if (_currToken == JsonToken.PROPERTY_NAME) {
            _nextAfterName();
            return null;
        }
        if (_tokenIncomplete) {
            _skipString();
        }
        // 23-Oct-2026, tatu: [core#1795] Same as `nextToken()`: may be at end-of-input
        //   (or RS) between root values
        int i = _skipWS(true);
        if (i < 0) { // end-of-input
            close();
            _updateTokenToNull();
            return null;
        }
        _binaryValue = null;
        _tokenInputRow = _currInputRow;
        _tokenInputTotal = _inputBytesProcessed - 1;

        if ((i | 0x20) == INT_RCURLY) { // ~ '}]'
            _closeScope(i);
            return null;
        }

        // Nope: do we then expect a comma?
        if (_streamReadContext.expectComma()) {
            if (i != INT_COMMA) {
                _reportUnexpectedChar(i, "was expecting comma to separate "+_streamReadContext.typeDesc()+" entries");
            }
            i = _skipWS(false);
            _tokenInputRow = _currInputRow;
            _tokenInputTotal = _inputBytesProcessed - 1;

            // Was that a trailing comma?
            if (isEnabled(JsonReadFeature.ALLOW_TRAILING_COMMA)) {
                if ((i | 0x20) == INT_RCURLY) { // ~ '}]'
                    _closeScope(i);
                    return null;
                }
            }

        }
        if (!_streamReadContext.inObject()) {
            _nextTokenNotInObject(i);
            return null;
        }

        final String nameStr = _parseNameOrEOF(i);
        _streamReadContext.setCurrentName(nameStr);
        _updateToken(JsonToken.PROPERTY_NAME);

        i = _skipColon();
        _nameStartRow = _tokenInputRow;
        _nameStartByteOffset = _tokenInputTotal;
        _tokenInputRow = _currInputRow;
        _tokenInputTotal = _inputBytesProcessed - 1;
        if (i == INT_QUOTE) {
            _tokenIncomplete = true;
            _nextToken = JsonToken.VALUE_STRING;
            return nameStr;
        }
        JsonToken t;
        switch (i) {
        case '-':
            t = _parseNegNumber();
            break;
        case '+':
            if (isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
                t = _parsePosNumber();
            } else {
                t = _handleUnexpectedValue(i);
            }
            break;
        case '.': // as per [core#611]
            t = _parseFloatThatStartsWithPeriod(false, false);
            break;
        case '0':
        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            t = _parseUnsignedNumber(i);
            break;
        case 'f':
            _matchToken("false", 1);
             t = JsonToken.VALUE_FALSE;
            break;
        case 'n':
            _matchToken("null", 1);
            t = JsonToken.VALUE_NULL;
            break;
        case 't':
            _matchToken("true", 1);
            t = JsonToken.VALUE_TRUE;
            break;
        case '[':
            t = JsonToken.START_ARRAY;
            break;
        case '{':
            t = JsonToken.START_OBJECT;
            break;

        default:
            t = _handleUnexpectedValue(i);
        }
        _nextToken = t;
        return nameStr;
    }

    @Override
    public String nextStringValue() throws JacksonException
    {
        // two distinct cases; either got name and we know next type, or 'other'
        if (_currToken == JsonToken.PROPERTY_NAME) { // mostly copied from '_nextAfterName'
            _nameCopied = false;
            JsonToken t = _nextToken;
            _nextToken = null;
            _updateToken(t);
            if (t == JsonToken.VALUE_STRING) {
                if (_tokenIncomplete) {
                    _tokenIncomplete = false;
                    return _finishAndReturnString();
                }
                return _textBuffer.contentsAsString();
            }
            if (t == JsonToken.START_ARRAY) {
                createChildArrayContext(_tokenInputRow, _tokenInputCol);
            } else if (t == JsonToken.START_OBJECT) {
                createChildObjectContext(_tokenInputRow, _tokenInputCol);
            }
            return null;
        }
        return (nextToken() == JsonToken.VALUE_STRING) ? getString() : null;
    }

    @Override
    public int nextIntValue(int defaultValue) throws JacksonException
    {
        // two distinct cases; either got name and we know next type, or 'other'
        if (_currToken == JsonToken.PROPERTY_NAME) { // mostly copied from '_nextAfterName'
            _nameCopied = false;
            JsonToken t = _nextToken;
            _nextToken = null;
            _updateToken(t);
            if (t == JsonToken.VALUE_NUMBER_INT) {
                return getIntValue();
            }
            if (t == JsonToken.START_ARRAY) {
                createChildArrayContext(_tokenInputRow, _tokenInputCol);
            } else if (t == JsonToken.START_OBJECT) {
                createChildObjectContext(_tokenInputRow, _tokenInputCol);
            }
            return defaultValue;
        }
        return (nextToken() == JsonToken.VALUE_NUMBER_INT) ? getIntValue() : defaultValue;
    }

    @Override
    public long nextLongValue(long defaultValue) throws JacksonException
    {
        // two distinct cases; either got name and we know next type, or 'other'
        if (_currToken == JsonToken.PROPERTY_NAME) { // mostly copied from '_nextAfterName'
            _nameCopied = false;
            JsonToken t = _nextToken;
            _nextToken = null;
            _updateToken(t);
            if (t == JsonToken.VALUE_NUMBER_INT) {
                return getLongValue();
            }
            if (t == JsonToken.START_ARRAY) {
                createChildArrayContext(_tokenInputRow, _tokenInputCol);
            } else if (t == JsonToken.START_OBJECT) {
                createChildObjectContext(_tokenInputRow, _tokenInputCol);
            }
            return defaultValue;
        }
        return (nextToken() == JsonToken.VALUE_NUMBER_INT) ? getLongValue() : defaultValue;
    }

    @Override
    public Boolean nextBooleanValue() throws JacksonException
    {
        // two distinct cases; either got name and we know next type, or 'other'
        if (_currToken == JsonToken.PROPERTY_NAME) { // mostly copied from '_nextAfterName'
            _nameCopied = false;
            JsonToken t = _nextToken;
            _nextToken = null;
            _updateToken(t);
            if (t == JsonToken.VALUE_TRUE) {
                return Boolean.TRUE;
            }
            if (t == JsonToken.VALUE_FALSE) {
                return Boolean.FALSE;
            }
            if (t == JsonToken.START_ARRAY) {
                createChildArrayContext(_tokenInputRow, _tokenInputCol);
            } else if (t == JsonToken.START_OBJECT) {
                createChildObjectContext(_tokenInputRow, _tokenInputCol);
            }
            return null;
        }

        JsonToken t = nextToken();
        if (t == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }
        if (t == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }
        return null;
    }

    /*
    /**********************************************************************
    /* Internal methods, number parsing
    /**********************************************************************
     */

    protected final JsonToken _parseFloatThatStartsWithPeriod(final boolean neg,
            final boolean hasSign)
        throws IOException
    {
        // [core#611]: allow optionally leading decimal point
        if (!isEnabled(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)) {
            return _handleUnexpectedValue(INT_PERIOD);
        }
        final char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        int outPtr = 0;
        // [core#784]: Include sign character ('+' or '-') in textual representation
        if (hasSign) {
            outBuf[outPtr++] = neg ? '-' : '+';
        }
        return _parseFloat(outBuf, outPtr, INT_PERIOD, neg, 0);
    }

    /**
     * Initial parsing method for number values. It needs to be able
     * to parse enough input to be able to determine whether the
     * value is to be considered a simple integer value, or a more
     * generic decimal value: latter of which needs to be expressed
     * as a floating point number. The basic rule is that if the number
     * has no fractional or exponential part, it is an integer; otherwise
     * a floating point number.
     *<p>
     * Because much of input has to be processed in any case, no partial
     * parsing is done: all input text will be stored for further
     * processing. However, actual numeric value conversion will be
     * deferred, since it is usually the most complicated and costliest
     * part of processing.
     *
     * @param c The first non-null digit character of the number to parse
     *
     * @return Type of token decoded, usually {@link JsonToken#VALUE_NUMBER_INT}
     *    or {@link JsonToken#VALUE_NUMBER_FLOAT}
     *
     * @throws IOException for low-level I/O
     * @throws StreamReadException for decoding problems
     */
    protected JsonToken _parseUnsignedNumber(int c) throws IOException
    {
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        int outPtr;

        // One special case: if first char is 0, must not be followed by a digit.
        // Gets a bit tricky as we only want to retain 0 if it's the full value
        if (c == INT_0) {
            c = _handleLeadingZeroes();
            if (c <= INT_9 && c >= INT_0) { // skip if followed by digit
                outPtr = 0;
            } else if (c == 'x' || c == 'X') {
                // [core#707] JSON5 hexadecimal literal?
                _checkHexNumbersAllowed(c);
                return _finishHexNumber(false, outBuf, 0, c);
            } else {
                outBuf[0] = '0';
                outPtr = 1;
            }
        } else {
            outBuf[0] = (char) c;
            c = readUnsignedByte();
            outPtr = 1;
        }
        int intLen = outPtr;

        // With this, we have a nice and tight loop:
        while (c <= INT_9 && c >= INT_0) {
            ++intLen;
            if (outPtr >= outBuf.length) {
                _streamReadConstraints.validateIntegerLength(intLen);
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            outBuf[outPtr++] = (char) c;
            c = readUnsignedByte();
        }
        if (c == '.' || (c | 0x20) == INT_e) { // ~ '.eE'
            return _parseFloat(outBuf, outPtr, c, false, intLen);
        }
        _textBuffer.setCurrentLength(outPtr);
        // [core#105]/[core#1557]: verify number is properly terminated/separated
        _nextByte = c;
        _verifyNumberSeparator();
        // And there we have it!
        return resetInt(false, intLen);
    }

    protected final JsonToken _parsePosNumber() throws IOException
    {
        return _parseSignedNumber(false);
    }

    protected final JsonToken _parseNegNumber() throws IOException
    {
        return _parseSignedNumber(true);
    }

    private final JsonToken _parseSignedNumber(boolean negative) throws IOException
    {
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        int outPtr = 0;

        // [core#784]: Include sign character ('+' or '-') in textual representation
        outBuf[outPtr++] = negative ? '-' : '+';
        int c = readUnsignedByte();
        outBuf[outPtr++] = (char) c;
        // Note: must be followed by a digit
        if (c <= INT_0) {
            // One special case: if first char is 0 need to check no leading zeroes
            if (c == INT_0) {
                c = _handleLeadingZeroes();
                // [core#707] JSON5 hexadecimal literal with sign?
                if (c == 'x' || c == 'X') {
                    _checkHexNumbersAllowed(c);
                    // outBuf currently holds [sign, '0']; the helper re-appends
                    // '0' itself, so rewind outPtr to just after the sign.
                    return _finishHexNumber(negative, outBuf, 1, c);
                }
            } else if (c == INT_PERIOD) {
                return _parseFloatThatStartsWithPeriod(negative, true);
            } else {
                return _handleInvalidNumberStart(c, negative, true);
            }
        } else {
            if (c > INT_9) {
                return _handleInvalidNumberStart(c, negative, true);
            }
            c = readUnsignedByte();
        }
        // Ok: we can first just add digit we saw first:
        int intLen = 1;

        // With this, we have a nice and tight loop:
        while (c <= INT_9 && c >= INT_0) {
            ++intLen;
            if (outPtr >= outBuf.length) {
                _streamReadConstraints.validateIntegerLength(intLen);
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            outBuf[outPtr++] = (char) c;
            c = readUnsignedByte();
        }
        if (c == '.' || (c | 0x20) == INT_e) { // ~ '.eE'
            return _parseFloat(outBuf, outPtr, c, negative, intLen);
        }
        _textBuffer.setCurrentLength(outPtr);
        // [core#105]/[core#1557]: verify number is properly terminated/separated
        _nextByte = c;
        _verifyNumberSeparator();
        // And there we have it!
        return resetInt(negative, intLen);
    }

    // [core#707] Finish parsing a JSON5 hexadecimal integer literal. On entry the
    // optional sign (if any) is already in outBuf at indices [0..outPtr-1] and
    // the 'x'/'X' has already been consumed from the underlying DataInput.
    // We append '0' + prefix char + all hex digits.
    //
    // @since 3.2
    private final JsonToken _finishHexNumber(boolean neg, char[] outBuf, int outPtr,
            int prefixChar) throws IOException
    {
        if (outPtr >= outBuf.length) {
            outBuf = _textBuffer.finishCurrentSegment();
            outPtr = 0;
        }
        outBuf[outPtr++] = '0';
        if (outPtr >= outBuf.length) {
            outBuf = _textBuffer.finishCurrentSegment();
            outPtr = 0;
        }
        outBuf[outPtr++] = (char) prefixChar;

        int hexLen = 0;
        int c = readUnsignedByte();
        while (CharTypes.charToHex(c) >= 0) {
            ++hexLen;
            if (outPtr >= outBuf.length) {
                // Validate accumulated length at every segment boundary so that a
                // pathological hex literal (e.g. millions of digits) is rejected
                // early rather than after full buffering.
                _streamReadConstraints.validateIntegerLength(hexLen);
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            outBuf[outPtr++] = (char) c;
            c = readUnsignedByte();
        }
        if (hexLen == 0) {
            return _reportUnexpectedNumberChar(c, _hexPrefixNotFollowedMessage((char) prefixChar));
        }
        _textBuffer.setCurrentLength(outPtr);
        _nextByte = c;
        _verifyNumberSeparator();
        return resetIntHex(neg, hexLen);
    }

    /**
     * Method called when we have seen one zero, and want to ensure
     * it is not followed by another, or, if leading zeroes allowed,
     * skipped redundant ones.
     *
     * @return Character immediately following zeroes
     *
     * @throws JacksonIOException for low-level read issues
     * @throws StreamReadException for decoding problems
     */
    private final int _handleLeadingZeroes() throws IOException
    {
        int ch = readUnsignedByte();
        // if not followed by a number (probably '.'); return zero as is, to be included
        if (ch < INT_0 || ch > INT_9) {
            return ch;
        }
        // we may want to allow leading zeroes them, after all...
        if (!isEnabled(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS)) {
            _reportInvalidNumber("Leading zeroes not allowed");
        }
        // if so, just need to skip either all zeroes (if followed by number); or all but one (if non-number)
        while (ch == INT_0) {
            ch = readUnsignedByte();
        }
        return ch;
    }

    private final JsonToken _parseFloat(char[] outBuf, int outPtr, int c,
            boolean negative, int integerPartLength) throws IOException
    {
        int fractLen = 0;

        // And then see if we get other parts
        if (c == INT_PERIOD) { // yes, fraction
            // May have rather long integral part so need to check there's space:
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            outBuf[outPtr++] = (char) c;

            fract_loop:
            while (true) {
                c = readUnsignedByte();
                if (c < INT_0 || c > INT_9) {
                    break fract_loop;
                }
                ++fractLen;
                if (outPtr >= outBuf.length) {
                    // 07-Sep-2026, tatu: [core#1686] Check length before growing buffer
                    _streamReadConstraints.validateFPLength(integerPartLength + fractLen);
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                outBuf[outPtr++] = (char) c;
            }
            // must be followed by sequence of ints, one minimum
            _verifyFractionDigits(fractLen, integerPartLength, c);
            // [core#679]: no second decimal point
            if ((fractLen > 0) && (c == INT_PERIOD)) {
                _reportUnexpectedNumberChar(c, "Cannot parse number with more than one decimal point");
            }
        }

        int expLen = 0;
        if ((c | 0x20) == INT_e) { // ~ 'eE' exponent?
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            outBuf[outPtr++] = (char) c;
            c = readUnsignedByte();
            // Sign indicator?
            if (c == '-' || c == '+') {
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                outBuf[outPtr++] = (char) c;
                c = readUnsignedByte();
            }
            while (c <= INT_9 && c >= INT_0) {
                ++expLen;
                if (outPtr >= outBuf.length) {
                    _streamReadConstraints.validateFPLength(integerPartLength + fractLen + expLen);
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                outBuf[outPtr++] = (char) c;
                c = readUnsignedByte();
            }
            // must be followed by sequence of ints, one minimum
            if (expLen == 0) {
                _reportUnexpectedNumberChar(c, "Exponent indicator not followed by a digit");
            }
        }

        // Ok; unless we hit end-of-input, need to push last char read back
        // [core#105]/[core#1557]: verify number is properly terminated/separated
        _nextByte = c;
        _verifyNumberSeparator();
        _textBuffer.setCurrentLength(outPtr);

        // And there we have it!
        return resetFloat(negative, integerPartLength, fractLen, expLen);
    }

    /*
     * Method called to ensure that a root-value is followed by a space token.
     * Valid white space is left in {@code _nextByte} for the following
     * white-space skipping to handle (including line counting).
     */
    private final void _verifyRootSpace() throws JacksonException
    {
        int ch = _nextByte;
        switch (ch) {
        case INT_SPACE:
        case INT_TAB:
        case INT_CR:
        case INT_LF:
            return;
        }
        // 05-Dec-2026, tatu: [core#1862] RS is white space (like TAB), if enabled;
        //   left for white-space skipping, same as above
        if (_isAllowedCtrlCharRS(ch)) {
            return;
        }
        if (ch > 0x7F) {
            // 19-Aug-2026, tatu: [core#1664] Decode multi-byte character for better
            //   error message; but if input ends mid-sequence, report lead byte as-is
            //   (content is malformed here regardless of what would follow)
            try {
                ch = _decodeCharForError(ch);
            } catch (EOFException e) {
                ; // fine, fall through to report lead byte
            } catch (IOException e) {
                throw _wrapIOFailure(e);
            }
        }
        _reportMissingRootWS(ch);
    }

    /**
     * Method called to verify that a just-decoded number value is followed by a
     * valid separator or terminator. For root-level values this means white space
     * (as per [core#105], see {@link #_verifyRootSpace}); for non-root values
     * ([core#1557]) the number must be followed by white space, a value separator
     * ({@code ','}), an enclosing-structure end ({@code ']'} or {@code '}'}) or a
     * comment start marker (when comments are enabled). Without this, malformed
     * content such as {@code [ 123true ]} would only fail lazily when accessing the
     * following token.
     *<p>
     * The trailing character is held in {@code _nextByte}; for accepted separators
     * it is left there so the next {@code nextToken()} call can consume it normally.
     */
    private final void _verifyNumberSeparator() throws JacksonException
    {
        if (_streamReadContext.inRoot()) {
            _verifyRootSpace();
            return;
        }
        final int ch = _nextByte;
        switch (ch) {
        case ' ':
        case '\t':
        case '\n':
        case '\r':
        case ',':
        case ']':
        case '}':
            return;
        case '/': // possible Java/C++ style comment
            if (isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS)) {
                return;
            }
            break;
        case '#': // possible YAML/shell style comment
            if (isEnabled(JsonReadFeature.ALLOW_YAML_COMMENTS)) {
                return;
            }
            break;
        }
        // 06-Dec-2026, tatu: [core#1862] RS is white space (like TAB), if enabled
        if (_isAllowedCtrlCharRS(ch)) {
            return;
        }
        if (ch == '/') {
            // 23-Jul-2026, tatu: [core#1557] Still fail here rather than lazily, but
            //   with the more useful message comment-skipping would have given.
            _reportUnrecognizedComment();
        }
        _reportUnexpectedChar(ch,
                "Expected space, comma or closing bracket/brace after numeric value");
    }

    // @since 3.3
    private final void _reportUnrecognizedComment() throws JacksonException {
        _reportUnexpectedChar('/', "maybe a (non-standard) comment? (not recognized as one since Feature 'ALLOW_COMMENTS' not enabled for parser)");
    }

    /*
    /**********************************************************************
    /* Internal methods, secondary parsing
    /**********************************************************************
     */

    // 29-Nov-2026, tatu: [core#1761] Report end-of-input within property name
    //   same as other parsers
    // @since 3.4
    private final String _parseNameOrEOF(int i) throws IOException
    {
        try {
            return _parseName(i);
        } catch (EOFException e) {
            return _reportInvalidEOF(" in property name", JsonToken.PROPERTY_NAME);
        }
    }

    protected final String _parseName(int i) throws IOException
    {
        if (i != INT_QUOTE) {
            return _handleOddName(i);
        }
        // If so, can also unroll loops nicely
        /* 25-Nov-2008, tatu: This may seem weird, but here we do
         *   NOT want to worry about UTF-8 decoding. Rather, we'll
         *   assume that part is ok (if not it will get caught
         *   later on), and just handle quotes and backslashes here.
         */
        final int[] codes = _icLatin1;

        int q = readUnsignedByte();

        if (codes[q] == 0) {
            i = readUnsignedByte();
            if (codes[i] == 0) {
                q = (q << 8) | i;
                i = readUnsignedByte();
                if (codes[i] == 0) {
                    q = (q << 8) | i;
                    i = readUnsignedByte();
                    if (codes[i] == 0) {
                        q = (q << 8) | i;
                        i = readUnsignedByte();
                        if (codes[i] == 0) {
                            _quad1 = q;
                            return _parseMediumName(i);
                        }
                        if (i == INT_QUOTE) { // 4 byte/char case or broken
                            return findName(q, 4);
                        }
                        return parseName(q, i, 4);
                    }
                    if (i == INT_QUOTE) { // 3 byte/char case or broken
                        return findName(q, 3);
                    }
                    return parseName(q, i, 3);
                }
                if (i == INT_QUOTE) { // 2 byte/char case or broken
                    return findName(q, 2);
                }
                return parseName(q, i, 2);
            }
            if (i == INT_QUOTE) { // one byte/char case or broken
                return findName(q, 1);
            }
            return parseName(q, i, 1);
        }
        if (q == INT_QUOTE) { // special case, ""
            return "";
        }
        return parseName(0, q, 0); // quoting or invalid char
    }

    private final String _parseMediumName(int q2) throws IOException
    {
        final int[] codes = _icLatin1;

        // Ok, got 5 name bytes so far
        int i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 5 bytes
                return findName(_quad1, q2, 1);
            }
            return parseName(_quad1, q2, i, 1); // quoting or invalid char
        }
        q2 = (q2 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 6 bytes
                return findName(_quad1, q2, 2);
            }
            return parseName(_quad1, q2, i, 2);
        }
        q2 = (q2 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 7 bytes
                return findName(_quad1, q2, 3);
            }
            return parseName(_quad1, q2, i, 3);
        }
        q2 = (q2 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 8 bytes
                return findName(_quad1, q2, 4);
            }
            return parseName(_quad1, q2, i, 4);
        }
        return _parseMediumName2(i, q2);
    }

    private final String _parseMediumName2(int q3, final int q2) throws IOException
    {
        final int[] codes = _icLatin1;

        // Got 9 name bytes so far
        int i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 9 bytes
                return findName(_quad1, q2, q3, 1);
            }
            return parseName(_quad1, q2, q3, i, 1);
        }
        q3 = (q3 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 10 bytes
                return findName(_quad1, q2, q3, 2);
            }
            return parseName(_quad1, q2, q3, i, 2);
        }
        q3 = (q3 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 11 bytes
                return findName(_quad1, q2, q3, 3);
            }
            return parseName(_quad1, q2, q3, i, 3);
        }
        q3 = (q3 << 8) | i;
        i = readUnsignedByte();
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 12 bytes
                return findName(_quad1, q2, q3, 4);
            }
            return parseName(_quad1, q2, q3, i, 4);
        }
        return _parseLongName(i, q2, q3);
    }

    private final String _parseLongName(int q, final int q2, int q3)
            throws IOException
    {
        _quadBuffer[0] = _quad1;
        _quadBuffer[1] = q2;
        _quadBuffer[2] = q3;

        // As explained above, will ignore UTF-8 encoding at this point
        final int[] codes = _icLatin1;
        int qlen = 3;

        while (true) {
            int i = readUnsignedByte();
            if (codes[i] != 0) {
                if (i == INT_QUOTE) {
                    return findName(_quadBuffer, qlen, q, 1);
                }
                return parseEscapedName(_quadBuffer, qlen, q, i, 1);
            }

            q = (q << 8) | i;
            i = readUnsignedByte();
            if (codes[i] != 0) {
                if (i == INT_QUOTE) {
                    return findName(_quadBuffer, qlen, q, 2);
                }
                return parseEscapedName(_quadBuffer, qlen, q, i, 2);
            }

            q = (q << 8) | i;
            i = readUnsignedByte();
            if (codes[i] != 0) {
                if (i == INT_QUOTE) {
                    return findName(_quadBuffer, qlen, q, 3);
                }
                return parseEscapedName(_quadBuffer, qlen, q, i, 3);
            }

            q = (q << 8) | i;
            i = readUnsignedByte();
            if (codes[i] != 0) {
                if (i == INT_QUOTE) {
                    return findName(_quadBuffer, qlen, q, 4);
                }
                return parseEscapedName(_quadBuffer, qlen, q, i, 4);
            }

            // Nope, no end in sight. Need to grow quad array etc
            if (qlen >= _quadBuffer.length) {
                _quadBuffer = _growNameDecodeBuffer(_quadBuffer, qlen);
            }
            _quadBuffer[qlen++] = q;
            q = i;
        }
    }

    private final String parseName(int q1, int ch, int lastQuadBytes) throws IOException {
        return parseEscapedName(_quadBuffer, 0, q1, ch, lastQuadBytes);
    }

    private final String parseName(int q1, int q2, int ch, int lastQuadBytes) throws IOException {
        _quadBuffer[0] = q1;
        return parseEscapedName(_quadBuffer, 1, q2, ch, lastQuadBytes);
    }

    private final String parseName(int q1, int q2, int q3, int ch, int lastQuadBytes) throws IOException {
        _quadBuffer[0] = q1;
        _quadBuffer[1] = q2;
        return parseEscapedName(_quadBuffer, 2, q3, ch, lastQuadBytes);
    }

    /* Slower parsing method which is generally branched to when
     * an escape sequence is detected (or alternatively for long
     * names, one crossing input buffer boundary).
     * Needs to be able to handle more exceptional cases, gets slower,
     * and hence is offlined to a separate method.
     */
    protected final String parseEscapedName(int[] quads, int qlen, int currQuad, int ch,
            int currQuadBytes) throws IOException
    {
        /* 25-Nov-2008, tatu: This may seem weird, but here we do not want to worry about
         *   UTF-8 decoding yet. Rather, we'll assume that part is ok (if not it will get
         *   caught later on), and just handle quotes and backslashes here.
         */
        final int[] codes = _icLatin1;

        while (true) {
            if (codes[ch] != 0) {
                if (ch == INT_QUOTE) { // we are done
                    break;
                }
                // Unquoted white space?
                if (ch != INT_BACKSLASH) {
                    // As per [JACKSON-208], call can now return:
                    _throwUnquotedSpace(ch, "name");
                } else {
                    // Nope, escape sequence
                    ch = _decodeEscaped();
                }
                // [jackson-core#1541]: Handle JSON-escaped surrogate pairs in field names
                if (ch >= 0xD800 && ch <= 0xDBFF) { // high surrogate
                    // Must be followed by \\uXXXX low surrogate
                    int next = _readSurrogatePairByte();
                    if (next != INT_BACKSLASH) {
                        _reportError("Broken surrogate pair in property name: expected '\\' to start low surrogate, got 0x"
                                + Integer.toHexString(next));
                    }
                    int lo = _decodeEscaped();
                    ch = _decodeSurrogate(ch, lo);
                } else if (ch >= 0xDC00 && ch <= 0xDFFF) { // lone low surrogate
                    _reportUnexpectedLowSurrogate(ch);
                }
                // May need to UTF-8 (re-)encode it, if it's beyond
                // 7-bit ASCII. Gets pretty messy.
                if (ch > 127) {
                    // 09-Oct-2026, tatu: [core#1744] UTF-8 encode all but the last byte here
                    //   (last byte gets output below)
                    int b, shift;
                    if (ch < 0x800) { // 2 bytes
                        b = 0xc0 | (ch >> 6);
                        shift = 0;
                    } else if (ch < 0x10000) { // 3 bytes
                        b = 0xe0 | (ch >> 12);
                        shift = 6;
                    } else { // 4 bytes (supplementary character)
                        b = 0xf0 | (ch >> 18);
                        shift = 12;
                    }
                    while (true) {
                        if (currQuadBytes >= 4) {
                            if (qlen >= quads.length) {
                                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                            }
                            quads[qlen++] = currQuad;
                            currQuad = 0;
                            currQuadBytes = 0;
                        }
                        currQuad = (currQuad << 8) | b;
                        ++currQuadBytes;
                        if (shift == 0) {
                            break;
                        }
                        b = 0x80 | ((ch >> shift) & 0x3f);
                        shift -= 6;
                    }
                    ch = 0x80 | (ch & 0x3f);
                }
            }
            // Ok, we have one more byte to add at any rate:
            if (currQuadBytes < 4) {
                ++currQuadBytes;
                currQuad = (currQuad << 8) | ch;
            } else {
                if (qlen >= quads.length) {
                    _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                }
                quads[qlen++] = currQuad;
                currQuad = ch;
                currQuadBytes = 1;
            }
            ch = readUnsignedByte();
        }

        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        }
        String name = _symbols.findName(quads, qlen);
        if (name == null) {
            name = _decodeAndAddUTF8Name(_symbols, quads, qlen, currQuadBytes);
        }
        return name;
    }

    /**
     * Method called when we see non-white space character other
     * than double quote, when expecting a property name.
     * In standard mode will just throw an exception; but
     * in non-standard modes may be able to parse name.
     *
     * @param ch First undecoded character of possible "odd name" to decode
     *
     * @return Name decoded, if allowed and successful
     *
     * @throws IOException for low-level I/O problem
     * @throws StreamReadException for decoding problems
     */
    protected String _handleOddName(int ch) throws IOException
    {
        if (ch == '\'' && isEnabled(JsonReadFeature.ALLOW_SINGLE_QUOTES)) {
            return _parseAposName();
        }
        if (!isEnabled(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES)) {
            // [core#1728]: pass the decoded code point through; a char cast drops supplementary planes
            _reportUnexpectedChar(_decodeCharForErrorOrEOF(ch, JsonToken.PROPERTY_NAME),
                    "was expecting double-quote to start property name");
        }
        /* Also: note that although we use a different table here,
         * it does NOT handle UTF-8 decoding. It'll just pass those
         * high-bit codes as acceptable for later decoding.
         */
        final int[] codes = CharTypes.getInputCodeUtf8JsNames();
        // Also: must start with a valid character...
        if (codes[ch] != 0) {
            _reportUnexpectedChar(ch, "was expecting either valid name character (for unquoted name) or double-quote (for quoted) to start property name");
        }

        /* Ok, now; instead of ultra-optimizing parsing here (as with
         * regular JSON names), let's just use the generic "slow"
         * variant. Can measure its impact later on if need be
         */
        int[] quads = _quadBuffer;
        int qlen = 0;
        int currQuad = 0;
        int currQuadBytes = 0;

        while (true) {
            // Ok, we have one more byte to add at any rate:
            if (currQuadBytes < 4) {
                ++currQuadBytes;
                currQuad = (currQuad << 8) | ch;
            } else {
                if (qlen >= quads.length) {
                    _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                }
                quads[qlen++] = currQuad;
                currQuad = ch;
                currQuadBytes = 1;
            }
            ch = readUnsignedByte();
            if (codes[ch] != 0) {
                break;
            }
        }
        // Note: we must "push back" character read here for future consumption
        _nextByte = ch;
        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            // 09-Oct-2026, tatu: [core#1748] must pad, as with quoted names, to avoid
            //   [core#148] collisions
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        }
        return _findOrAddUnquotedUTF8Name(_symbols, quads, qlen, currQuadBytes);
    }

    /* Parsing to allow optional use of non-standard single quotes.
     * Plenty of duplicated code;
     * main reason being to try to avoid slowing down fast path
     * for valid JSON -- more alternatives, more code, generally
     * bit slower execution.
     */
    protected String _parseAposName() throws IOException
    {
        int ch = readUnsignedByte();
        if (ch == '\'') { // special case, ''
            return "";
        }
        int[] quads = _quadBuffer;
        int qlen = 0;
        int currQuad = 0;
        int currQuadBytes = 0;

        // Copied from parseEscapedName, with minor mods:

        final int[] codes = _icLatin1;

        while (true) {
            if (ch == '\'') {
                break;
            }
            // additional check to skip handling of double-quotes
            if (ch != '"' && codes[ch] != 0) {
                if (ch != '\\') {
                    // Unquoted white space?
                    // As per [JACKSON-208], call can now return:
                    _throwUnquotedSpace(ch, "name");
                } else {
                    // Nope, escape sequence
                    ch = _decodeEscaped();
                }
                // [jackson-core#1541]: Handle JSON-escaped surrogate pairs in field names
                if (ch >= 0xD800 && ch <= 0xDBFF) { // high surrogate
                    int next = _readSurrogatePairByte();
                    if (next != INT_BACKSLASH) {
                        _reportError("Broken surrogate pair in property name: expected '\\' to start low surrogate, got 0x"
                                + Integer.toHexString(next));
                    }
                    int lo = _decodeEscaped();
                    ch = _decodeSurrogate(ch, lo);
                } else if (ch >= 0xDC00 && ch <= 0xDFFF) { // lone low surrogate
                    _reportUnexpectedLowSurrogate(ch);
                }
                // May need to UTF-8 (re-)encode it, if it's beyond
                // 7-bit ASCII. Gets pretty messy.
                if (ch > 127) {
                    // 09-Oct-2026, tatu: [core#1744] UTF-8 encode all but the last byte here
                    //   (last byte gets output below)
                    int b, shift;
                    if (ch < 0x800) { // 2 bytes
                        b = 0xc0 | (ch >> 6);
                        shift = 0;
                    } else if (ch < 0x10000) { // 3 bytes
                        b = 0xe0 | (ch >> 12);
                        shift = 6;
                    } else { // 4 bytes (supplementary character)
                        b = 0xf0 | (ch >> 18);
                        shift = 12;
                    }
                    while (true) {
                        if (currQuadBytes >= 4) {
                            if (qlen >= quads.length) {
                                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                            }
                            quads[qlen++] = currQuad;
                            currQuad = 0;
                            currQuadBytes = 0;
                        }
                        currQuad = (currQuad << 8) | b;
                        ++currQuadBytes;
                        if (shift == 0) {
                            break;
                        }
                        b = 0x80 | ((ch >> shift) & 0x3f);
                        shift -= 6;
                    }
                    ch = 0x80 | (ch & 0x3f);
                }
            }
            // Ok, we have one more byte to add at any rate:
            if (currQuadBytes < 4) {
                ++currQuadBytes;
                currQuad = (currQuad << 8) | ch;
            } else {
                if (qlen >= quads.length) {
                    _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                }
                quads[qlen++] = currQuad;
                currQuad = ch;
                currQuadBytes = 1;
            }
            ch = readUnsignedByte();
        }

        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        }
        String name = _symbols.findName(quads, qlen);
        if (name == null) {
            name = _decodeAndAddUTF8Name(_symbols, quads, qlen, currQuadBytes);
        }
        return name;
    }

    /*
    /**********************************************************************
    /* Internal methods, symbol (name) handling
    /**********************************************************************
     */

    private final String findName(int q1, int lastQuadBytes) throws StreamReadException
    {
        q1 = _padLastQuad(q1, lastQuadBytes);
        // Usually we'll find it from the canonical symbol table already
        String name = _symbols.findName(q1);
        if (name != null) {
            return name;
        }
        // If not, more work. We'll need add stuff to buffer
        _quadBuffer[0] = q1;
        return _decodeAndAddUTF8Name(_symbols, _quadBuffer, 1, lastQuadBytes);
    }

    private final String findName(int q1, int q2, int lastQuadBytes) throws StreamReadException
    {
        q2 = _padLastQuad(q2, lastQuadBytes);
        // Usually we'll find it from the canonical symbol table already
        String name = _symbols.findName(q1, q2);
        if (name != null) {
            return name;
        }
        // If not, more work. We'll need to add stuff to buffer
        _quadBuffer[0] = q1;
        _quadBuffer[1] = q2;
        return _decodeAndAddUTF8Name(_symbols, _quadBuffer, 2, lastQuadBytes);
    }

    private final String findName(int q1, int q2, int q3, int lastQuadBytes) throws StreamReadException
    {
        q3 = _padLastQuad(q3, lastQuadBytes);
        String name = _symbols.findName(q1, q2, q3);
        if (name != null) {
            return name;
        }
        int[] quads = _quadBuffer;
        quads[0] = q1;
        quads[1] = q2;
        quads[2] = q3; // already padded
        return _decodeAndAddUTF8Name(_symbols, quads, 3, lastQuadBytes);
    }

    private final String findName(int[] quads, int qlen, int lastQuad, int lastQuadBytes) throws StreamReadException
    {
        if (qlen >= quads.length) {
            _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
        }
        quads[qlen++] = _padLastQuad(lastQuad, lastQuadBytes);
        String name = _symbols.findName(quads, qlen);
        if (name == null) {
            return _decodeAndAddUTF8Name(_symbols, quads, qlen, lastQuadBytes);
        }
        return name;
    }

    /*
    /**********************************************************************
    /* Internal methods, String value parsing
    /**********************************************************************
     */

    protected void _finishString() throws JacksonException
    {
        int outPtr = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        final int[] codes = _icUTF8;
        final int outEnd = outBuf.length;

        try {
            do {
                int c = readUnsignedByte();
                if (codes[c] != 0) {
                    if (c == INT_QUOTE) {
                        _textBuffer.setCurrentLength(outPtr);
                        return;
                    }
                    _finishString2(outBuf, outPtr, c);
                    return;
                }
                outBuf[outPtr++] = (char) c;
            } while (outPtr < outEnd);
            _finishString2(outBuf, outPtr, readUnsignedByte());
        } catch (EOFException e) {
            _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
        } catch (IOException e) {
            throw _wrapIOFailure(e);
        }
    }

    private String _finishAndReturnString() throws JacksonException
    {
        int outPtr = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        final int[] codes = _icUTF8;
        final int outEnd = outBuf.length;

        try {
            do {
                int c = readUnsignedByte();
                if (codes[c] != 0) {
                    if (c == INT_QUOTE) {
                        return _textBuffer.setCurrentAndReturn(outPtr);
                    }
                    _finishString2(outBuf, outPtr, c);
                    return _textBuffer.contentsAsString();
                }
                outBuf[outPtr++] = (char) c;
            } while (outPtr < outEnd);
            _finishString2(outBuf, outPtr, readUnsignedByte());
        } catch (EOFException e) {
            _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
        } catch (IOException e) {
            throw _wrapIOFailure(e);
        }
        return _textBuffer.contentsAsString();
    }

    private final void _finishString2(char[] outBuf, int outPtr, int c)
        throws IOException
    {
        // Here we do want to do full decoding, hence:
        final int[] codes = _icUTF8;
        int outEnd = outBuf.length;

        main_loop:
        for (;; c = readUnsignedByte()) {
            // Then the tight ASCII non-funny-char loop:
            while (codes[c] == 0) {
                if (outPtr >= outEnd) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                    outEnd = outBuf.length;
                }
                outBuf[outPtr++] = (char) c;
                c = readUnsignedByte();
            }
            // Ok: end marker, escape or multi-byte?
            if (c == INT_QUOTE) {
                break main_loop;
            }
            switch (codes[c]) {
            case 1: // backslash
                c = _decodeEscaped();
                break;
            case 2: // 2-byte UTF
                c = _decodeUtf8_2(c);
                break;
            case 3: // 3-byte UTF
                c = _decodeUtf8_3(c);
                break;
            case 4: // 4-byte UTF
                c = _decodeUtf8_4(c);
                // Let's add first part right away:
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                    outEnd = outBuf.length;
                }
                outBuf[outPtr++] = (char) (0xD800 | (c >> 10));
                c = 0xDC00 | (c & 0x3FF);
                // And let the other char output down below
                break;
            default:
                _handleInvalidStringChar(c);
            }
            // Need more room?
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
                outEnd = outBuf.length;
            }
            // Ok, let's add char to output:
            outBuf[outPtr++] = (char) c;
        }
        _textBuffer.setCurrentLength(outPtr);
    }

    /**
     * Method called to skim through rest of unparsed String value,
     * if it is not needed. This can be done bit faster if contents
     * need not be stored for future access.
     *
     * @throws IOException for low-level I/O problem
     * @throws StreamReadException for decoding problems
     */
    protected void _skipString() throws IOException
    {
        _tokenIncomplete = false;
        try {
            _skipString2();
        } catch (EOFException e) {
            _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
        }
    }

    // @since 3.4
    private void _skipString2() throws IOException
    {
        // Need to be fully UTF-8 aware here:
        final int[] codes = _icUTF8;

        main_loop:
        while (true) {
            int c;

            ascii_loop:
            while (true) {
                c = readUnsignedByte();
                if (codes[c] != 0) {
                    break ascii_loop;
                }
            }
            // Ok: end marker, escape or multi-byte?
            if (c == INT_QUOTE) {
                break main_loop;
            }

            switch (codes[c]) {
            case 1: // backslash
                _decodeEscaped();
                break;
            case 2: // 2-byte UTF
                _skipUtf8_2();
                break;
            case 3: // 3-byte UTF
                _skipUtf8_3(c);
                break;
            case 4: // 4-byte UTF
                _skipUtf8_4(c);
                break;
            default:
                _handleInvalidStringChar(c);
            }
        }
    }

    // @since 3.1
    private long _streamString(Writer writer) throws IOException, JacksonException
    {
        _tokenIncomplete = false;

        long totalLen = 0;
        final int[] codes = _icUTF8;
        final long maxStringLen = _streamReadConstraints.getMaxStringLength();

        // Intermediate buffer for bulk writes to improve performance (reused across calls)
        char[] outBuf = _bufferForStringStreaming();
        int outPtr = 0;

        main_loop:
        while (true) {
            int c;

            ascii_loop:
            while (true) {
                // 30-Aug-2026, pjfanning: Flush before decoding, not before
                //   appending: guarantees room is left when we exit the loop
                //   for an escape or multi-byte char, which append unchecked
                if (outPtr >= outBuf.length) {
                    writer.write(outBuf, 0, outPtr);
                    totalLen += outPtr;
                    outPtr = 0;
                    // Check constraints only at flush boundaries
                    if (totalLen > maxStringLen) {
                        _streamReadConstraints.validateStringLengthLong(totalLen);
                    }
                }
                c = readUnsignedByte();
                if (codes[c] != 0) {
                    break ascii_loop;
                }
                // Accumulate character in intermediate buffer
                outBuf[outPtr++] = (char) c;
            }
            if (c == INT_QUOTE) {
                break main_loop;
            }

            switch (codes[c]) {
            case 1:
                outBuf[outPtr++] = _decodeEscaped();
                break;
            case 2:
                outBuf[outPtr++] = (char) _decodeUtf8_2(c);
                break;
            case 3:
                outBuf[outPtr++] = (char) _decodeUtf8_3(c);
                break;
            case 4: {
                int ch = _decodeUtf8_4(c);
                outBuf[outPtr++] = (char) (0xD800 | (ch >> 10));
                // Flush intermediate buffer when full before writing multi-byte chars
                if (outPtr >= outBuf.length) {
                    writer.write(outBuf, 0, outPtr);
                    totalLen += outPtr;
                    outPtr = 0;
                    if (totalLen > maxStringLen) {
                        _streamReadConstraints.validateStringLengthLong(totalLen);
                    }
                }
                outBuf[outPtr++] = (char) (0xDC00 | (ch & 0x3FF));
                break;
            }
            default:
                _handleInvalidStringChar(c);
                // 09-Oct-2026, tatu: [core#1750] allowed control char must be retained
                outBuf[outPtr++] = (char) c;
            }
        }

        // Final flush of remaining characters
        if (outPtr > 0) {
            writer.write(outBuf, 0, outPtr);
            totalLen += outPtr;
            // Validate final string length
            if (totalLen > maxStringLen) {
                _streamReadConstraints.validateStringLengthLong(totalLen);
            }
        }

        _textBuffer.resetWithEmpty();
        return totalLen;
    }

    /**
     * Method for handling cases where first non-space character
     * of an expected value token is not legal for standard JSON content.
     *
     * @param c First undecoded character of unexpected (but possibly ultimate accepted) value
     *
     * @return Token that was successfully decoded (if successful)
     *
     * @throws IOException for low-level I/O
     * @throws StreamReadException for decoding problems
     */
    protected JsonToken _handleUnexpectedValue(int c)
        throws IOException
    {
        // Most likely an error, unless we are to allow single-quote-strings
        switch (c) {
        case ']':
            if (!_streamReadContext.inArray()) {
                break;
            }
            // fall through
        case ',':
            // 11-May-2020, tatu: [core#616] No commas in root level
            if (!_streamReadContext.inRoot()) {
                if (isEnabled(JsonReadFeature.ALLOW_MISSING_VALUES)) {
//                   _inputPtr--;
                        _nextByte = c;
                       return JsonToken.VALUE_NULL;
                }
            }
            // fall through
        case '}':
            // Error: neither is valid at this point; valid closers have
            // been handled earlier
            _reportUnexpectedChar(c, "expected a value");
        case '\'':
            if (isEnabled(JsonReadFeature.ALLOW_SINGLE_QUOTES)) {
                return _handleApos();
            }
            break;
        case 'N':
            _matchToken("NaN", 1);
            if (isEnabled(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)) {
                return resetAsNaN("NaN", Double.NaN);
            }
            _reportError("Non-standard token 'NaN': enable `JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS` to allow");
            break;
        case 'I':
            _matchToken("Infinity", 1);
            if (isEnabled(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)) {
                return resetAsNaN("Infinity", Double.POSITIVE_INFINITY);
            }
            _reportError("Non-standard token 'Infinity': enable `JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS` to allow");
            break;
        case '+': // note: '-' is taken as number
            return _handleInvalidNumberStart(readUnsignedByte(), false, true);
        }
        // [core#77] Try to decode most likely token
        if (c > 0x7F) { // multi-byte UTF-8 char: decode first (consumes rest of its bytes)
            c = _decodeCharForErrorOrEOF(c, null);
            if (Character.isJavaIdentifierStart(c)) {
                // [core#1728]: keep full code point (no char cast)
                _reportInvalidToken(_readByteOrEOF(), new String(Character.toChars(c)),
                        _validJsonTokenList());
            }
        } else if (Character.isJavaIdentifierStart(c)) {
            // NOTE: 'c' is decoded (and appended) by _reportInvalidToken(); do not pre-append
            _reportInvalidToken(c, "", _validJsonTokenList());
        }
        // but if it doesn't look like a token:
        _reportUnexpectedChar(c, "expected a valid value "+_validJsonValueList());
        return null;
    }

    protected JsonToken _handleApos() throws IOException
    {
        // 29-Nov-2026, tatu: [core#1761] Report end-of-input same as for regular Strings
        try {
            return _handleApos2();
        } catch (EOFException e) {
            return _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
        }
    }

    // @since 3.4
    private JsonToken _handleApos2() throws IOException
    {
        int c = 0;
        // Otherwise almost verbatim copy of _finishString()
        int outPtr = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();

        // Here we do want to do full decoding, hence:
        final int[] codes = _icUTF8;

        main_loop:
        while (true) {
            // Then the tight ascii non-funny-char loop:
            ascii_loop:
            while (true) {
                int outEnd = outBuf.length;
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                    outEnd = outBuf.length;
                }
                do {
                    c = readUnsignedByte();
                    if (c == '\'') {
                        break main_loop;
                    }
                    if ((codes[c] != 0)
                        // 13-Oct-2021, tatu: [core#721] Alas, regular quote is included as
                        //    special, need to ignore here
                            && (c != INT_QUOTE)) {
                        break ascii_loop;
                    }
                    outBuf[outPtr++] = (char) c;
                } while (outPtr < outEnd);
            }
            switch (codes[c]) {
            case 1: // backslash
                c = _decodeEscaped();
                break;
            case 2: // 2-byte UTF
                c = _decodeUtf8_2(c);
                break;
            case 3: // 3-byte UTF
                c = _decodeUtf8_3(c);
                break;
            case 4: // 4-byte UTF
                c = _decodeUtf8_4(c);
                // Let's add first part right away:
                outBuf[outPtr++] = (char) (0xD800 | (c >> 10));
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                c = 0xDC00 | (c & 0x3FF);
                // And let the other char output down below
                break;
            default:
                _handleInvalidStringChar(c);
            }
            // Need more room?
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.finishCurrentSegment();
                outPtr = 0;
            }
            // Ok, let's add char to output:
            outBuf[outPtr++] = (char) c;
        }
        _textBuffer.setCurrentLength(outPtr);

        return JsonToken.VALUE_STRING;
    }

    /*
     * Method called if expected numeric value (due to leading sign) does not
     * look like a number
     */
    protected JsonToken _handleInvalidNumberStart(int ch, final boolean neg) throws IOException
    {
        return _handleInvalidNumberStart(ch, neg, false);
    }

    protected JsonToken _handleInvalidNumberStart(int ch, final boolean neg, final boolean hasSign) throws IOException
    {
        while (ch == 'I') {
            ch = readUnsignedByte();
            String match;
            if (ch == 'N') {
                match = neg ? "-INF" :"+INF";
            } else if (ch == 'n') {
                match = neg ? "-Infinity" :"+Infinity";
            } else {
                break;
            }
            _matchToken(match, 3);
            if (isEnabled(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)) {
                return resetAsNaN(match, neg ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY);
            }
            _reportError("Non-standard token '"+match+"': enable `JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS` to allow");
        }
        if (!isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS) && hasSign && !neg) {
            _reportLeadingPlusSignNotAllowed();
        }
        final String message = neg ?
                "expected digit (0-9) to follow minus sign, for valid numeric value" :
                "expected digit (0-9) for valid numeric value";
        _reportUnexpectedNumberChar(ch, message);
        return null;
    }

    protected final void _matchToken(String matchStr, int i) throws IOException
    {
        final int len = matchStr.length();
        do {
            int ch = _readByteOrEOF();
            if (ch != matchStr.charAt(i)) {
                _reportInvalidToken(ch, matchStr.substring(0, i));
            }
        } while (++i < len);

        int ch = readUnsignedByte();
        if (ch >= '0' && ch != ']' && ch != '}') { // expected/allowed chars
            _checkMatchEnd(matchStr, i, ch);
        }
        _nextByte = ch;
    }

    private final void _checkMatchEnd(String matchStr, int i, int ch) throws IOException {
        // but actually only alphanums are problematic
        // [core#1728]: keep full code point (no char cast)
        final int c = _decodeCharForErrorOrEOF(ch, null);
        if (Character.isJavaIdentifierPart(c)) {
            // 'c' already decoded (all of its bytes consumed): include it as matched,
            // continue from the following byte
            _reportInvalidToken(_readByteOrEOF(),
                    matchStr.substring(0, i) + new String(Character.toChars(c)));
        }
        // Multi-byte char fully consumed, cannot push back: must report here
        if (ch > 0x7F) {
            _reportUnexpectedChar(c, "expected white space, comma or end marker after token '"+matchStr+"'");
        }
    }

    /*
    /**********************************************************************
    /* Internal methods, ws skipping, escape/unescape
    /**********************************************************************
     */

    /**
     * Method for skipping white space (and comments, if enabled) before the next token.
     *
     * @param orEnd True if not directly after a comma: end-of-input is then passed
     *   to {@link #_eofAsNextChar()}
     */
    private final int _skipWS(boolean orEnd) throws IOException
    {
        try {
            int i = _nextByte;
            if (i < 0) {
                i = readUnsignedByte();
            } else {
                _nextByte = -1;
            }
            while (true) {
                if (i > INT_SPACE) {
                    if (i == INT_SLASH || i == INT_HASH) {
                        return _skipWSComment(i, orEnd);
                    }
                    return i;
                }
                i = (i == INT_SPACE) ? readUnsignedByte() : _skipWSByte(i);
            }
        } catch (EOFException e) {
            return _eofInWS(orEnd);
        }
    }

    // 23-Oct-2026, tatu: [core#1795] With `orEnd`, end-of-input after comment
    //   (or white space following it) is a valid end of content
    private final int _skipWSComment(int i, boolean orEnd) throws IOException
    {
        try {
            while (true) {
                if (i > INT_SPACE) {
                    if (!_isCommentStart(i)) {
                        return i;
                    }
                    i = _skipComment(i);
                } else {
                    i = (i == INT_SPACE) ? readUnsignedByte() : _skipWSByte(i);
                }
            }
        } catch (EOFException e) {
            return _eofInWS(orEnd);
        }
    }

    // End-of-input when skipping white space and/or comments
    private final int _eofInWS(boolean orEnd) throws IOException
    {
        if (orEnd) {
            return _eofAsNextChar();
        }
        _reportInvalidEOF(" within/between "+_streamReadContext.typeDesc()+" entries", null);
        return -1; // never gets here
    }

    private final boolean _isCommentStart(int i)
    {
        return (i == INT_SLASH)
                || ((i == INT_HASH) && isEnabled(JsonReadFeature.ALLOW_YAML_COMMENTS));
    }

    /**
     * Helper method for white-space skipping: verifies that given byte
     * (with code {@code <= 0x20}) is valid white space (space, tab, CR, LF;
     * or RS if allowed), updates line number and returns the next byte to process.
     * CR-LF pair counts as a single linefeed, same as with other parsers.
     */
    private final int _skipWSByte(int i) throws IOException
    {
        if (i != INT_SPACE && i != INT_TAB) {
            if (i == INT_LF) {
                ++_currInputRow;
            } else if (i == INT_CR) {
                ++_currInputRow;
                i = readUnsignedByte();
                if (i != INT_LF) {
                    return i;
                }
            } else if (!_isAllowedCtrlCharRS(i)) {
                _reportInvalidSpace(i);
            }
        }
        return readUnsignedByte();
    }

    private final int _skipColon() throws IOException
    {
        try {
            int i = _nextByte;
            if (i < 0) {
                i = readUnsignedByte();
            } else {
                _nextByte = -1;
            }
            // Fast path: colon with optional single-space/tab before and/or after:
            if (i == INT_COLON) { // common case, no leading space
                i = readUnsignedByte();
                if (i > INT_SPACE) { // nor trailing
                    if (i == INT_SLASH || i == INT_HASH) {
                        return _skipColon2(i, true);
                    }
                    return i;
                }
                if (i == INT_SPACE || i == INT_TAB) {
                    i = readUnsignedByte();
                    if (i > INT_SPACE) {
                        if (i == INT_SLASH || i == INT_HASH) {
                            return _skipColon2(i, true);
                        }
                        return i;
                    }
                }
                return _skipColon2(i, true); // true -> skipped colon
            }
            if (i == INT_SPACE || i == INT_TAB) {
                i = readUnsignedByte();
            }
            if (i == INT_COLON) {
                i = readUnsignedByte();
                if (i > INT_SPACE) {
                    if (i == INT_SLASH || i == INT_HASH) {
                        return _skipColon2(i, true);
                    }
                    return i;
                }
                if (i == INT_SPACE || i == INT_TAB) {
                    i = readUnsignedByte();
                    if (i > INT_SPACE) {
                        if (i == INT_SLASH || i == INT_HASH) {
                            return _skipColon2(i, true);
                        }
                        return i;
                    }
                }
                return _skipColon2(i, true);
            }
            return _skipColon2(i, false);
        } catch (EOFException e) {
            return _eofInWS(false);
        }
    }

    // NOTE: only called from within `_skipColon()`, which handles end-of-input
    private final int _skipColon2(int i, boolean gotColon) throws IOException
    {
        while (true) {
            if (i > INT_SPACE) {
                if (_isCommentStart(i)) {
                    i = _skipComment(i);
                    continue;
                }
                if (gotColon) {
                    return i;
                }
                if (i != INT_COLON) {
                    _reportUnexpectedChar(i, "was expecting a colon to separate property name and value");
                }
                gotColon = true;
                i = readUnsignedByte();
            } else {
                i = (i == INT_SPACE) ? readUnsignedByte() : _skipWSByte(i);
            }
        }
    }

    /**
     * Method for skipping a comment starting with given byte: either '/'
     * or '#' (caller must have checked YAML comments are enabled, see
     * {@link #_isCommentStart})
     *
     * @return Next byte after the comment (for line comment, the linefeed
     *   that ends it)
     *
     * @throws EOFException If end-of-input follows the comment
     */
    private final int _skipComment(int i) throws IOException
    {
        if (i == INT_HASH) {
            return _skipLine();
        }
        if (!isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS)) {
            _reportUnrecognizedComment();
        }
        int c;
        try {
            c = readUnsignedByte();
        } catch (EOFException e) {
            _reportInvalidEOF(" in a comment", null);
            return -1; // never gets here
        }
        if (c == '/') {
            return _skipLine();
        }
        if (c == '*') {
            _skipCComment();
            return readUnsignedByte();
        }
        _reportUnexpectedChar(c, "was expecting either '*' or '/' for a comment");
        return -1; // never gets here
    }

    private final void _skipCComment() throws IOException
    {
        try {
            // Need to be UTF-8 aware here to decode content (for skipping)
            final int[] codes = CharTypes.getInputCodeComment();
            int i = readUnsignedByte();

            // Ok: need the matching '*/'
            main_loop:
            while (true) {
                int code = codes[i];
                if (code != 0) {
                    switch (code) {
                    case '*':
                        i = readUnsignedByte();
                        if (i == INT_SLASH) {
                            return;
                        }
                        continue main_loop;
                    case INT_LF:
                        ++_currInputRow;
                        break;
                    case INT_CR: // CR-LF counts as a single linefeed
                        ++_currInputRow;
                        i = readUnsignedByte();
                        if (i == INT_LF) {
                            break;
                        }
                        continue main_loop;
                    case 2: // 2-byte UTF
                        _skipUtf8_2();
                        break;
                    case 3: // 3-byte UTF
                        _skipUtf8_3(i);
                        break;
                    case 4: // 4-byte UTF
                        _skipUtf8_4(i);
                        break;
                    default: // e.g. -1
                        // Is this good enough error message?
                        if (!_isAllowedCtrlCharRS(i)) {
                            _reportInvalidChar(i);
                        }
                    }
                }
                i = readUnsignedByte();
            }
        } catch (EOFException e) {
            _reportInvalidEOF(" in a comment", null);
        }
    }

    /**
     * Method for skipping contents of an input line; usually for CPP
     * and YAML style comments.
     *
     * @return Linefeed (CR or LF) that ends the line, for caller to handle
     *   (to count CR-LF as one linefeed)
     *
     * @throws EOFException If end-of-input ends the line
     */
    private final int _skipLine() throws IOException
    {
        // Ok: need to find EOF or linefeed
        final int[] codes = CharTypes.getInputCodeComment();
        while (true) {
            int i = readUnsignedByte();
            int code = codes[i];
            if (code != 0) {
                // End-of-input is fine between characters, but not within one
                try {
                    switch (code) {
                    case INT_LF:
                    case INT_CR:
                        return i;
                    case '*': // nop for these comments
                        break;
                    case 2: // 2-byte UTF
                        _skipUtf8_2();
                        break;
                    case 3: // 3-byte UTF
                        _skipUtf8_3(i);
                        break;
                    case 4: // 4-byte UTF
                        _skipUtf8_4(i);
                        break;
                    default: // e.g. -1
                        if (code < 0 && !_isAllowedCtrlCharRS(i)) {
                            // Is this good enough error message?
                            _reportInvalidChar(i);
                        }
                    }
                } catch (EOFException e) {
                    _reportInvalidEOF(" in a comment", null);
                }
            }
        }
    }

    @Override
    protected char _decodeEscaped() throws JacksonException {
        try {
            return _decodeEscaped2();
        } catch (IOException e) {
            throw _wrapIOFailure(e);
        }
    }

    private char _decodeEscaped2() throws IOException
    {
        // 09-Oct-2026, tatu: [core#1744] Report end-of-input same as other parsers
        try {
            int c = readUnsignedByte();

            switch (c) {
                // First, ones that are mapped
            case 'b':
                return '\b';
            case 't':
                return '\t';
            case 'n':
                return '\n';
            case 'f':
                return '\f';
            case 'r':
                return '\r';

                // And these are to be returned as they are
            case '"':
            case '/':
            case '\\':
                return (char) c;

            case 'u': // and finally hex-escaped
                break;

            default:
                return _decodeEscapedRawChar(c);
            }

            // Ok, a hex escape. Need 4 characters
            int value = 0;
            for (int i = 0; i < 4; ++i) {
                int ch = readUnsignedByte();
                int digit = CharTypes.charToHex(ch);
                if (digit < 0) {
                    // 19-Oct-2026, tatu: [core#1787] report lead byte as-is: reading rest of
                    //   (possibly multi-byte) char could block, just for error message
                    _reportUnexpectedChar(ch, "expected a hex-digit for character escape sequence");
                }
                value = (value << 4) | digit;
            }
            return (char) value;
        } catch (EOFException e) {
            _reportInvalidEOF(" in character escape sequence", JsonToken.VALUE_STRING);
            return 0; // never gets here
        }
    }

    // 09-Oct-2026, tatu: [core#1744] Report end-of-input within escaped surrogate
    //   pair in property name same as other parsers
    private int _readSurrogatePairByte() throws IOException
    {
        try {
            return readUnsignedByte();
        } catch (EOFException e) {
            return _reportInvalidEOF(" in property name", JsonToken.PROPERTY_NAME);
        }
    }

    // 09-Oct-2026, tatu: [core#1744] Decodes (possibly multi-byte) raw character after
    //   backslash: supplementary characters (cannot be returned as `char`) and
    //   surrogates (invalid in UTF-8) are rejected, instead of being truncated
    private char _decodeEscapedRawChar(int firstByte) throws IOException
    {
        final int lead = firstByte & 0xFF;
        if (lead < 0x80) {
            return _handleUnrecognizedCharacterEscape((char) lead);
        }
        // 10-Oct-2026, tatu: [core#1756] also reject invalid lead bytes, overlong encodings
        final int needed = _utf8ContinuationCount(lead);
        if (needed < 0) {
            _reportInvalidInitial(lead);
            return 0; // never gets here
        }
        return _handleEscapedUTF8Char(_decodeMultiByteChar(lead, needed));
    }

    // 10-Oct-2026, tatu: [core#1752] Variant of `_decodeCharForError()` that reports
    //   end-of-input within a multi-byte character as such, instead of I/O failure.
    //   `tokenType` is the token being decoded, if known (null if not)
    private int _decodeCharForErrorOrEOF(int firstByte, JsonToken tokenType) throws IOException
    {
        try {
            return _decodeCharForError(firstByte);
        } catch (EOFException e) {
            return _reportInvalidEOF(" in a multi-byte UTF-8 character", tokenType);
        }
    }

    // 10-Oct-2026, tatu: [core#1752] Read for error reporting: returns -1 at end-of-input
    private int _readByteOrEOF() throws IOException
    {
        try {
            return readUnsignedByte();
        } catch (EOFException e) {
            return -1;
        }
    }

    protected int _decodeCharForError(int firstByte) throws IOException
    {
        int c = firstByte & 0xFF;
        if (c > 0x7F) { // if >= 0, is ascii and fine as is
            int needed;

            // Ok; if we end here, we got multi-byte combination
            if ((c & 0xE0) == 0xC0) { // 2 bytes (0x0080 - 0x07FF)
                c &= 0x1F;
                needed = 1;
            } else if ((c & 0xF0) == 0xE0) { // 3 bytes (0x0800 - 0xFFFF)
                c &= 0x0F;
                needed = 2;
            } else if ((c & 0xF8) == 0xF0) {
                // 4 bytes; double-char with surrogates and all...
                c &= 0x07;
                needed = 3;
            } else {
                _reportInvalidInitial(c & 0xFF);
                needed = 1; // never gets here
            }

            int d = readUnsignedByte();
            if ((d & 0xC0) != 0x080) {
                _reportInvalidOther(d & 0xFF);
            }
            c = (c << 6) | (d & 0x3F);
            if (needed > 2) {
                _verifyUtf8_4Range(c);
            }

            if (needed > 1) { // needed == 1 means 2 bytes total
                d = readUnsignedByte(); // 3rd byte
                if ((d & 0xC0) != 0x080) {
                    _reportInvalidOther(d & 0xFF);
                }
                c = (c << 6) | (d & 0x3F);
                if (needed > 2) { // 4 bytes? (need surrogates)
                    d = readUnsignedByte();
                    if ((d & 0xC0) != 0x080) {
                        _reportInvalidOther(d & 0xFF);
                    }
                    c = (c << 6) | (d & 0x3F);
                }
            }
        }
        return c;
    }

    // Decodes rest of multi-byte character after backslash, given its lead byte and
    // number of continuation bytes
    private int _decodeMultiByteChar(int lead, int needed) throws IOException
    {
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d);
        }
        _verifyUTF8NotOverlong(lead, d);
        int c = ((lead & (0x3F >> needed)) << 6) | (d & 0x3F);
        while (--needed > 0) {
            d = readUnsignedByte();
            if ((d & 0xC0) != 0x080) {
                _reportInvalidOther(d);
            }
            c = (c << 6) | (d & 0x3F);
        }
        return c;
    }

    /*
    /**********************************************************************
    /* Internal methods, UTF8 decoding
    /**********************************************************************
     */

    private final int _decodeUtf8_2(int c) throws IOException
    {
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        return ((c & 0x1F) << 6) | (d & 0x3F);
    }

    private final int _decodeUtf8_3(int c1) throws IOException
    {
        c1 &= 0x0F;
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        int c = (c1 << 6) | (d & 0x3F);
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        c = (c << 6) | (d & 0x3F);
        _verifyUTF8CodePoint3(c, _inputPtr);
        return c;
    }

    /**
     * @return Character value <b>minus 0x10000</c>; this so that caller
     *    can readily expand it to actual surrogates
     */
    private final int _decodeUtf8_4(int c) throws IOException
    {
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        c = ((c & 0x07) << 6) | (d & 0x3F);
        _verifyUtf8_4Range(c);
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        c = (c << 6) | (d & 0x3F);
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        c = (c << 6) | (d & 0x3F);
        _verifyUTF8CodePoint4(c, _inputPtr);
        return c - 0x10000;
    }

    private final void _skipUtf8_2() throws IOException
    {
        int c = readUnsignedByte();
        if ((c & 0xC0) != 0x080) {
            _reportInvalidOther(c & 0xFF);
        }
    }

    /* Alas, can't heavily optimize skipping, since we still have to
     * do validity checks...
     */
    private final void _skipUtf8_3(int c) throws IOException
    {
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        _verifyUTF8SecondByte(c, d);
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
    }

    private final void _skipUtf8_4(int c) throws IOException
    {
        int d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        _verifyUTF8SecondByte(c, d);
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
        d = readUnsignedByte();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF);
        }
    }

    /*
    /**********************************************************************
    /* Internal methods, error reporting
    /**********************************************************************
     */

    // 29-Nov-2026, tatu: [core#1761] `DataInput` signals end-of-input with `EOFException`:
    //   report as `UnexpectedEndOfInputException`, not `JacksonIOException`, unless
    //   already handled with more specific message. Only for failures reading input
    //   (not writing to caller-provided `Writer`/`OutputStream`). Message is generic
    //   (token being decoded, like a number, is not known here).
    // @since 3.4
    private JacksonException _wrapReadFailure(IOException e) {
        if (e instanceof EOFException) {
            final String msg = _streamReadContext.inRoot() ? " in a value"
                    : " within/between "+_streamReadContext.typeDesc()+" entries";
            return _reportInvalidEOF(msg, null);
        }
        return _wrapIOFailure(e);
    }

    protected void _reportInvalidToken(int ch, String matchedPart) throws JacksonException
     {
         _reportInvalidToken(ch, matchedPart, _validJsonTokenList());
     }

    protected void _reportInvalidToken(int ch, String matchedPart, String msg)
        throws JacksonException
     {
         StringBuilder sb = new StringBuilder(matchedPart);
         final int maxTokenLength = _ioContext.errorReportConfiguration().getMaxErrorTokenLength();

         // Let's just try to find what appears to be the token, using
         // regular Java identifier character rules. It's just a heuristic,
         // nothing fancy here (nor fast).
         try {
             // [core#1752]: -1 means end-of-input already reached
             while (ch >= 0) {
                 // [core#1728]: keep full code point (no char cast)
                 final int c = _decodeCharForError(ch);
                 if (!Character.isJavaIdentifierPart(c)) {
                     break;
                 }
                 sb.appendCodePoint(c);
                 if (sb.length() >= maxTokenLength) {
                     sb.append("...");
                     break;
                 }
                 ch = _readByteOrEOF();
             }
         } catch (EOFException e) {
             ; // truncated multi-byte char: ok since we are just trying to get token for diagnostics
         } catch (IOException e) {
             throw _wrapIOFailure(e);
         }
         _reportError("Unrecognized token '"+sb.toString()+"': was expecting "+msg);
     }

    @Override // @since 2.21.8
    protected void _handleLinefeedInString(int c)
    {
        // No lookahead available: count both '\r' and '\n' (unlike white space
        // skipping, which counts CR-LF as one linefeed)
        ++_currInputRow;
    }

    /*
    /**********************************************************
    /* Internal methods, binary access
    /**********************************************************
     */

    /**
     * Efficient handling for incremental parsing of base64-encoded
     * textual content.
     *
     * @param b64variant Type of base64 encoding expected in context
     *
     * @return Fully decoded value of base64 content
     *
     * @throws IOException for low-level I/O problem
     */
    @SuppressWarnings("resource")
    protected final byte[] _decodeBase64(Base64Variant b64variant) throws IOException
    {
        ByteArrayBuilder builder = _getByteArrayBuilder();
        // 04-Nov-2026: no input buffer boundaries to check `maxStringLength` on, so verify
        //   per quartet: cheap compared to reading input one byte at a time
        final int maxDecodedLen = _base64MaxDecodedLength();

        //main_loop:
        while (true) {
            // first, we'll skip preceding white space, if any
            int ch;
            do {
                ch = readUnsignedByte();
            } while (ch <= INT_SPACE);
            int bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) { // reached the end, fair and square?
                if (ch == INT_QUOTE) {
                    return _finishBase64(builder, maxDecodedLen);
                }
                bits = _decodeBase64Escape(b64variant, ch, 0);
                if (bits < 0) { // white space to skip
                    continue;
                }
            }
            if (builder.size() > maxDecodedLen) {
                _reportBase64LengthExceeded(builder);
            }
            int decodedData = bits;

            // then second base64 char; can't get padding yet, nor ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) {
                bits = _decodeBase64Escape(b64variant, ch, 1);
            }
            decodedData = (decodedData << 6) | bits;
            // third base64 char; can be padding, but not ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);

            // First branch: can get padding (-> 1 byte)
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    // could also just be 'missing'  padding
                    if (ch == INT_QUOTE) {
                        decodedData >>= 4;
                        builder.append(decodedData);
                        if (b64variant.requiresPaddingOnRead()) {
                            _handleBase64MissingPadding(b64variant);
                        }
                        return _finishBase64(builder, maxDecodedLen);
                    }
                    bits = _decodeBase64Escape(b64variant, ch, 2);
                }
                if (bits == Base64Variant.BASE64_VALUE_PADDING) {
                    ch = readUnsignedByte();
                    if (!b64variant.usesPaddingChar(ch)) {
                        if ((ch != INT_BACKSLASH)
                                || _decodeBase64Escape(b64variant, ch, 3) != Base64Variant.BASE64_VALUE_PADDING) {
                            _reportInvalidBase64Char(b64variant, ch, 3, "expected padding character '"+b64variant.getPaddingChar()+"'");
                        }
                    }
                    // Got 12 bits, only need 8, need to shift
                    decodedData >>= 4;
                    builder.append(decodedData);
                    continue;
                }
            }
            // Nope, 2 or 3 bytes
            decodedData = (decodedData << 6) | bits;
            // fourth and last base64 char; can be padding, but not ws
            ch = readUnsignedByte();
            bits = b64variant.decodeBase64Char(ch);
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    // could also just be 'missing'  padding
                    if (ch == INT_QUOTE) {
                        decodedData >>= 2;
                        builder.appendTwoBytes(decodedData);
                        if (b64variant.requiresPaddingOnRead()) {
                            _handleBase64MissingPadding(b64variant);
                        }
                        return _finishBase64(builder, maxDecodedLen);
                    }
                    bits = _decodeBase64Escape(b64variant, ch, 3);
                }
                if (bits == Base64Variant.BASE64_VALUE_PADDING) {
                    /* With padding we only get 2 bytes; but we have
                     * to shift it a bit so it is identical to triplet
                     * case with partial output.
                     * 3 chars gives 3x6 == 18 bits, of which 2 are
                     * dummies, need to discard:
                     */
                    decodedData >>= 2;
                    builder.appendTwoBytes(decodedData);
                    continue;
                }
            }
            // otherwise, our triplet is now complete
            decodedData = (decodedData << 6) | bits;
            builder.appendThreeBytes(decodedData);
        }
    }

    // Closing quote consumed: nothing left to skip even if verification fails
    private byte[] _finishBase64(ByteArrayBuilder builder, int maxDecodedLen) throws JacksonException {
        _tokenIncomplete = false;
        if (builder.size() > maxDecodedLen) {
            _reportBase64LengthExceeded(builder);
        }
        return builder.toByteArray();
    }

    /*
    /**********************************************************************
    /* Improved location updating
    /**********************************************************************
     */

    @Override
    public TokenStreamLocation currentLocation() {
        long offset = _inputBytesProcessed - ((_nextByte < 0) ? 0 : 1);
        return new TokenStreamLocation(_contentReference(), offset, -1L,
                _currInputRow, -1);
    }

    @Override // @since 2.17
    protected TokenStreamLocation _currentLocationMinusOne() {
        long offset = Math.max(0L, currentLocation().getByteOffset() - 1);
        return new TokenStreamLocation(_contentReference(), offset, -1L,
                _currInputRow, -1);
    }

    @Override
    public TokenStreamLocation currentTokenLocation() {
        boolean propertyName = (_currToken == JsonToken.PROPERTY_NAME);
        long offset = propertyName ? _nameStartByteOffset : _tokenInputTotal;
        int row = propertyName ? _nameStartRow : _tokenInputRow;
        return new TokenStreamLocation(_contentReference(), offset, -1L, row, -1);
    }

    /*
    /**********************************************************************
    /* Internal methods, other
    /**********************************************************************
     */

    private void _closeScope(int i) throws StreamReadException
    {
        if (i == INT_RBRACKET) {
            if (!_streamReadContext.inArray()) {
                _reportMismatchedEndMarker(i, '}');
            }
            _streamReadContext = _streamReadContext.clearAndGetParent();
            _updateToken(JsonToken.END_ARRAY);
        }
        if (i == INT_RCURLY) {
            if (!_streamReadContext.inObject()) {
                _reportMismatchedEndMarker(i, ']');
            }
            _streamReadContext = _streamReadContext.clearAndGetParent();
            _updateToken(JsonToken.END_OBJECT);
        }
    }
}

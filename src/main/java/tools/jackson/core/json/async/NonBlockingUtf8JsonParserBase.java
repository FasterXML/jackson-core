package tools.jackson.core.json.async;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.io.CharTypes;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.sym.ByteQuadsCanonicalizer;
import tools.jackson.core.util.InternalJacksonUtil;
import tools.jackson.core.util.VersionUtil;


/**
 * Non-blocking parser base implementation for JSON content.
 *<p>
 * NOTE: only supports parsing of UTF-8 encoded content (and 7-bit US-ASCII since
 * it is strict subset of UTF-8): other encodings are not supported.
 */
public abstract class NonBlockingUtf8JsonParserBase
    extends NonBlockingJsonParserBase
{
    private final static int FEAT_MASK_TRAILING_COMMA = JsonReadFeature.ALLOW_TRAILING_COMMA.getMask();
    private final static int FEAT_MASK_LEADING_ZEROS = JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS.getMask();
    private final static int FEAT_MASK_ALLOW_MISSING = JsonReadFeature.ALLOW_MISSING_VALUES.getMask();
    private final static int FEAT_MASK_ALLOW_SINGLE_QUOTES = JsonReadFeature.ALLOW_SINGLE_QUOTES.getMask();
    private final static int FEAT_MASK_ALLOW_UNQUOTED_NAMES = JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES.getMask();
    private final static int FEAT_MASK_ALLOW_JAVA_COMMENTS = JsonReadFeature.ALLOW_JAVA_COMMENTS.getMask();
    private final static int FEAT_MASK_ALLOW_YAML_COMMENTS = JsonReadFeature.ALLOW_YAML_COMMENTS.getMask();

    // This is the main input-code lookup table, fetched eagerly
    private final static int[] _icUTF8 = CharTypes.getInputCodeUtf8();

    // Latin1 encoding is not supported, but we do use 8-bit subset for
    // pre-processing task, to simplify first pass, keep it fast.
    protected final static int[] _icLatin1 = CharTypes.getInputCodeLatin1();

    // Special (negative) values of `_quotedDigits`, for resuming decoding of
    // escape split across input buffers:

    // Backslash read, nothing after it yet
    private final static int QUOTED_AFTER_BACKSLASH = -1;

    // In name, high surrogate escape decoded, but not backslash of low surrogate escape
    private final static int QUOTED_BEFORE_LOW_SURROGATE = -2;

    // Lead byte (in `_quoted32`) of multi-byte UTF-8 character after backslash read,
    // but not first continuation byte
    private final static int QUOTED_UTF8_LEAD = -3;

    // `QUOTED_UTF8_LEAD - n` (-4 or -5): within multi-byte UTF-8 character after
    // backslash, first continuation byte read, `n` (1 or 2) bytes still needed

    /*
    /**********************************************************************
    /* Input source config
    /**********************************************************************
     */

    /**
     * In addition to current buffer pointer, and end pointer,
     * we will also need to know number of bytes originally
     * contained. This is needed to correctly update location
     * information when the block has been completed.
     */
    protected int _origBufferLen;

    /*
    /**********************************************************************
    /* Life-cycle
    /**********************************************************************
     */

    protected NonBlockingUtf8JsonParserBase(ObjectReadContext readCtxt, IOContext ctxt,
            int stdFeatures, int formatFeatures, ByteQuadsCanonicalizer sym)
    {
        super(readCtxt, ctxt, stdFeatures, formatFeatures, sym);
    }

    /*
    /**********************************************************************
    /* AsyncInputFeeder impl
    /**********************************************************************
     */

    public final boolean needMoreInput() {
        return (_inputPtr >=_inputEnd) && !_endOfInput;
    }

    public void endOfInput() {
        _endOfInput = true;
    }

    /*
    /**********************************************************************
    /* Abstract methods/overrides from JsonParser
    /**********************************************************************
     */

    /* Implementing these methods efficiently for non-blocking cases would
     * be complicated; so for now let's just use the default non-optimized
     * implementation
     */

//    public boolean nextName(SerializableString str) throws JacksonException
//    public String nextTextValue() throws JacksonException
//    public int nextIntValue(int defaultValue) throws JacksonException
//    public long nextLongValue(long defaultValue) throws JacksonException
//    public Boolean nextBooleanValue() throws JacksonException

    // Should never be called: cannot be implemented quite as expected
    // due to non-blocking behavior
    @Override
    protected char _decodeEscaped() throws JacksonException {
        VersionUtil.throwInternal();
        return ' ';
    }

    /*
    /**********************************************************************
    /* Main-level decoding
    /**********************************************************************
     */

    @Override
    public JsonToken nextToken() throws JacksonException
    {
        JsonToken t = _nextTokenOrNA();
        // 30-Nov-2026, ubeddulla: [core#1861] if input runs out after `endOfInput()`,
        //   `NOT_AVAILABLE` would ask for input that can never come: instead call
        //   again to handle end-of-input right away
        if ((t == JsonToken.NOT_AVAILABLE) && _endOfInput && (_inputPtr >= _inputEnd)) {
            return _nextTokenOrNA();
        }
        return t;
    }

    private JsonToken _nextTokenOrNA() throws JacksonException
    {
        // First: regardless of where we really are, need at least one more byte;
        // can simplify some of the checks by short-circuiting right away
        if (_inputPtr >= _inputEnd) {
            if (_closed) {
                return null;
            }
            // note: if so, do not even bother changing state
            if (_endOfInput) { // except for this special case
                // End-of-input within (possibly...) started token is bit complicated,
                // so offline
                if (_currToken == JsonToken.NOT_AVAILABLE) {
                    return _finishTokenWithEOF();
                }
                return _eofAsNextToken();
            }
            return JsonToken.NOT_AVAILABLE;
        }
        // in the middle of tokenization?
        if (_currToken == JsonToken.NOT_AVAILABLE) {
            return _finishToken();
        }

        // No: fresh new token; may or may not have existing one
        _numTypesValid = NR_UNKNOWN;
        _tokenInputTotal = _currInputProcessed + (_inputPtr - _currBufferStart);

        // also: clear any data retained so far
        _binaryValue = null;
        int ch = getNextUnsignedByteFromBuffer();

        switch (_majorState) {
        case MAJOR_INITIAL:
            return _startDocument(ch);

        case MAJOR_ROOT:
            return _startValue(ch);

        case MAJOR_OBJECT_PROPERTY_FIRST: // expect property-name or end-object
            return _startName(ch);
        case MAJOR_OBJECT_PROPERTY_NEXT: // expect comma + property-name or end-object
            return _startNameAfterComma(ch);

        case MAJOR_OBJECT_VALUE: // expect colon, followed by value
            return _startValueExpectColon(ch);

        case MAJOR_ARRAY_ELEMENT_FIRST: // expect value or end-array
            return _startValue(ch);

        case MAJOR_ARRAY_ELEMENT_NEXT: // expect leading comma + value or end-array
            return _startValueExpectComma(ch);

        default:
        }
        VersionUtil.throwInternal();
        return null;
    }

    /**
     * @return next signed byte from the buffer
     * @since v2.14
     */
    protected abstract byte getNextSignedByteFromBuffer();

    /**
     * @return next unsigned byte from the buffer
     * @since v2.14
     */
    protected abstract int getNextUnsignedByteFromBuffer();

    /**
     * @param ptr pointer to byte that is required
     * @return byte from the buffer at the given pointer
     * @since v2.14
     */
    protected abstract byte getByteFromBuffer(final int ptr);

    /**
     * @param ptr pointer to byte that is required
     * @return unsigned byte from the buffer at the given pointer
     * @since 3.4
     */
    protected final int getUnsignedByteFromBuffer(final int ptr) {
        return getByteFromBuffer(ptr) & 0xFF;
    }

    /**
     * Method called when decoding of a token has been started, but not yet completed due
     * to missing input; method is to continue decoding due to at least one more byte
     * being made available to decode.
     *
     * @return Token decoded, if complete; {@link JsonToken#NOT_AVAILABLE} if not
     *
     * @throws JacksonException (generally {@link tools.jackson.core.exc.StreamReadException}) for decoding problems
     */
    protected final JsonToken _finishToken() throws JacksonException
    {
        // NOTE: caller ensures there's input available...
        switch (_minorState) {
        case MINOR_ROOT_BOM:
            return _finishBOM(_pending32);
        case MINOR_PROPERTY_LEADING_WS:
            return _startName(getNextUnsignedByteFromBuffer());
        case MINOR_PROPERTY_LEADING_COMMA:
            return _startNameAfterComma(getNextUnsignedByteFromBuffer());

        // Property name states
        case MINOR_PROPERTY_NAME:
            return _parseEscapedName(_quadLength,  _pending32, _pendingBytes);
        case MINOR_PROPERTY_NAME_ESCAPE:
            return _finishPropertyWithEscape();
        case MINOR_PROPERTY_APOS_NAME:
            return _finishAposName(_quadLength,  _pending32, _pendingBytes);
        case MINOR_PROPERTY_UNQUOTED_NAME:
            return _finishUnquotedName(_quadLength,  _pending32, _pendingBytes);

        // Value states

        case MINOR_VALUE_LEADING_WS:
            return _startValue(getNextUnsignedByteFromBuffer());
        case MINOR_VALUE_WS_AFTER_COMMA:
            return _startValueAfterComma(getNextUnsignedByteFromBuffer());
        case MINOR_VALUE_EXPECTING_COMMA:
            return _startValueExpectComma(getNextUnsignedByteFromBuffer());
        case MINOR_VALUE_EXPECTING_COLON:
            return _startValueExpectColon(getNextUnsignedByteFromBuffer());

        case MINOR_VALUE_TOKEN_NULL:
            return _finishKeywordToken("null", _pending32, JsonToken.VALUE_NULL);
        case MINOR_VALUE_TOKEN_TRUE:
            return _finishKeywordToken("true", _pending32, JsonToken.VALUE_TRUE);
        case MINOR_VALUE_TOKEN_FALSE:
            return _finishKeywordToken("false", _pending32, JsonToken.VALUE_FALSE);
        case MINOR_VALUE_TOKEN_NON_STD:
            return _finishNonStdToken(_nonStdTokenType, _pending32);

        case MINOR_NUMBER_PLUS:
            return _finishNumberPlus(getNextUnsignedByteFromBuffer());
        case MINOR_NUMBER_MINUS:
            return _finishNumberMinus(getNextUnsignedByteFromBuffer());
        case MINOR_NUMBER_ZERO:
            return _finishNumberLeadingZeroes();
        case MINOR_NUMBER_MINUSZERO:
            return _finishNumberLeadingNegZeroes();
        case MINOR_NUMBER_PLUSZERO:
            return _finishNumberLeadingPosZeroes();
        case MINOR_NUMBER_INTEGER_DIGITS:
            return _finishNumberIntegralPart(_textBuffer.getBufferWithoutReset(),
                    _textBuffer.getCurrentSegmentSize());
        case MINOR_NUMBER_FRACTION_DIGITS:
            return _finishFloatFraction();
        case MINOR_NUMBER_EXPONENT_MARKER:
            return _finishFloatExponent(true, getNextUnsignedByteFromBuffer());
        case MINOR_NUMBER_EXPONENT_DIGITS:
            return _finishFloatExponent(false, getNextUnsignedByteFromBuffer());

        // [core#707] JSON5 hex resumption
        case MINOR_NUMBER_HEX_PREFIX:
            return _finishHexDigits(true);
        case MINOR_NUMBER_HEX_DIGITS:
            return _finishHexDigits(false);

        case MINOR_VALUE_STRING:
            return _finishRegularString();
        case MINOR_VALUE_STRING_UTF8_2:
            _textBuffer.append((char) _decodeUTF8_2(_pending32, getNextSignedByteFromBuffer(), _inputPtr));
            if (_minorStateAfterSplit == MINOR_VALUE_APOS_STRING) {
                return _finishAposString();
            }
            return _finishRegularString();
        case MINOR_VALUE_STRING_UTF8_3:
            if (!_decodeSplitUTF8_3(_pending32, _pendingBytes, getNextSignedByteFromBuffer())) {
                return _updateTokenToNA();
            }
            if (_minorStateAfterSplit == MINOR_VALUE_APOS_STRING) {
                return _finishAposString();
            }
            return _finishRegularString();
        case MINOR_VALUE_STRING_UTF8_4:
            if (!_decodeSplitUTF8_4(_pending32, _pendingBytes, getNextSignedByteFromBuffer())) {
                return _updateTokenToNA();
            }
            if (_minorStateAfterSplit == MINOR_VALUE_APOS_STRING) {
                return _finishAposString();
            }
            return _finishRegularString();

        case MINOR_VALUE_STRING_ESCAPE:
            {
                int c = _decodeSplitEscaped(_quoted32, _quotedDigits);
                if (c < 0) {
                    return _updateTokenToNA();
                }
                _textBuffer.append((char) c);
            }
            if (_minorStateAfterSplit == MINOR_VALUE_APOS_STRING) {
                return _finishAposString();
            }
            return _finishRegularString();

        case MINOR_VALUE_APOS_STRING:
            return _finishAposString();

        case MINOR_VALUE_TOKEN_ERROR: // case of "almost token", just need tokenize for error
            return _finishErrorToken();

        // Comments

        case MINOR_COMMENT_LEADING_SLASH:
            return _startSlashComment(_pending32);
        case MINOR_COMMENT_CLOSING_ASTERISK:
            return _finishCComment(_pending32, true, _pendingBytes);
        case MINOR_COMMENT_C:
            return _finishCComment(_pending32, false, _pendingBytes);
        case MINOR_COMMENT_CPP:
        case MINOR_COMMENT_YAML:
            return _resumeLineComment(_pending32, _minorState, _pendingBytes);
        }
        VersionUtil.throwInternal();
        return null;
    }

    /**
     * Method similar to {@link #_finishToken}, but called when no more input is
     * available, and end-of-input has been detected. This is usually problem
     * case, but not always: root-level values may be properly terminated by
     * this, and similarly trailing white-space may have been skipped.
     *
     * @return Token decoded, if complete; {@link JsonToken#NOT_AVAILABLE} if not
     *
     * @throws JacksonException (generally {@link tools.jackson.core.exc.StreamReadException}) for decoding problems
     */
    protected final JsonToken _finishTokenWithEOF() throws JacksonException
    {
        // NOTE: caller ensures there's input available...
        JsonToken t = _currToken;
        switch (_minorState) {
        case MINOR_ROOT_BOM:
            if (_pending32 == 3) { // full BOM, no content: same as empty content
                return _eofAsNextToken();
            }
            _reportInvalidEOF(" in UTF-8 BOM", JsonToken.NOT_AVAILABLE);
            return null; // never gets here
        // Between tokens within Object/Array: reports missing close marker
        case MINOR_PROPERTY_LEADING_WS:
        case MINOR_PROPERTY_LEADING_COMMA:
        case MINOR_VALUE_EXPECTING_COMMA:
        case MINOR_VALUE_EXPECTING_COLON:
        case MINOR_VALUE_WS_AFTER_COMMA:
            return _eofAsNextToken();
        case MINOR_PROPERTY_NAME:
        case MINOR_PROPERTY_APOS_NAME:
        case MINOR_PROPERTY_UNQUOTED_NAME:
            _reportInvalidEOF(" in property name", JsonToken.PROPERTY_NAME);
            return null; // never gets here
        case MINOR_PROPERTY_NAME_ESCAPE:
            _reportInvalidEOF(" in character escape sequence", JsonToken.PROPERTY_NAME);
            return null; // never gets here
        case MINOR_VALUE_STRING:
        case MINOR_VALUE_APOS_STRING:
        case MINOR_VALUE_STRING_UTF8_2:
        case MINOR_VALUE_STRING_UTF8_3:
        case MINOR_VALUE_STRING_UTF8_4:
            _reportInvalidEOFInValue(JsonToken.VALUE_STRING);
            return null; // never gets here
        case MINOR_VALUE_STRING_ESCAPE:
            _reportInvalidEOF(" in character escape sequence", JsonToken.VALUE_STRING);
            return null; // never gets here
        case MINOR_VALUE_LEADING_WS: // finished at token boundary; probably fine
            return _eofAsNextToken();
        case MINOR_VALUE_TOKEN_NULL:
            return _finishKeywordTokenWithEOF("null", _pending32, JsonToken.VALUE_NULL);
        case MINOR_VALUE_TOKEN_TRUE:
            return _finishKeywordTokenWithEOF("true", _pending32, JsonToken.VALUE_TRUE);
        case MINOR_VALUE_TOKEN_FALSE:
            return _finishKeywordTokenWithEOF("false", _pending32, JsonToken.VALUE_FALSE);
        case MINOR_VALUE_TOKEN_NON_STD:
            return _finishNonStdTokenWithEOF(_nonStdTokenType, _pending32);
        case MINOR_VALUE_TOKEN_ERROR: // case of "almost token", just need to tokenize for error
            return _finishErrorTokenWithEOF();

        // Number-parsing states; valid stopping points, more explicit errors
        case MINOR_NUMBER_ZERO:
            return _numberCompleteZero("0");
        case MINOR_NUMBER_MINUSZERO:
            return _numberCompleteZero("-0");
        case MINOR_NUMBER_PLUSZERO:
            return _numberCompleteZero("+0");
        case MINOR_NUMBER_INTEGER_DIGITS:
            // Fine: just need to ensure we have value fully defined
            {
                int len = _textBuffer.getCurrentSegmentSize();
                // sign ('-', or '+' if retained) not part of integer length
                if (_numberNegative || (_textBuffer.getBufferWithoutReset()[0] == '+')) {
                    --len;
                }
                _setIntLength(len);
            }
            return _valueCompleteNumber(JsonToken.VALUE_NUMBER_INT);

        case MINOR_NUMBER_FRACTION_DIGITS:
            // 09-Oct-2026, tatu: [core#1746] input may end right after decimal point
            if (_missingFractionDigits(_fractLength, _intLength)) {
                _reportInvalidEOF(": Decimal point not followed by a digit", JsonToken.VALUE_NUMBER_FLOAT);
            }
            _expLength = 0;
            return _valueCompleteNumber(JsonToken.VALUE_NUMBER_FLOAT);
        case MINOR_NUMBER_EXPONENT_DIGITS:
            if (_expLength == 0) {
                _reportInvalidEOF(": was expecting digits after exponent marker", JsonToken.VALUE_NUMBER_FLOAT);
            }
            return _valueCompleteNumber(JsonToken.VALUE_NUMBER_FLOAT);

        case MINOR_NUMBER_PLUS:
        case MINOR_NUMBER_MINUS:
            _reportInvalidEOFInValue(JsonToken.VALUE_NUMBER_INT);
            return null; // never gets here
        case MINOR_NUMBER_EXPONENT_MARKER:
            _reportInvalidEOF(": was expecting fraction after exponent marker", JsonToken.VALUE_NUMBER_FLOAT);

        // [core#707] JSON5 hex EOF handling
        case MINOR_NUMBER_HEX_PREFIX:
            _reportInvalidEOF(": expected at least one hexadecimal digit after '0x'/'0X' prefix",
                    JsonToken.VALUE_NUMBER_INT);
        case MINOR_NUMBER_HEX_DIGITS:
            // Suspended with at least one hex digit accumulated; finalize.
            return _completeHexNumber();

            // How about comments?
            // Inside C-comments; not legal

        case MINOR_COMMENT_LEADING_SLASH:
            _reportInvalidEOF(" in a comment", JsonToken.NOT_AVAILABLE);
            return null; // never gets here
        case MINOR_COMMENT_CLOSING_ASTERISK:
        case MINOR_COMMENT_C:
            _reportInvalidEOF(": was expecting closing '*/' for comment", JsonToken.NOT_AVAILABLE);

        case MINOR_COMMENT_CPP:
        case MINOR_COMMENT_YAML:
            // within C++/YAML comments, ok, as long as major state agrees...
            return _eofAsNextToken();

        default:
        }
        _reportInvalidEOF(": was expecting rest of token (internal state: "+_minorState+")", _currToken);
        return t; // never gets here
    }

    /*
    /**********************************************************************
    /* Second-level decoding, root level
    /**********************************************************************
     */

    private final JsonToken _startDocument(int ch) throws JacksonException
    {
        ch &= 0xFF;

        // Very first byte: could be BOM (but not after BOM or leading white space)
        if ((ch == 0xEF) && (_minorState == 0)) {
            return _finishBOM(1);
        }

        // 09-Oct-2026, tatu: leading white space (incl. RS, if enabled) and comments
        //   handled same as before any other root value
        JsonToken t = _startValue(ch);
        if ((t == JsonToken.NOT_AVAILABLE) && (_minorState == MINOR_VALUE_LEADING_WS)) {
            return _suspendLeadingWS();
        }
        return t;
    }

    // Called when input runs out after white space/comments at start of document:
    // as nothing returned yet, keep "no current token" (even if BOM or comment was
    // split), and report end-of-input right away if known
    private final JsonToken _suspendLeadingWS() throws JacksonException
    {
        if (_endOfInput) {
            return _eofAsNextToken();
        }
        _currToken = null;
        return JsonToken.NOT_AVAILABLE;
    }

    private final JsonToken _finishBOM(int bytesHandled) throws JacksonException
    {
        // public final static byte UTF8_BOM_1 = (byte) 0xEF;
        // public final static byte UTF8_BOM_2 = (byte) 0xBB;
        // public final static byte UTF8_BOM_3 = (byte) 0xBF;

        while (_inputPtr < _inputEnd) {
            int ch = getNextUnsignedByteFromBuffer();
            switch (bytesHandled) {
            case 3:
                // got it all; go back to "start document" handling, with minor
                // state indicating BOM is done (no second BOM allowed)
                _currInputProcessed -= 3;
                _minorState = MINOR_ROOT_BOM;
                return _startDocument(ch);
            case 2:
                if (ch != 0xBF) {
                    _reportError("Unexpected byte 0x%02x following 0xEF 0xBB; should get 0xBF as third byte of UTF-8 BOM", ch);
                }
                break;
            case 1:
                if (ch != 0xBB) {
                    _reportError("Unexpected byte 0x%02x following 0xEF; should get 0xBB as second byte UTF-8 BOM", ch);
                }
                break;
            }
            ++bytesHandled;
        }
        _pending32 = bytesHandled;
        _minorState = MINOR_ROOT_BOM;
        if (_endOfInput) {
            return _finishTokenWithEOF();
        }
        return _updateTokenToNA();
    }

    /*
    /**********************************************************************
    /* Second-level decoding, primary field name decoding
    /**********************************************************************
     */

    /**
     * Method that handles initial token type recognition for token
     * that has to be either PROPERTY_NAME or END_OBJECT.
     */
    private final JsonToken _startName(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch);
            if (ch <= 0) {
                _minorState = MINOR_PROPERTY_LEADING_WS;
                return _currToken;
            }
        }
        _updateTokenLocation();
        if (ch != INT_QUOTE) {
            if (ch == INT_RCURLY) {
                // 17-Nov-2026, ubeddulla: [core#1831] also resumed here after a comma, if
                //   input ended (or white space/comment followed) right after it: then '}'
                //   is a trailing comma
                if ((_streamReadContext.currentName() == null)
                        || (_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                    return _closeObjectScope();
                }
            }
            return _handleOddName(ch);
        }
        // First: can we optimize out bounds checks?
        if ((_inputPtr + 13) <= _inputEnd) { // Need up to 12 chars, plus one trailing (quote)
            String n = _fastParseName();
            if (n != null) {
                return _fieldComplete(n);
            }
        }
        return _parseEscapedName(0, 0, 0);
    }

    private final JsonToken _startNameAfterComma(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch); // will skip through all available ws (and comments)
            if (ch <= 0) {
                _minorState = MINOR_PROPERTY_LEADING_COMMA;
                return _currToken;
            }
        }
        if (ch != INT_COMMA) { // either comma, separating entries, or closing right curly
            if (ch == INT_RCURLY) {
                return _closeObjectScope();
            }
            if (ch == INT_HASH) {
                return _finishHashComment(MINOR_PROPERTY_LEADING_COMMA);
            }
            if (ch == INT_SLASH) {
                return _startSlashComment(MINOR_PROPERTY_LEADING_COMMA);
            }
            _reportUnexpectedChar(ch, "was expecting comma to separate "+_streamReadContext.typeDesc()+" entries");
        }
        int ptr = _inputPtr;
        if (ptr >= _inputEnd) {
            _minorState = MINOR_PROPERTY_LEADING_WS;
            return _updateTokenToNA();
        }
        ch = getUnsignedByteFromBuffer(ptr);
        _inputPtr = ptr+1;
        if (ch <= 0x0020) {
            ch = _skipWS(ch);
            if (ch <= 0) {
                _minorState = MINOR_PROPERTY_LEADING_WS;
                return _currToken;
            }
        }
        _updateTokenLocation();
        if (ch != INT_QUOTE) {
            if (ch == INT_RCURLY) {
                if ((_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                    return _closeObjectScope();
                }
            }
            return _handleOddName(ch);
        }
        // First: can we optimize out bounds checks?
        if ((_inputPtr + 13) <= _inputEnd) { // Need up to 12 chars, plus one trailing (quote)
            String n = _fastParseName();
            if (n != null) {
                return _fieldComplete(n);
            }
        }
        return _parseEscapedName(0, 0, 0);
    }

    /*
    /**********************************************************************
    /* Second-level decoding, value decoding
    /**********************************************************************
     */

    /**
     * Helper method called to detect type of a value token (at any level), and possibly
     * decode it if contained in input buffer.
     * Value may be preceded by leading white-space, but no separator (comma).
     */
    private final JsonToken _startValue(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch);
            if (ch <= 0) {
                _minorState = MINOR_VALUE_LEADING_WS;
                return _currToken;
            }
        }
        _updateTokenLocation();
        // 17-Sep-2019, tatu: [core#563] Need to call this to update index within array
        _streamReadContext.expectComma();

        if (ch == INT_QUOTE) {
            return _startString();
        }
        switch (ch) {
        case '#':
            return _finishHashComment(MINOR_VALUE_LEADING_WS);
        case '+':
            return _startPositiveNumber();
        case '-':
            return _startNegativeNumber();
        case '/': // c/c++ comments
            return _startSlashComment(MINOR_VALUE_LEADING_WS);

        // Should we have separate handling for plus? Although
        // it is not allowed per se, it may be erroneously used,
        // and could be indicate by a more specific error message.

        case '.': // [core#611]
            return _startValueWithPeriod();

        case '0':
            return _startNumberLeadingZero();
        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            return _startPositiveNumber(ch);
        case 'f':
            return _startFalseToken();
        case 'n':
            return _startNullToken();
        case 't':
            return _startTrueToken();
        case '[':
            return _startArrayScope();
        case INT_RBRACKET:
            return _closeArrayScope();
        case '{':
            return _startObjectScope();
        case INT_RCURLY:
            // 17-Nov-2026, ubeddulla: [core#1831] also resumed here after a colon, if
            //   input ended (or white space/comment followed) right after it: then value
            //   is missing
            if (_streamReadContext.inObject()) {
                break;
            }
            return _closeObjectScope();
        default:
        }
        return _startUnexpectedValue(false, ch);
    }

    // Helper method called to parse token that is either a value token in array
    // or end-array marker
    private final JsonToken _startValueExpectComma(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch); // will skip through all available ws (and comments)
            if (ch <= 0) {
                _minorState = MINOR_VALUE_EXPECTING_COMMA;
                return _currToken;
            }
        }
        if (ch != INT_COMMA) {
            if (ch == INT_RBRACKET) {
                return _closeArrayScope();
            }
            if (ch == INT_RCURLY){
                return _closeObjectScope();
            }
            if (ch == INT_SLASH) {
                return _startSlashComment(MINOR_VALUE_EXPECTING_COMMA);
            }
            if (ch == INT_HASH) {
                return _finishHashComment(MINOR_VALUE_EXPECTING_COMMA);
            }
            _reportUnexpectedChar(ch, "was expecting comma to separate "+_streamReadContext.typeDesc()+" entries");
        }

        // 17-Sep-2019, tatu: [core#563] Need to call this to update index within array
        _streamReadContext.expectComma();

        int ptr = _inputPtr;
        if (ptr >= _inputEnd) {
            _minorState = MINOR_VALUE_WS_AFTER_COMMA;
            return _updateTokenToNA();
        }
        ch = getUnsignedByteFromBuffer(ptr);
        _inputPtr = ptr+1;
        if (ch <= 0x0020) {
            ch = _skipWS(ch);
            if (ch <= 0) {
                _minorState = MINOR_VALUE_WS_AFTER_COMMA;
                return _currToken;
            }
        }
        _updateTokenLocation();
        if (ch == INT_QUOTE) {
            return _startString();
        }
        switch (ch) {
        case '#':
            return _finishHashComment(MINOR_VALUE_WS_AFTER_COMMA);
        case '+':
            return _startPositiveNumber();
        case '-':
            return _startNegativeNumber();
        case '.': // [core#611], [core#1746]
            return _startValueWithPeriod();
        case '/':
            return _startSlashComment(MINOR_VALUE_WS_AFTER_COMMA);

        // Should we have separate handling for plus? Although
        // it is not allowed per se, it may be erroneously used,
        // and could be indicate by a more specific error message.
        case '0':
            return _startNumberLeadingZero();

        case '1':
        case '2': case '3':
        case '4': case '5':
        case '6': case '7':
        case '8': case '9':
            return _startPositiveNumber(ch);
        case 'f':
            return _startFalseToken();
        case 'n':
            return _startNullToken();
        case 't':
            return _startTrueToken();
        case '[':
            return _startArrayScope();
        case INT_RBRACKET:
            // Was that a trailing comma?
            if ((_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                return _closeArrayScope();
            }
            break;
        case '{':
            return _startObjectScope();
        case INT_RCURLY:
            // Was that a trailing comma?
            if ((_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                return _closeObjectScope();
            }
            break;
        default:
        }
        return _startUnexpectedValue(true, ch);
    }

    // Helper method called to detect type of a value token (at any level), and possibly
    // decode it if contained in input buffer.
    // Value MUST be preceded by a semi-colon (which may be surrounded by white-space)
    private final JsonToken _startValueExpectColon(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch); // will skip through all available ws (and comments)
            if (ch <= 0) {
                _minorState = MINOR_VALUE_EXPECTING_COLON;
                return _currToken;
            }
        }
        if (ch != INT_COLON) {
            if (ch == INT_SLASH) {
                return _startSlashComment(MINOR_VALUE_EXPECTING_COLON);
            }
            if (ch == INT_HASH) {
                return _finishHashComment(MINOR_VALUE_EXPECTING_COLON);
            }
            // cannot omit colon here
            _reportUnexpectedChar(ch, "was expecting a colon to separate field name and value");
        }
        int ptr = _inputPtr;
        if (ptr >= _inputEnd) {
            _minorState = MINOR_VALUE_LEADING_WS;
            return _updateTokenToNA();
        }
        ch = getUnsignedByteFromBuffer(ptr);
        _inputPtr = ptr+1;
        if (ch <= 0x0020) {
            ch = _skipWS(ch); // will skip through all available ws (and comments)
            if (ch <= 0) {
                _minorState = MINOR_VALUE_LEADING_WS;
                return _currToken;
            }
        }
        _updateTokenLocation();
        if (ch == INT_QUOTE) {
            return _startString();
        }
        switch (ch) {
        case '#':
            return _finishHashComment(MINOR_VALUE_LEADING_WS);
        case '+':
            return _startPositiveNumber();
        case '-':
            return _startNegativeNumber();
        case '.': // [core#611], [core#1746]
            return _startValueWithPeriod();
        case '/':
            return _startSlashComment(MINOR_VALUE_LEADING_WS);

        // Should we have separate handling for plus? Although
        // it is not allowed per se, it may be erroneously used,
        // and could be indicate by a more specific error message.
        case '0':
            return _startNumberLeadingZero();

        case '1':
        case '2': case '3':
        case '4': case '5':
        case '6': case '7':
        case '8': case '9':
            return _startPositiveNumber(ch);
        case 'f':
            return _startFalseToken();
        case 'n':
            return _startNullToken();
        case 't':
            return _startTrueToken();
        case '[':
            return _startArrayScope();
        case '{':
            return _startObjectScope();
        default:
        }
        return _startUnexpectedValue(false, ch);
    }

    // Method called when we have already gotten a comma (i.e. not the first value)
    private final JsonToken _startValueAfterComma(int ch) throws JacksonException
    {
        // First: any leading white space?
        if (ch <= 0x0020) {
            ch = _skipWS(ch);
            if (ch <= 0) {
                _minorState = MINOR_VALUE_WS_AFTER_COMMA;
                return _currToken;
            }
        }
        _updateTokenLocation();
        if (ch == INT_QUOTE) {
            return _startString();
        }
        switch (ch) {
        case '#':
            return _finishHashComment(MINOR_VALUE_WS_AFTER_COMMA);
        case '+':
            return _startPositiveNumber();
        case '-':
            return _startNegativeNumber();
        case '.': // [core#611], [core#1746]
            return _startValueWithPeriod();
        case '/':
            return _startSlashComment(MINOR_VALUE_WS_AFTER_COMMA);

        // Should we have separate handling for plus? Although
        // it is not allowed per se, it may be erroneously used,
        // and could be indicate by a more specific error message.
        case '0':
            return _startNumberLeadingZero();
        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            return _startPositiveNumber(ch);
        case 'f':
            return _startFalseToken();
        case 'n':
            return _startNullToken();
        case 't':
            return _startTrueToken();
        case '[':
            return _startArrayScope();
        case INT_RBRACKET:
            // Was that a trailing comma?
            if ((_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                return _closeArrayScope();
            }
            break;
        case '{':
            return _startObjectScope();
        case INT_RCURLY:
            // Was that a trailing comma?
            if ((_formatReadFeatures & FEAT_MASK_TRAILING_COMMA) != 0) {
                return _closeObjectScope();
            }
            break;
        default:
        }
        return _startUnexpectedValue(true, ch);
    }

    protected JsonToken _startUnexpectedValue(boolean leadingComma, int ch) throws JacksonException
    {
        switch (ch) {
        case INT_RBRACKET:
            if (!_streamReadContext.inArray()) {
                break;
            }
            // fall through
        case ',':
            // 28-Mar-2016: [core#116]: If Feature.ALLOW_MISSING_VALUES is enabled
            //   we may allow "missing values", that is, encountering a trailing
            //   comma or closing marker where value would be expected
            // 11-May-2020, tatu: [core#616] No commas in root level
            if (!_streamReadContext.inRoot()) {
                if ((_formatReadFeatures & FEAT_MASK_ALLOW_MISSING) != 0) {
                    --_inputPtr;
                    return _valueComplete(JsonToken.VALUE_NULL);
                }
            }
            // fall through
        case INT_RCURLY:
            // Error: neither is valid at this point; valid closers have
            // been handled earlier
            break;
        case '\'':
            if ((_formatReadFeatures & FEAT_MASK_ALLOW_SINGLE_QUOTES) != 0) {
                return _startAposString();
            }
            break;
        case '+':
            return _finishNonStdToken(NON_STD_TOKEN_PLUS_INFINITY, 1);
        case 'N':
            return _finishNonStdToken(NON_STD_TOKEN_NAN, 1);
        case 'I':
            return _finishNonStdToken(NON_STD_TOKEN_INFINITY, 1);
        }
        // 09-Oct-2026, tatu: [core#1748] Decode multi-byte UTF-8 char, as blocking parsers do
        if (ch > 0x7F) {
            ch = _decodeCharForError(ch);
        }
        // !!! TODO: maybe try to collect more information for better diagnostics
        _reportUnexpectedChar(ch, "expected a valid value "+_validJsonValueList());
        return null;
    }

    /*
    /**********************************************************************
    /* Second-level decoding, skipping white-space, comments
    /**********************************************************************
     */

    private final int _skipWS(int ch) throws JacksonException
    {
        do {
            if (ch != INT_SPACE) {
                if (ch == INT_LF) {
                    ++_currInputRow;
                    _currInputRowStart = _inputPtr;
                } else if (ch == INT_CR) {
                    ++_currInputRowAlt;
                    _currInputRowStart = _inputPtr;
                } else if (ch != INT_TAB && !_isAllowedCtrlCharRS(ch)) {
                    _reportInvalidSpace(ch);
                }
            }
            if (_inputPtr >= _inputEnd) {
                _updateTokenToNA();
                return 0;
            }
            ch = getNextUnsignedByteFromBuffer();
        } while (ch <= 0x0020);
        return ch;
    }

    // 09-Oct-2026, tatu: comment handling methods skip the comment and only then
    //   continue via _startAfterComment(), which loops over any following white space
    //   and comments: so consecutive comments do not lead to excessive recursion

    private final JsonToken _startSlashComment(int fromMinorState) throws JacksonException
    {
        if (!_skipSlashComment(fromMinorState)) {
            return _updateTokenToNA();
        }
        return _startAfterComment(fromMinorState);
    }

    private final JsonToken _finishHashComment(int fromMinorState) throws JacksonException
    {
        if (!_skipHashComment(fromMinorState)) {
            return _updateTokenToNA();
        }
        return _startAfterComment(fromMinorState);
    }

    // Resumption only: comment feature already verified when comment started
    private final JsonToken _resumeLineComment(int fromMinorState, int commentState,
            int utf8Lead) throws JacksonException
    {
        if (!_skipLineComment(fromMinorState, commentState, utf8Lead)) {
            return _updateTokenToNA();
        }
        return _startAfterComment(fromMinorState);
    }

    private final JsonToken _finishCComment(int fromMinorState, boolean gotStar,
            int utf8Lead) throws JacksonException
    {
        if (!_skipCComment(fromMinorState, gotStar, utf8Lead)) {
            return _updateTokenToNA();
        }
        return _startAfterComment(fromMinorState);
    }

    // @return True if comment was fully skipped; false if input ran out (state saved)
    private final boolean _skipSlashComment(int fromMinorState) throws JacksonException
    {
        if ((_formatReadFeatures & FEAT_MASK_ALLOW_JAVA_COMMENTS) == 0) {
            _reportUnexpectedChar('/', "maybe a (non-standard) comment? (not recognized as one since Feature 'ALLOW_COMMENTS' not enabled for parser)");
        }

        // After that, need to verify if we have c/c++ comment
        if (_inputPtr >= _inputEnd) {
            _pending32 = fromMinorState;
            _minorState = MINOR_COMMENT_LEADING_SLASH;
            return false;
        }
        int ch = getNextSignedByteFromBuffer();
        if (ch == INT_ASTERISK) { // c-style
            return _skipCComment(fromMinorState, false, 0);
        }
        if (ch == INT_SLASH) { // c++-style
            return _skipCppComment(fromMinorState);
        }
        _reportUnexpectedChar(ch & 0xFF, "was expecting either '*' or '/' for a comment");
        return false;
    }

    private final boolean _skipHashComment(int fromMinorState) throws JacksonException
    {
        // Could by-pass this check by refactoring, but for now simplest way...
        if ((_formatReadFeatures & FEAT_MASK_ALLOW_YAML_COMMENTS) == 0) {
            _reportUnexpectedChar('#', "maybe a (non-standard) comment? (not recognized as one since Feature 'ALLOW_YAML_COMMENTS' not enabled for parser)");
        }
        return _skipLineComment(fromMinorState, MINOR_COMMENT_YAML, 0);
    }

    private final boolean _skipCppComment(int fromMinorState) throws JacksonException
    {
        return _skipLineComment(fromMinorState, MINOR_COMMENT_CPP, 0);
    }

    // @param utf8Lead 4-byte UTF-8 lead byte from previous chunk, if any (0 if none)
    private final boolean _skipLineComment(int fromMinorState, int commentState,
            int utf8Lead) throws JacksonException
    {
        while (true) {
            if (_inputPtr >= _inputEnd) {
                _minorState = commentState;
                _pending32 = fromMinorState;
                _pendingBytes = utf8Lead;
                return false;
            }
            int ch = getNextUnsignedByteFromBuffer();
            utf8Lead = (ch < 0x80) ? 0 : _checkUtf8_4InComment(utf8Lead, ch);
            if (ch < 0x020) {
                if (ch == INT_LF) {
                    ++_currInputRow;
                    _currInputRowStart = _inputPtr;
                    return true;
                } else if (ch == INT_CR) {
                    ++_currInputRowAlt;
                    _currInputRowStart = _inputPtr;
                    return true;
                } else if (ch != INT_TAB && !_isAllowedCtrlCharRS(ch)) {
                    _reportInvalidSpace(ch);
                }
            }
        }
    }

    // @param utf8Lead 4-byte UTF-8 lead byte from previous chunk, if any (0 if none)
    private final boolean _skipCComment(int fromMinorState, boolean gotStar,
            int utf8Lead) throws JacksonException
    {
        while (true) {
            if (_inputPtr >= _inputEnd) {
                _minorState = gotStar ? MINOR_COMMENT_CLOSING_ASTERISK : MINOR_COMMENT_C;
                _pending32 = fromMinorState;
                _pendingBytes = utf8Lead;
                return false;
            }
            int ch = getNextUnsignedByteFromBuffer();
            utf8Lead = (ch < 0x80) ? 0 : _checkUtf8_4InComment(utf8Lead, ch);
            if (ch < 0x020) {
                if (ch == INT_LF) {
                    ++_currInputRow;
                    _currInputRowStart = _inputPtr;
                } else if (ch == INT_CR) {
                    ++_currInputRowAlt;
                    _currInputRowStart = _inputPtr;
                } else if (ch != INT_TAB && !_isAllowedCtrlCharRS(ch)) {
                    _reportInvalidSpace(ch);
                }
            } else if (ch == INT_ASTERISK) {
                gotStar = true;
                continue;
            } else if (ch == INT_SLASH) {
                if (gotStar) {
                    return true;
                }
            }
            gotStar = false;
        }
    }

    // 10-Oct-2026, tatu: [core#1753] Comment contents are not otherwise UTF-8 decoded,
    //   but 4-byte sequences are range checked like blocking parsers do
    // @return `ch` if it is a 4-byte UTF-8 lead byte (to check against next byte); 0 if not
    private final int _checkUtf8_4InComment(int utf8Lead, int ch) throws JacksonException
    {
        if ((utf8Lead != 0) && ((ch & 0xC0) == 0x80)) {
            _verifyUtf8_4Range(((utf8Lead & 0x07) << 6) | (ch & 0x3F));
        }
        return ((ch & 0xF8) == 0xF0) ? ch : 0;
    }

    private final JsonToken _startAfterComment(int fromMinorState) throws JacksonException
    {
        final boolean docStart = (fromMinorState == MINOR_VALUE_LEADING_WS)
                && (_majorState == MAJOR_INITIAL);
        int ch;
        // Skip any white space and further comments here, iteratively
        while (true) {
            if (_inputPtr >= _inputEnd) {
                return _suspendAfterComment(fromMinorState, docStart);
            }
            ch = getNextUnsignedByteFromBuffer();
            if (ch <= 0x0020) {
                ch = _skipWS(ch);
                if (ch <= 0) {
                    return _suspendAfterComment(fromMinorState, docStart);
                }
            }
            if (ch == INT_SLASH) {
                if ((_formatReadFeatures & FEAT_MASK_ALLOW_JAVA_COMMENTS) == 0) {
                    break; // let caller report the problem
                }
                if (!_skipSlashComment(fromMinorState)) {
                    return _updateTokenToNA();
                }
            } else if (ch == INT_HASH) {
                if ((_formatReadFeatures & FEAT_MASK_ALLOW_YAML_COMMENTS) == 0) {
                    break; // may be valid for some states, error for others
                }
                if (!_skipHashComment(fromMinorState)) {
                    return _updateTokenToNA();
                }
            } else {
                break;
            }
        }
        if (docStart) {
            _minorState = MINOR_VALUE_LEADING_WS; // to prevent BOM after comment
            return _startDocument(ch);
        }
        switch (fromMinorState) {
        case MINOR_PROPERTY_LEADING_WS:
            return _startName(ch);
        case MINOR_PROPERTY_LEADING_COMMA:
            return _startNameAfterComma(ch);
        case MINOR_VALUE_LEADING_WS:
            return _startValue(ch);
        case MINOR_VALUE_EXPECTING_COMMA:
            return _startValueExpectComma(ch);
        case MINOR_VALUE_EXPECTING_COLON:
            return _startValueExpectColon(ch);
        case MINOR_VALUE_WS_AFTER_COMMA:
            return _startValueAfterComma(ch);
        default:
        }
        VersionUtil.throwInternal();
        return null;
    }

    private final JsonToken _suspendAfterComment(int fromMinorState, boolean docStart)
        throws JacksonException
    {
        _minorState = fromMinorState;
        if (docStart) {
            return _suspendLeadingWS();
        }
        return _updateTokenToNA();
    }

    /*
    /**********************************************************************
    /* Tertiary decoding, simple tokens
    /**********************************************************************
     */

    protected JsonToken _startFalseToken() throws JacksonException
    {
        int ptr = _inputPtr;
        if ((ptr + 4) < _inputEnd) { // yes, can determine efficiently
            if ((getByteFromBuffer(ptr++) == 'a')
                    && (getByteFromBuffer(ptr++) == 'l')
                    && (getByteFromBuffer(ptr++) == 's')
                    && (getByteFromBuffer(ptr++) == 'e')) {
                if (_isKeywordTerminator(getUnsignedByteFromBuffer(ptr))) {
                    _inputPtr = ptr;
                    return _valueComplete(JsonToken.VALUE_FALSE);
                }
            }
        }
        _minorState = MINOR_VALUE_TOKEN_FALSE;
        return _finishKeywordToken("false", 1, JsonToken.VALUE_FALSE);
    }

    protected JsonToken _startTrueToken() throws JacksonException
    {
        int ptr = _inputPtr;
        if ((ptr + 3) < _inputEnd) { // yes, can determine efficiently
            if ((getByteFromBuffer(ptr++) == 'r')
                    && (getByteFromBuffer(ptr++) == 'u')
                    && (getByteFromBuffer(ptr++) == 'e')) {
                if (_isKeywordTerminator(getUnsignedByteFromBuffer(ptr))) {
                    _inputPtr = ptr;
                    return _valueComplete(JsonToken.VALUE_TRUE);
                }
            }
        }
        _minorState = MINOR_VALUE_TOKEN_TRUE;
        return _finishKeywordToken("true", 1, JsonToken.VALUE_TRUE);
    }

    protected JsonToken _startNullToken() throws JacksonException
    {
        int ptr = _inputPtr;
        if ((ptr + 3) < _inputEnd) { // yes, can determine efficiently
            if ((getByteFromBuffer(ptr++) == 'u')
                    && (getByteFromBuffer(ptr++) == 'l')
                    && (getByteFromBuffer(ptr++) == 'l')) {
                if (_isKeywordTerminator(getUnsignedByteFromBuffer(ptr))) {
                    _inputPtr = ptr;
                    return _valueComplete(JsonToken.VALUE_NULL);
                }
            }
        }
        _minorState = MINOR_VALUE_TOKEN_NULL;
        return _finishKeywordToken("null", 1, JsonToken.VALUE_NULL);
    }

    // 30-Nov-2026, akasakariko: [core#1849] As with blocking parsers, a character
    //    that cannot be part of a keyword token (like '[' or '{') terminates it,
    //    instead of failing the whole token as unrecognized
    // 02-Dec-2026, tatu: Called with unsigned byte; bytes 0x80+ (multi-byte UTF-8)
    //    never terminate, so a following non-ASCII char is reported as part of token
    /**
     * @param ch Unsigned byte following a keyword token
     *
     * @return Whether {@code ch} terminates the keyword token
     *
     * @since 3.4
     */
    private boolean _isKeywordTerminator(int ch)
    {
        if (ch < INT_0 || (ch | 0x20) == INT_RCURLY) { //  < '0' || ~ '}]' expected/allowed chars
            return true;
        }
        return (ch < 0x80) && !Character.isJavaIdentifierPart((char) ch);
    }

    protected JsonToken _finishKeywordToken(String expToken, int matched,
                                            JsonToken result) throws JacksonException
    {
        final int end = expToken.length();

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _pending32 = matched;
                return _updateTokenToNA();
            }
            int ch = getUnsignedByteFromBuffer(_inputPtr);
            if (matched == end) { // need to verify trailing separator
                if (_isKeywordTerminator(ch)) {
                    return _valueComplete(result);
                }
                break;
            }
            if (ch != expToken.charAt(matched)) {
                break;
            }
            ++matched;
            ++_inputPtr;
        }
        _minorState = MINOR_VALUE_TOKEN_ERROR;
        _textBuffer.resetWithCopy(expToken, 0, matched);
        return _finishErrorToken();
    }

    protected JsonToken _finishKeywordTokenWithEOF(String expToken, int matched,
            JsonToken result) throws JacksonException
    {
        if (matched == expToken.length()) {
            return _updateToken(result);
        }
        _textBuffer.resetWithCopy(expToken, 0, matched);
        return _finishErrorTokenWithEOF();
    }

    protected JsonToken _finishNonStdToken(int type, int matched) throws JacksonException
    {
        final String expToken = _nonStdToken(type);
        final int end = expToken.length();

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _nonStdTokenType = type;
                _pending32 = matched;
                _minorState = MINOR_VALUE_TOKEN_NON_STD;
                return _updateTokenToNA();
            }
            int ch = getUnsignedByteFromBuffer(_inputPtr);
            if (matched == end) { // need to verify trailing separator
                if (_isKeywordTerminator(ch)) {
                    return _valueNonStdNumberComplete(type);
                }
                break;
            }
            if (ch != expToken.charAt(matched)) {
                break;
            }
            ++matched;
            ++_inputPtr;
        }
        _minorState = MINOR_VALUE_TOKEN_ERROR;
        _textBuffer.resetWithCopy(expToken, 0, matched);
        return _finishErrorToken();
    }

    protected JsonToken _finishNonStdTokenWithEOF(int type, int matched) throws JacksonException
    {
        final String expToken = _nonStdToken(type);
        if (matched == expToken.length()) {
            return _valueNonStdNumberComplete(type);
        }
        _textBuffer.resetWithCopy(expToken, 0, matched);
        return _finishErrorTokenWithEOF();
    }

    protected JsonToken _finishErrorToken() throws JacksonException
    {
        final int maxTokenLength = _ioContext.errorReportConfiguration().getMaxErrorTokenLength();
        while (_inputPtr < _inputEnd) {
            int i = getNextUnsignedByteFromBuffer();

// !!! TODO: Decode UTF-8 characters properly...
//            char c = (char) _decodeCharForError(i);

            // 02-Dec-2026, tatu: [core#1849] Until then, end token at first non-ASCII
            //    byte, instead of including raw bytes as garbled chars
            char ch = (char) i;
            if (i < 0x80 && Character.isJavaIdentifierPart(ch)) {
                // 11-Jan-2016, tatu: note: we will fully consume the character,
                // included or not, so if recovery was possible, it'd be off-by-one...
                _textBuffer.append(ch);
                if (_textBuffer.size() < maxTokenLength) {
                    continue;
                }
            }
            return _reportErrorToken(_textBuffer.contentsAsString());
        }
        return _updateTokenToNA();
    }

    protected JsonToken _finishErrorTokenWithEOF() throws JacksonException
    {
        return _reportErrorToken(_textBuffer.contentsAsString());
    }

    protected JsonToken _reportErrorToken(String actualToken) throws JacksonException
    {
        // [core#1180]: Report error at token start, not current position
        // !!! TODO: Include non-standard ones if enabled
        final String fullMsg = String.format("Unrecognized token '%s': was expecting %s",
                _textBuffer.contentsAsString(), _validJsonTokenList());
        throw _constructReadException(fullMsg, currentTokenLocation());
    }

    // 09-Oct-2026, tatu: As with blocking parsers, root-level number must be
    //    followed by white space (or end-of-input). Called on number completion,
    //    with the byte that ended number pushed back (at `_inputPtr`)
    // [core#1640]: in non-root context (Array/Object) must be followed by white space,
    //    separator, closing bracket/brace or (if enabled) comment; left unconsumed
    private final void _verifySeparatorAfterNumber() throws JacksonException
    {
        if (_inputPtr >= _inputEnd) {
            return;
        }
        int ch = getUnsignedByteFromBuffer(_inputPtr);
        switch (ch) {
        case INT_SPACE:
        case INT_TAB:
        case INT_LF:
        case INT_CR:
            return;
        }
        // RS (JSON Text Sequences) is accepted as white space when enabled
        if (_isAllowedCtrlCharRS(ch)) {
            return;
        }
        final boolean inRoot = _streamReadContext.inRoot();
        if (!inRoot) {
            // [core#1640]: separators, and (if enabled) start of a comment, allowed too
            switch (ch) {
            case INT_COMMA:
            case INT_RBRACKET:
            case INT_RCURLY:
                return;
            case INT_SLASH:
                if (isEnabled(JsonReadFeature.ALLOW_JAVA_COMMENTS)) {
                    return;
                }
                break;
            case INT_HASH:
                if (isEnabled(JsonReadFeature.ALLOW_YAML_COMMENTS)) {
                    return;
                }
                break;
            }
        }
        // as with blocking parsers, consume offending byte for error location
        ++_inputPtr;
        if (!inRoot) {
            if (ch == INT_SLASH) {
                _reportUnexpectedChar(ch, "maybe a (non-standard) comment? (not recognized as one since Feature 'ALLOW_COMMENTS' not enabled for parser)");
            }
            _reportUnexpectedChar(ch, "Expected space, comma or closing bracket/brace after numeric value");
        }
        if (ch > 0x7F) {
            ch = _decodeCharForError(ch);
        }
        _reportMissingRootWS(ch);
    }

    /**
     * Helper method for decoding multi-byte UTF-8 character for error reporting
     * purposes only: caller has already detected a problem, so this method is
     * strictly best-effort and will never fail -- lead byte is returned as-is if
     * the full sequence is not (yet) buffered, or is not valid UTF-8. Also note
     * that unlike blocking parsers we cannot wait for more input just to build a
     * better error message.
     *
     * @param firstByte Lead byte of the character; input pointer is past it
     *
     * @return Decoded character (code point) if decodable; lead byte if not
     */
    // 21-Aug-2026, tatu: [core#1664]
    // 19-Oct-2026, tatu: [core#1787] use shared, validating decoding (see `_decodeUTF8ForError()`)
    private final int _decodeCharForError(int firstByte)
    {
        final byte[] buf = new byte[4];
        buf[0] = (byte) firstByte;
        final int len = 1 + Math.min(Math.max(_utf8ContinuationCount(firstByte & 0xFF), 0),
                _inputEnd - _inputPtr);
        for (int i = 1; i < len; ++i) {
            buf[i] = getByteFromBuffer(_inputPtr + i - 1);
        }
        return _decodeUTF8ForError(buf, 0, len);
    }

    /*
    /**********************************************************************
    /* Second-level decoding, Number decoding
    /**********************************************************************
     */

    // 09-Oct-2026, tatu: [core#1746] Value starting with '.': float if
    //    ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS enabled, otherwise unexpected character
    //    (note: `_startUnexpectedValue()` does not use `leadingComma` for '.')
    private JsonToken _startValueWithPeriod() throws JacksonException
    {
        if (!isEnabled(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)) {
            return _startUnexpectedValue(false, INT_PERIOD);
        }
        return _startFloatThatStartsWithPeriod();
    }

    // [core#611]: allow non-standard floats like ".125"
    protected JsonToken _startFloatThatStartsWithPeriod() throws JacksonException
    {
        _numberNegative = false;
        _intLength = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        return _startFloat(outBuf, 0, INT_PERIOD);
    }

    // Number completion, when the byte that ended number is available: all such
    // completions (except hex numbers) go via these two methods. Numbers ended by
    // end-of-input are instead completed in `_finishTokenWithEOF()` (no separator check needed)
    private JsonToken _numberComplete(JsonToken t) throws JacksonException {
        _verifySeparatorAfterNumber();
        return _valueCompleteNumber(t);
    }

    // 09-Oct-2026, tatu: "-0" retains sign in text, but not in integer-part length
    private JsonToken _numberCompleteZero(String text) throws JacksonException {
        _verifySeparatorAfterNumber();
        JsonToken t = _valueCompleteInt(0, text);
        _intLength = 1;
        return t;
    }

    protected JsonToken _startPositiveNumber(int ch) throws JacksonException
    {
        _numberNegative = false;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = (char) ch;
        // in unlikely event of not having more input, denote location
        if (_inputPtr >= _inputEnd) {
            _minorState = MINOR_NUMBER_INTEGER_DIGITS;
            _textBuffer.setCurrentLength(1);
            return _updateTokenToNA();
        }

        int outPtr = 1;

        ch = getUnsignedByteFromBuffer(_inputPtr);
        while (true) {
            if (ch < INT_0) {
                if (ch == INT_PERIOD) {
                    _setIntLength(outPtr);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            if (ch > INT_9) {
                if ((ch | 0x20) == INT_e) { // ~ 'eE'
                    _setIntLength(outPtr);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            if (outPtr >= outBuf.length) {
                // NOTE: must expand to ensure contents all in a single buffer (to keep
                // other parts of parsing simpler)
                _streamReadConstraints.validateIntegerLength(outPtr);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            if (++_inputPtr >= _inputEnd) {
                _minorState = MINOR_NUMBER_INTEGER_DIGITS;
                _textBuffer.setCurrentLength(outPtr);
                _setIntLength(outPtr);
                return _updateTokenToNA();
            }
            ch = getUnsignedByteFromBuffer(_inputPtr);
        }
        _setIntLength(outPtr);
        _textBuffer.setCurrentLength(outPtr);
        return _numberComplete(JsonToken.VALUE_NUMBER_INT);
    }

    protected JsonToken _startNegativeNumber() throws JacksonException
    {
        _numberNegative = true;
        if (_inputPtr >= _inputEnd) {
            _minorState = MINOR_NUMBER_MINUS;
            return _updateTokenToNA();
        }
        int ch = getNextUnsignedByteFromBuffer();
        if (ch <= INT_0) {
            if (ch == INT_0) {
                return _finishNumberLeadingNegZeroes();
            }
            if (ch == INT_PERIOD && isEnabled(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)) {
                return _startSignedFloatThatStartsWithPeriod(true);
            }
            // One special case: if first char is 0, must not be followed by a digit
            _reportUnexpectedNumberChar(ch, "expected digit (0-9) to follow minus sign, for valid numeric value");
        } else if (ch > INT_9) {
            if (ch == 'I') {
                return _finishNonStdToken(NON_STD_TOKEN_MINUS_INFINITY, 2);
            }
            _reportUnexpectedNumberChar(ch, "expected digit (0-9) to follow minus sign, for valid numeric value");
        }
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = '-';
        outBuf[1] = (char) ch;
        if (_inputPtr >= _inputEnd) {
            _minorState = MINOR_NUMBER_INTEGER_DIGITS;
            _textBuffer.setCurrentLength(2);
            _intLength = 1;
            return _updateTokenToNA();
        }
        ch = getUnsignedByteFromBuffer(_inputPtr);
        int outPtr = 2;

        while (true) {
            if (ch < INT_0) {
                if (ch == INT_PERIOD) {
                    _setIntLength(outPtr-1);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            if (ch > INT_9) {
                if ((ch | 0x20) == INT_e) { // ~ 'eE'
                    _setIntLength(outPtr-1);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            if (outPtr >= outBuf.length) {
                // NOTE: must expand, to ensure contiguous buffer, outPtr is the length
                _streamReadConstraints.validateIntegerLength(outPtr - 1);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            if (++_inputPtr >= _inputEnd) {
                _minorState = MINOR_NUMBER_INTEGER_DIGITS;
                _textBuffer.setCurrentLength(outPtr);
                _setIntLength(outPtr-1);
                return _updateTokenToNA();
            }
            ch = getUnsignedByteFromBuffer(_inputPtr);
        }
        _setIntLength(outPtr-1);
        _textBuffer.setCurrentLength(outPtr);
        return _numberComplete(JsonToken.VALUE_NUMBER_INT);
    }

    protected JsonToken _startPositiveNumber() throws JacksonException
    {
        _numberNegative = false;
        if (_inputPtr >= _inputEnd) {
            _minorState = MINOR_NUMBER_PLUS;
            return _updateTokenToNA();
        }
        int ch = getNextUnsignedByteFromBuffer();
        if (ch <= INT_0) {
            if (ch == INT_0) {
                if (!isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
                    _reportLeadingPlusSignNotAllowed();
                }
                return _finishNumberLeadingPosZeroes();
            }
            if (ch == INT_PERIOD && isEnabled(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)) {
                return _startSignedFloatThatStartsWithPeriod(false);
            }
            // One special case: if first char is 0, must not be followed by a digit
            _reportUnexpectedNumberChar(ch, "expected digit (0-9) to follow plus sign, for valid numeric value");
        } else if (ch > INT_9) {
            if (ch == 'I') {
                return _finishNonStdToken(NON_STD_TOKEN_PLUS_INFINITY, 2);
            }
            _reportUnexpectedNumberChar(ch, "expected digit (0-9) to follow plus sign, for valid numeric value");
        }
        if (!isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
            _reportLeadingPlusSignNotAllowed();
        }
        // [core#784]: '+' retained in text, same as with blocking parsers
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = '+';
        outBuf[1] = (char) ch;
        _intLength = 1;
        return _finishNumberIntegralPart(outBuf, 2);
    }

    // 09-Oct-2026, tatu: [core#1746] signed float like "-.5"; sign and '.' already
    //    consumed. As with blocking parsers, sign retained in text ([core#784])
    private JsonToken _startSignedFloatThatStartsWithPeriod(boolean negative) throws JacksonException
    {
        if (!negative && !isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
            _reportLeadingPlusSignNotAllowed();
        }
        _intLength = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = negative ? '-' : '+';
        return _startFloat(outBuf, 1, INT_PERIOD);
    }

    protected JsonToken _startNumberLeadingZero() throws JacksonException
    {
        // 09-Oct-2026, tatu: must not inherit sign of preceding number
        _numberNegative = false;
        int ptr = _inputPtr;
        if (ptr >= _inputEnd) {
            _minorState = MINOR_NUMBER_ZERO;
            return _updateTokenToNA();
        }

        // While we could call `_finishNumberLeadingZeroes()`, let's try checking
        // the very first char after first zero since the most common case is that
        // there is a separator

        int ch = getUnsignedByteFromBuffer(ptr++);
        // one early check: leading zeroes may or may not be allowed
        if (ch < INT_0) {
            if (ch == INT_PERIOD) {
                _inputPtr = ptr;
                _intLength = 1;
                char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                outBuf[0] = '0';
                return _startFloat(outBuf, 1, ch);
            }
        } else if (ch > INT_9) {
            if ((ch | 0x20) == INT_e) { // ~ 'eE'
                _inputPtr = ptr;
                _intLength = 1;
                char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                outBuf[0] = '0';
                return _startFloat(outBuf, 1, ch);
            }
            // [core#707] JSON5 hexadecimal literal?
            if (ch == 'x' || ch == 'X') {
                _inputPtr = ptr; // consume the 'x'/'X'
                _checkHexNumbersAllowed(ch);
                return _startHexNumber(false, (char) ch);
            }
            // 09-Oct-2026, tatu: As with blocking parsers, anything else ends the number;
            //    reported as missing separator (root) or missing comma (otherwise)
        } else { // leading zero case (zero followed by a digit)
            // leave inputPtr as is (i.e. "push back" digit)
            return _finishNumberLeadingZeroes();
        }
        // leave _inputPtr as-is, to push back byte we checked
        return _numberCompleteZero("0");
    }

    protected JsonToken _finishNumberMinus(int ch) throws JacksonException
    {
        return _finishNumberPlusMinus(ch, true);
    }

    protected JsonToken _finishNumberPlus(int ch) throws JacksonException
    {
        return _finishNumberPlusMinus(ch, false);
    }

    protected JsonToken _finishNumberPlusMinus(final int ch, final boolean negative) throws JacksonException
    {
        if (ch <= INT_0) {
            if (ch == INT_0) {
                if (negative) {
                    return _finishNumberLeadingNegZeroes();
                } else {
                    if (!isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
                        _reportLeadingPlusSignNotAllowed();
                    }
                    return _finishNumberLeadingPosZeroes();
                }
            } else if (ch == INT_PERIOD && isEnabled(JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS)) {
                return _startSignedFloatThatStartsWithPeriod(negative);
            }
            final String message = negative ?
                    "expected digit (0-9) to follow minus sign, for valid numeric value" :
                    "expected digit (0-9) for valid numeric value";
            _reportUnexpectedNumberChar(ch, message);
        } else if (ch > INT_9) {
            if (ch == 'I') {
                final int token = negative ? NON_STD_TOKEN_MINUS_INFINITY : NON_STD_TOKEN_PLUS_INFINITY;
                return _finishNonStdToken(token, 2);
            }
            final String message = negative ?
                    "expected digit (0-9) to follow minus sign, for valid numeric value" :
                    "expected digit (0-9) for valid numeric value";
            _reportUnexpectedNumberChar(ch, message);
        }
        if (!negative && !isEnabled(JsonReadFeature.ALLOW_LEADING_PLUS_SIGN_FOR_NUMBERS)) {
            _reportLeadingPlusSignNotAllowed();
        }
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = negative ? '-' : '+';
        outBuf[1] = (char) ch;
        _intLength = 1;
        return _finishNumberIntegralPart(outBuf, 2);
    }

    protected JsonToken _finishNumberLeadingZeroes() throws JacksonException
    {
        // In general, skip further zeroes (if allowed), look for legal follow-up
        // numeric characters; likely legal separators, or, known illegal (letters).
        while (true) {
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_NUMBER_ZERO;
                return _updateTokenToNA();
            }
            int ch = getNextUnsignedByteFromBuffer();
            if (ch < INT_0) {
                if (ch == INT_PERIOD) {
                    char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                    outBuf[0] = '0';
                    _intLength = 1;
                    return _startFloat(outBuf, 1, ch);
                }
            } else if (ch > INT_9) {
                if ((ch | 0x20) == INT_e) { // ~ 'eE'
                    char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                    outBuf[0] = '0';
                    _intLength = 1;
                    return _startFloat(outBuf, 1, ch);
                }
                // [core#707] JSON5 hexadecimal literal?
                if (ch == 'x' || ch == 'X') {
                    _checkHexNumbersAllowed(ch);
                    return _startHexNumber(false, (char) ch);
                }
                // 09-Oct-2026, tatu: As with blocking parsers, anything else ends the number;
                //    reported as missing separator (root) or missing comma (otherwise)
            } else { // Number between 0 and 9
                // although not guaranteed, seems likely valid separator (white space,
                // comma, end bracket/curly); next time token needed will verify
                if ((_formatReadFeatures & FEAT_MASK_LEADING_ZEROS) == 0) {
                    _reportInvalidNumber("Leading zeroes not allowed");
                }
                if (ch == INT_0) { // coalesce multiple leading zeroes into just one
                    continue;
                }
                char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                // trim out leading zero
                outBuf[0] = (char) ch;
                _intLength = 1;
                return _finishNumberIntegralPart(outBuf, 1);
            }
            --_inputPtr;
            return _numberCompleteZero("0");
        }
    }

    protected JsonToken _finishNumberLeadingNegZeroes() throws JacksonException {
        return _finishNumberLeadingPosNegZeroes(true);
    }

    protected JsonToken _finishNumberLeadingPosZeroes() throws JacksonException {
        return _finishNumberLeadingPosNegZeroes(false);
    }

    protected JsonToken _finishNumberLeadingPosNegZeroes(final boolean negative) throws JacksonException {
        // In general, skip further zeroes (if allowed), look for legal follow-up
        // numeric characters; likely legal separators, or, known illegal (letters).
        while (true) {
            if (_inputPtr >= _inputEnd) {
                // Use MINOR_NUMBER_PLUSZERO for explicit-plus paths so the sign is
                // preserved on resumption (callers reach here via
                // _finishNumberLeadingPosZeroes / _finishNumberLeadingNegZeroes only).
                _minorState = negative ? MINOR_NUMBER_MINUSZERO : MINOR_NUMBER_PLUSZERO;
                return _updateTokenToNA();
            }
            int ch = getNextUnsignedByteFromBuffer();
            if (ch < INT_0) {
                if (ch == INT_PERIOD) {
                    char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                    outBuf[0] = negative ? '-' : '+';
                    outBuf[1] = '0';
                    _intLength = 1;
                    return _startFloat(outBuf, 2, ch);
                }
            } else if (ch > INT_9) {
                if ((ch | 0x20) == INT_e) { // ~ 'eE'
                    char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                    outBuf[0] = negative ? '-' : '+';
                    outBuf[1] = '0';
                    _intLength = 1;
                    return _startFloat(outBuf, 2, ch);
                }
                // [core#707] JSON5 hexadecimal literal?
                if (ch == 'x' || ch == 'X') {
                    _checkHexNumbersAllowed(ch);
                    return _startHexNumberWithSign(negative, (char) ch);
                }
                // 09-Oct-2026, tatu: As with blocking parsers, anything else ends the number;
                //    reported as missing separator (root) or missing comma (otherwise)
            } else { // Number between 1 and 9; go integral
                // although not guaranteed, seems likely valid separator (white space,
                // comma, end bracket/curly); next time token needed will verify
                if ((_formatReadFeatures & FEAT_MASK_LEADING_ZEROS) == 0) {
                    _reportInvalidNumber("Leading zeroes not allowed");
                }
                if (ch == INT_0) { // coalesce multiple leading zeroes into just one
                    continue;
                }
                char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
                // trim out leading zero
                outBuf[0] = negative ? '-' : '+';
                outBuf[1] = (char) ch;
                _intLength = 1;
                return _finishNumberIntegralPart(outBuf, 2);
            }
            --_inputPtr;
            return _numberCompleteZero(negative ? "-0" : "+0");
        }
    }

    // [core#707] JSON5 hex helpers - start collecting digits after detecting
    // the '0x'/'0X' prefix. Two entry points differ only by whether a sign char
    // ('-' / '+') needs to be prepended to the buffered literal.
    //
    // @since 3.2
    protected JsonToken _startHexNumber(boolean negative, char prefixChar) throws JacksonException {
        _numberNegative = negative;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        int outPtr = 0;
        if (negative) {
            outBuf[outPtr++] = '-';
        }
        outBuf[outPtr++] = '0';
        outBuf[outPtr++] = prefixChar;
        _textBuffer.setCurrentLength(outPtr);
        return _finishHexDigits(true);
    }

    protected JsonToken _startHexNumberWithSign(boolean negative, char prefixChar) throws JacksonException {
        _numberNegative = negative;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        outBuf[0] = negative ? '-' : '+';
        outBuf[1] = '0';
        outBuf[2] = prefixChar;
        _textBuffer.setCurrentLength(3);
        return _finishHexDigits(true);
    }

    protected JsonToken _finishHexDigits(boolean requireFirst) throws JacksonException {
        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();
        // Sign-prefixed buffers carry '+'/'-' at index 0, so prefix length is 3;
        // otherwise it is 2 ("0x"/"0X").
        final boolean hasSignChar = (outBuf[0] == '-' || outBuf[0] == '+');
        final int prefixLen = hasSignChar ? 3 : 2;

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _minorState = requireFirst ? MINOR_NUMBER_HEX_PREFIX : MINOR_NUMBER_HEX_DIGITS;
                _textBuffer.setCurrentLength(outPtr);
                // [core#1765]: validate accumulated hex digit length so far before yielding
                _streamReadConstraints.validateIntegerLength(outPtr - prefixLen);
                return _updateTokenToNA();
            }
            int ch = getUnsignedByteFromBuffer(_inputPtr);
            if (CharTypes.charToHex(ch) < 0) {
                if (requireFirst) {
                    return _reportUnexpectedNumberChar(ch,
                            _hexPrefixNotFollowedMessage(outBuf[prefixLen - 1]));
                }
                break;
            }
            ++_inputPtr;
            if (outPtr >= outBuf.length) {
                // Validate accumulated digit length at every segment boundary so
                // that a pathological hex literal (e.g. millions of digits) is
                // rejected early rather than after full buffering.
                _streamReadConstraints.validateIntegerLength(outPtr - prefixLen);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            requireFirst = false;
        }
        _textBuffer.setCurrentLength(outPtr);
        // Validate length (in `resetIntHex()`) before separator; as per #105, need
        // separating space between root values (`_inputPtr` points AT the terminator)
        resetIntHex(_numberNegative, outPtr - prefixLen);
        _verifySeparatorAfterNumber();
        return _valueComplete(JsonToken.VALUE_NUMBER_INT);
    }

    // Called from _finishTokenWithEOF when input ends while collecting hex digits.
    private JsonToken _completeHexNumber() throws JacksonException {
        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();
        final boolean hasSignChar = (outBuf[0] == '-' || outBuf[0] == '+');
        final int prefixLen = hasSignChar ? 3 : 2;
        resetIntHex(_numberNegative, outPtr - prefixLen);
        return _valueComplete(JsonToken.VALUE_NUMBER_INT);
    }

    protected JsonToken _finishNumberIntegralPart(char[] outBuf, int outPtr) throws JacksonException {
        // sign ('-', or '+' if retained) not part of integer length
        final int negMod = (_numberNegative || (outBuf[0] == '+')) ? -1 : 0;
        int ch;

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_NUMBER_INTEGER_DIGITS;
                _textBuffer.setCurrentLength(outPtr);
                // [core#1556]: validate accumulated integer length so far before yielding
                // NOT_AVAILABLE; otherwise a stream of digit-only chunks can grow the buffer
                // past `StreamReadConstraints.maxNumberLength` (sibling of #1555).
                _setIntLength(outPtr + negMod);
                return _updateTokenToNA();
            }
            ch = getUnsignedByteFromBuffer(_inputPtr);
            if (ch < INT_0) {
                if (ch == INT_PERIOD) {
                    _setIntLength(outPtr+negMod);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            if (ch > INT_9) {
                if ((ch | 0x20) == INT_e) { // ~ 'eE'
                    _setIntLength(outPtr+negMod);
                    ++_inputPtr;
                    return _startFloat(outBuf, outPtr, ch);
                }
                break;
            }
            ++_inputPtr;
            if (outPtr >= outBuf.length) {
                // NOTE: must expand to ensure contents all in a single buffer (to keep
                // other parts of parsing simpler)
                _streamReadConstraints.validateIntegerLength(outPtr + negMod);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
        }
        _setIntLength(outPtr+negMod);
        _textBuffer.setCurrentLength(outPtr);
        return _numberComplete(JsonToken.VALUE_NUMBER_INT);
    }

    protected JsonToken _startFloat(char[] outBuf, int outPtr, int ch) throws JacksonException
    {
        int fractLen = 0;
        if (ch == INT_PERIOD) {
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = '.';
            while (true) {
                if (_inputPtr >= _inputEnd) {
                    _textBuffer.setCurrentLength(outPtr);
                    _minorState = MINOR_NUMBER_FRACTION_DIGITS;
                    _setFractLength(fractLen);
                    return _updateTokenToNA();
                }
                ch = getNextSignedByteFromBuffer(); // ok to have sign extension for now
                if (ch < INT_0 || ch > INT_9) {
                    ch &= 0xFF; // but here we'll want to mask it to unsigned 8-bit
                    // must be followed by sequence of ints, one minimum. Any other
                    // character ends the number, as with blocking parsers (and
                    // regardless of where input chunk boundaries fall)
                    _verifyFractionDigits(fractLen, _intLength, ch);
                    // [core#679]: no second decimal point
                    if ((fractLen > 0) && (ch == INT_PERIOD)) {
                        _reportUnexpectedNumberChar(ch, "Cannot parse number with more than one decimal point");
                    }
                    break;
                }
                if (outPtr >= outBuf.length) {
                    _streamReadConstraints.validateFPLength(_intLength + fractLen);
                    outBuf = _textBuffer.expandCurrentSegment();
                }
                outBuf[outPtr++] = (char) ch;
                ++fractLen;
            }
        }
        _setFractLength(fractLen);
        int expLen = 0;
        if ((ch | 0x20) == INT_e) { // ~ 'eE' exponent?
            if (outPtr >= outBuf.length) {
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            if (_inputPtr >= _inputEnd) {
                _textBuffer.setCurrentLength(outPtr);
                _minorState = MINOR_NUMBER_EXPONENT_MARKER;
                _expLength = 0;
                return _updateTokenToNA();
            }
            ch = getNextSignedByteFromBuffer(); // ok to have sign extension for now
            if (ch == INT_MINUS || ch == INT_PLUS) {
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.expandCurrentSegment();
                }
                outBuf[outPtr++] = (char) ch;
                if (_inputPtr >= _inputEnd) {
                    _textBuffer.setCurrentLength(outPtr);
                    _minorState = MINOR_NUMBER_EXPONENT_DIGITS;
                    _expLength = 0;
                    return _updateTokenToNA();
                }
                ch = getNextSignedByteFromBuffer();
            }
            while (ch >= INT_0 && ch <= INT_9) {
                ++expLen;
                if (outPtr >= outBuf.length) {
                    _streamReadConstraints.validateFPLength(_intLength + _fractLength + expLen);
                    outBuf = _textBuffer.expandCurrentSegment();
                }
                outBuf[outPtr++] = (char) ch;
                if (_inputPtr >= _inputEnd) {
                    _textBuffer.setCurrentLength(outPtr);
                    _minorState = MINOR_NUMBER_EXPONENT_DIGITS;
                    _setExpLength(expLen);
                    return _updateTokenToNA();
                }
                ch = getNextSignedByteFromBuffer();
            }
            // must be followed by sequence of ints, one minimum
            ch &= 0xFF;
            if (expLen == 0) {
                _reportUnexpectedNumberChar(ch, "Exponent indicator not followed by a digit");
            }
        }
        // push back the last char
        --_inputPtr;
        _textBuffer.setCurrentLength(outPtr);
        // negative, int-length, fract-length already set, so...
        _setExpLength(expLen);
        return _numberComplete(JsonToken.VALUE_NUMBER_FLOAT);
    }

    protected JsonToken _finishFloatFraction() throws JacksonException
    {
        int fractLen = _fractLength;
        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();

        // caller guarantees at least one char; also, sign-extension not needed here
        int ch = getNextSignedByteFromBuffer();
        while (ch >= INT_0 && ch <= INT_9) {
            ++fractLen;
            if (outPtr >= outBuf.length) {
                _streamReadConstraints.validateFPLength(_intLength + fractLen);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            if (_inputPtr >= _inputEnd) {
                _textBuffer.setCurrentLength(outPtr);
                _setFractLength(fractLen);
                return _updateTokenToNA();
            }
            ch = getNextSignedByteFromBuffer();
        }

        // Ok, fraction done; what have we got next?
        ch &= 0xFF; // mask to unsigned 8-bit, as with `_startFloat()`
        // must be followed by sequence of ints, one minimum (same as `_startFloat()`)
        _verifyFractionDigits(fractLen, _intLength, ch);
        // [core#679]: no second decimal point (same as `_startFloat()`)
        if ((fractLen > 0) && (ch == INT_PERIOD)) {
            _reportUnexpectedNumberChar(ch, "Cannot parse number with more than one decimal point");
        }
        _setFractLength(fractLen);
        _textBuffer.setCurrentLength(outPtr);

        // Ok: end of floating point number or exponent?
        if ((ch | 0x20) == INT_e) { // ~ 'eE' exponent?
            _textBuffer.append((char) ch);
            _expLength = 0;
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_NUMBER_EXPONENT_MARKER;
                return _updateTokenToNA();
            }
            _minorState = MINOR_NUMBER_EXPONENT_DIGITS;
            return _finishFloatExponent(true, getNextUnsignedByteFromBuffer());
        }

        // push back the last char
        --_inputPtr;
        _textBuffer.setCurrentLength(outPtr);
        // negative, int-length, fract-length already set, so...
        _expLength = 0;
        return _numberComplete(JsonToken.VALUE_NUMBER_FLOAT);
    }

    protected JsonToken _finishFloatExponent(boolean checkSign, int ch) throws JacksonException
    {
        if (checkSign) {
            _minorState = MINOR_NUMBER_EXPONENT_DIGITS;
            if (ch == INT_MINUS || ch == INT_PLUS) {
                _textBuffer.append((char) ch);
                if (_inputPtr >= _inputEnd) {
                    _minorState = MINOR_NUMBER_EXPONENT_DIGITS;
                    _expLength = 0;
                    return _updateTokenToNA();
                }
                ch = getNextSignedByteFromBuffer();
            }
        }

        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();
        int expLen = _expLength;

        while (ch >= INT_0 && ch <= INT_9) {
            ++expLen;
            if (outPtr >= outBuf.length) {
                _streamReadConstraints.validateFPLength(_intLength + _fractLength + expLen);
                outBuf = _textBuffer.expandCurrentSegment();
            }
            outBuf[outPtr++] = (char) ch;
            if (_inputPtr >= _inputEnd) {
                _textBuffer.setCurrentLength(outPtr);
                _setExpLength(expLen);
                return _updateTokenToNA();
            }
            ch = getNextSignedByteFromBuffer();
        }
        // must be followed by sequence of ints, one minimum
        ch &= 0xFF;
        if (expLen == 0) {
            _reportUnexpectedNumberChar(ch, "Exponent indicator not followed by a digit");
        }
        // push back the last char
        --_inputPtr;
        _textBuffer.setCurrentLength(outPtr);
        // negative, int-length, fract-length already set, so...
        _setExpLength(expLen);
        return _numberComplete(JsonToken.VALUE_NUMBER_FLOAT);
    }

    /*
    /**********************************************************************
    /* Name-decoding, tertiary decoding
    /**********************************************************************
     */

    private final String _fastParseName() throws JacksonException
    {
        // If so, can also unroll loops nicely
        // This may seem weird, but here we do NOT want to worry about UTF-8
        // decoding. Rather, we'll assume that part is ok (if not it will be
        // caught later on), and just handle quotes and backslashes here.

        final int[] codes = _icLatin1;
        int ptr = _inputPtr;

        int q0 = getUnsignedByteFromBuffer(ptr++);
        if (codes[q0] == 0) {
            int i = getUnsignedByteFromBuffer(ptr++);
            if (codes[i] == 0) {
                int q = (q0 << 8) | i;
                i = getUnsignedByteFromBuffer(ptr++);
                if (codes[i] == 0) {
                    q = (q << 8) | i;
                    i = getUnsignedByteFromBuffer(ptr++);
                    if (codes[i] == 0) {
                        q = (q << 8) | i;
                        i = getUnsignedByteFromBuffer(ptr++);
                        if (codes[i] == 0) {
                            _quad1 = q;
                            return _parseMediumName(ptr, i);
                        }
                        if (i == INT_QUOTE) { // 4 byte/char case or broken
                            _inputPtr = ptr;
                            return _findName(q, 4);
                        }
                        return null;
                    }
                    if (i == INT_QUOTE) { // 3 byte/char case or broken
                        _inputPtr = ptr;
                        return _findName(q, 3);
                    }
                    return null;
                }
                if (i == INT_QUOTE) { // 2 byte/char case or broken
                    _inputPtr = ptr;
                    return _findName(q, 2);
                }
                return null;
            }
            if (i == INT_QUOTE) { // one byte/char case or broken
                _inputPtr = ptr;
                return _findName(q0, 1);
            }
            return null;
        }
        if (q0 == INT_QUOTE) {
            _inputPtr = ptr;
            return "";
        }
        return null;
    }

    private final String _parseMediumName(int ptr, int q2) throws JacksonException
    {
        final int[] codes = _icLatin1;

        // Ok, got 5 name bytes so far
        int i = getUnsignedByteFromBuffer(ptr++);
        if (codes[i] == 0) {
            q2 = (q2 << 8) | i;
            i = getUnsignedByteFromBuffer(ptr++);
            if (codes[i] == 0) {
                q2 = (q2 << 8) | i;
                i = getUnsignedByteFromBuffer(ptr++);
                if (codes[i] == 0) {
                    q2 = (q2 << 8) | i;
                    i = getUnsignedByteFromBuffer(ptr++);
                    if (codes[i] == 0) {
                        return _parseMediumName2(ptr, i, q2);
                    }
                    if (i == INT_QUOTE) { // 8 bytes
                        _inputPtr = ptr;
                        return _findName(_quad1, q2, 4);
                    }
                    return null;
                }
                if (i == INT_QUOTE) { // 7 bytes
                    _inputPtr = ptr;
                    return _findName(_quad1, q2, 3);
                }
                return null;
            }
            if (i == INT_QUOTE) { // 6 bytes
                _inputPtr = ptr;
                return _findName(_quad1, q2, 2);
            }
            return null;
        }
        if (i == INT_QUOTE) { // 5 bytes
            _inputPtr = ptr;
            return _findName(_quad1, q2, 1);
        }
        return null;
    }

    private final String _parseMediumName2(int ptr, int q3, final int q2) throws JacksonException
    {
        final int[] codes = _icLatin1;

        // Got 9 name bytes so far
        int i = getUnsignedByteFromBuffer(ptr++);
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 9 bytes
                _inputPtr = ptr;
                return _findName(_quad1, q2, q3, 1);
            }
            return null;
        }
        q3 = (q3 << 8) | i;
        i = getUnsignedByteFromBuffer(ptr++);
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 10 bytes
                _inputPtr = ptr;
                return _findName(_quad1, q2, q3, 2);
            }
            return null;
        }
        q3 = (q3 << 8) | i;
        i = getUnsignedByteFromBuffer(ptr++);
        if (codes[i] != 0) {
            if (i == INT_QUOTE) { // 11 bytes
                _inputPtr = ptr;
                return _findName(_quad1, q2, q3, 3);
            }
            return null;
        }
        q3 = (q3 << 8) | i;
        i = getUnsignedByteFromBuffer(ptr++);
        if (i == INT_QUOTE) { // 12 bytes
            _inputPtr = ptr;
            return _findName(_quad1, q2, q3, 4);
        }
        // Could continue
        return null;
    }

    /**
     * Slower parsing method which is generally branched to when
     * an escape sequence is detected (or alternatively for long
     * names, one crossing input buffer boundary).
     * Needs to be able to handle more exceptional cases, gets slower,
     * and hence is offlined to a separate method.
     */
    private final JsonToken _parseEscapedName(int qlen, int currQuad, int currQuadBytes)
        throws JacksonException
    {
        // This may seem weird, but here we do not want to worry about
        // UTF-8 decoding yet. Rather, we'll assume that part is ok (if not it will get
        // caught later on), and just handle quotes and backslashes here.
        int[] quads = _quadBuffer;
        final int[] codes = _icLatin1;

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _quadLength = qlen;
                _pending32 = currQuad;
                _pendingBytes = currQuadBytes;
                _minorState = MINOR_PROPERTY_NAME;
                return _updateTokenToNA();
            }
            int ch = getNextUnsignedByteFromBuffer();
            if (codes[ch] == 0) {
                if (currQuadBytes < 4) {
                    ++currQuadBytes;
                    currQuad = (currQuad << 8) | ch;
                    continue;
                }
                if (qlen >= quads.length) {
                    _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                }
                quads[qlen++] = currQuad;
                currQuad = ch;
                currQuadBytes = 1;
                continue;
            }

            // Otherwise bit longer handling
            if (ch == INT_QUOTE) { // we are done
                break;
            }
            // Unquoted white space?
            if (ch != INT_BACKSLASH) {
                // Call can actually now return (if unquoted linefeeds allowed)
                _throwUnquotedSpace(ch, "name");
            } else {
                // Nope, escape sequence
                ch = _decodeCharEscape();
                if (ch < 0) { // method has set up state about escape sequence
                    return _suspendNameEscape(MINOR_PROPERTY_NAME, qlen, currQuad, currQuadBytes);
                }
            }

            // [jackson-core#1541]: Handle JSON-escaped surrogate pairs in field names
            if (ch >= 0xD800 && ch <= 0xDBFF) { // high surrogate
                // 09-Oct-2026, tatu: [core#1742] decode low surrogate here; only resumed via
                //   _finishToken() if input runs out (no recursion)
                ch = _decodeLowSurrogateInName(ch);
                if (ch < 0) {
                    return _suspendNameEscape(MINOR_PROPERTY_NAME, qlen, currQuad, currQuadBytes);
                }
            } else if (ch >= 0xDC00 && ch <= 0xDFFF) { // lone low surrogate
                _reportUnexpectedLowSurrogate(ch);
            }

            // May need to UTF-8 (re-)encode it, if it's beyond
            // 7-bit ASCII. Gets pretty messy. If this happens often, may
            // want to use different name canonicalization to avoid these hits.
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            if (ch > 127) {
                // Ok, we'll need room for first byte right away
                if (currQuadBytes >= 4) {
                    quads[qlen++] = currQuad;
                    currQuad = 0;
                    currQuadBytes = 0;
                }
                if (ch < 0x800) { // 2-byte
                    currQuad = (currQuad << 8) | (0xc0 | (ch >> 6));
                    ++currQuadBytes;
                    // Second byte gets output below:
                } else if (ch < 0x10000) { // 3 bytes
                    currQuad = (currQuad << 8) | (0xe0 | (ch >> 12));
                    ++currQuadBytes;
                    // need room for middle byte?
                    if (currQuadBytes >= 4) {
                        quads[qlen++] = currQuad;
                        currQuad = 0;
                        currQuadBytes = 0;
                    }
                    currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                    ++currQuadBytes;
                } else { // 4 bytes (supplementary character)
                    currQuad = (currQuad << 8) | (0xf0 | (ch >> 18));
                    ++currQuadBytes;
                    if (currQuadBytes >= 4) {
                        quads[qlen++] = currQuad;
                        currQuad = 0;
                        currQuadBytes = 0;
                    }
                    currQuad = (currQuad << 8) | (0x80 | ((ch >> 12) & 0x3f));
                    ++currQuadBytes;
                    if (currQuadBytes >= 4) {
                        quads[qlen++] = currQuad;
                        currQuad = 0;
                        currQuadBytes = 0;
                    }
                    currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                    ++currQuadBytes;
                }
                // And same last byte in both cases, gets output below:
                ch = 0x80 | (ch & 0x3f);
            }
            if (currQuadBytes < 4) {
                ++currQuadBytes;
                currQuad = (currQuad << 8) | ch;
                continue;
            }
            quads[qlen++] = currQuad;
            currQuad = ch;
            currQuadBytes = 1;
        }

        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        } else if (qlen == 0) { // rare, but may happen
            return _fieldComplete("");
        }
        String name = _symbols.findName(quads, qlen);
        if (name == null) {
            name = _decodeAndAddUTF8Name(_symbols, quads, qlen, currQuadBytes);
        }
        return _fieldComplete(name);
    }

    /**
     * Method called when we see non-white space character other
     * than double quote, when expecting a field name.
     * In standard mode will just throw an exception; but
     * in non-standard modes may be able to parse name.
     */
    private JsonToken _handleOddName(int ch) throws JacksonException
    {
        // First: may allow single quotes
        switch (ch) {
        case '#':
            // Careful, since this may alternatively be leading char of
            // unquoted name...
            if ((_formatReadFeatures & FEAT_MASK_ALLOW_YAML_COMMENTS) != 0) {
                return _finishHashComment(MINOR_PROPERTY_LEADING_WS);
            }
            break;
        case '/':
            return _startSlashComment(MINOR_PROPERTY_LEADING_WS);
        case '\'':
            if ((_formatReadFeatures & FEAT_MASK_ALLOW_SINGLE_QUOTES) != 0) {
                return _finishAposName(0, 0, 0);
            }
            break;
        case INT_RBRACKET: // for better error reporting...
            return _closeArrayScope();
        }
        // allow unquoted names if feature enabled:
        if ((_formatReadFeatures & FEAT_MASK_ALLOW_UNQUOTED_NAMES) == 0) {
            // 09-Oct-2026, tatu: [core#1748] Decode multi-byte UTF-8 char, as blocking parsers do
            if (ch > 0x7F) {
                ch = _decodeCharForError(ch);
            }
            _reportUnexpectedChar(ch, "was expecting double-quote to start field name");
        }
        // Also: note that although we use a different table here, it does NOT handle UTF-8
        // decoding. It'll just pass those high-bit codes as acceptable for later decoding.
        final int[] codes = CharTypes.getInputCodeUtf8JsNames();
        // Also: must start with a valid character...
        if (codes[ch] != 0) {
            _reportUnexpectedChar(ch, "was expecting either valid name character (for unquoted name) or double-quote (for quoted) to start field name");
        }

        return _finishUnquotedName(0, ch, 1);
    }

    /**
     * Parsing of optionally supported non-standard "unquoted" names: names without
     * either double-quotes or apostrophes surrounding them.
     * Unlike other
     */
    private JsonToken _finishUnquotedName(int qlen, int currQuad, int currQuadBytes)
        throws JacksonException
    {
        int[] quads = _quadBuffer;
        final int[] codes = CharTypes.getInputCodeUtf8JsNames();

        // Ok, now; instead of ultra-optimizing parsing here (as with regular JSON names),
        // let's just use the generic "slow" variant. Can measure its impact later on if need be.
        while (true) {
            if (_inputPtr >= _inputEnd) {
                _quadLength = qlen;
                _pending32 = currQuad;
                _pendingBytes = currQuadBytes;
                _minorState = MINOR_PROPERTY_UNQUOTED_NAME;
                return _updateTokenToNA();
            }
            int ch = getUnsignedByteFromBuffer(_inputPtr);
            if (codes[ch] != 0) {
                break;
            }
            ++_inputPtr;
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
        }

        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            // 09-Oct-2026, tatu: [core#1748] must pad, as with quoted names, to avoid
            //   [core#148] collisions
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        }
        return _fieldComplete(_findOrAddUnquotedUTF8Name(_symbols, quads, qlen, currQuadBytes));
    }

    private JsonToken _finishAposName(int qlen, int currQuad, int currQuadBytes)
        throws JacksonException
    {
        int[] quads = _quadBuffer;
        final int[] codes = _icLatin1;

        while (true) {
            if (_inputPtr >= _inputEnd) {
                _quadLength = qlen;
                _pending32 = currQuad;
                _pendingBytes = currQuadBytes;
                _minorState = MINOR_PROPERTY_APOS_NAME;
                return _updateTokenToNA();
            }
            int ch = getNextUnsignedByteFromBuffer();
            if (ch == INT_APOS) {
                break;
            }
            // additional check to skip handling of double-quotes
            if (ch != '"' && codes[ch] != 0) {
                if (ch != '\\') {
                    // Unquoted white space?
                    _throwUnquotedSpace(ch, "name");
                } else {
                    // Nope, escape sequence
                    ch = _decodeCharEscape();
                    if (ch < 0) { // method has set up state about escape sequence
                        return _suspendNameEscape(MINOR_PROPERTY_APOS_NAME, qlen, currQuad, currQuadBytes);
                    }
                }
                // [jackson-core#1541]: Handle JSON-escaped surrogate pairs in field names
                if (ch >= 0xD800 && ch <= 0xDBFF) { // high surrogate
                    // 09-Oct-2026, tatu: [core#1742] see _parseEscapedName()
                    ch = _decodeLowSurrogateInName(ch);
                    if (ch < 0) {
                        return _suspendNameEscape(MINOR_PROPERTY_APOS_NAME, qlen, currQuad, currQuadBytes);
                    }
                } else if (ch >= 0xDC00 && ch <= 0xDFFF) { // lone low surrogate
                    _reportUnexpectedLowSurrogate(ch);
                }
                if (ch > 127) {
                    // Ok, we'll need room for first byte right away
                    if (currQuadBytes >= 4) {
                        if (qlen >= quads.length) {
                            _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                        }
                        quads[qlen++] = currQuad;
                        currQuad = 0;
                        currQuadBytes = 0;
                    }
                    if (ch < 0x800) { // 2-byte
                        currQuad = (currQuad << 8) | (0xc0 | (ch >> 6));
                        ++currQuadBytes;
                        // Second byte gets output below:
                    } else if (ch < 0x10000) { // 3 bytes
                        currQuad = (currQuad << 8) | (0xe0 | (ch >> 12));
                        ++currQuadBytes;
                        // need room for middle byte?
                        if (currQuadBytes >= 4) {
                            if (qlen >= quads.length) {
                                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                            }
                            quads[qlen++] = currQuad;
                            currQuad = 0;
                            currQuadBytes = 0;
                        }
                        currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                        ++currQuadBytes;
                    } else { // 4 bytes (supplementary character)
                        currQuad = (currQuad << 8) | (0xf0 | (ch >> 18));
                        ++currQuadBytes;
                        if (currQuadBytes >= 4) {
                            if (qlen >= quads.length) {
                                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                            }
                            quads[qlen++] = currQuad;
                            currQuad = 0;
                            currQuadBytes = 0;
                        }
                        currQuad = (currQuad << 8) | (0x80 | ((ch >> 12) & 0x3f));
                        ++currQuadBytes;
                        if (currQuadBytes >= 4) {
                            if (qlen >= quads.length) {
                                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
                            }
                            quads[qlen++] = currQuad;
                            currQuad = 0;
                            currQuadBytes = 0;
                        }
                        currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                        ++currQuadBytes;
                    }
                    // And same last byte in both cases, gets output below:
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
        }

        if (currQuadBytes > 0) {
            if (qlen >= quads.length) {
                _quadBuffer = quads = _growNameDecodeBuffer(quads, quads.length);
            }
            quads[qlen++] = _padLastQuad(currQuad, currQuadBytes);
        } else if (qlen == 0) { // rare case but possible
            return _fieldComplete("");
        }
        String name = _symbols.findName(quads, qlen);
        if (name == null) {
            name = _decodeAndAddUTF8Name(_symbols, quads, qlen, currQuadBytes);
        }
        return _fieldComplete(name);
    }

    // NOTE: only called from _finishToken(), for MINOR_PROPERTY_NAME_ESCAPE
    protected final JsonToken _finishPropertyWithEscape() throws JacksonException
    {
        int ch;

        // [jackson-core#1541]: Check if we have a pending high surrogate
        if (_pendingSurrogateInName != 0) {
            ch = _finishLowSurrogateInName();
            if (ch < 0) {
                return _updateTokenToNA();
            }
        } else {
            // Normal path: finish decoding the escape
            ch = _decodeSplitEscaped(_quoted32, _quotedDigits);
            if (ch < 0) { // ... if possible
                return _updateTokenToNA();
            }
            // [jackson-core#1541]: high surrogate - need low surrogate as well
            if (ch >= 0xD800 && ch <= 0xDBFF) {
                ch = _decodeLowSurrogateInName(ch);
                if (ch < 0) {
                    return _updateTokenToNA();
                }
            } else if (ch >= 0xDC00 && ch <= 0xDFFF) {
                _reportUnexpectedLowSurrogate(ch);
            }
        }

        if (_quadLength >= _quadBuffer.length) {
            _quadBuffer = _growNameDecodeBuffer(_quadBuffer, 32);
        }
        int currQuad = _pending32;
        int currQuadBytes = _pendingBytes;
        if (ch > 127) {
            // Ok, we'll need room for first byte right away
            if (currQuadBytes >= 4) {
                _quadBuffer[_quadLength++] = currQuad;
                currQuad = 0;
                currQuadBytes = 0;
            }
            if (ch < 0x800) { // 2-byte
                currQuad = (currQuad << 8) | (0xc0 | (ch >> 6));
                ++currQuadBytes;
                // Second byte gets output below:
            } else if (ch < 0x10000) { // 3 bytes
                currQuad = (currQuad << 8) | (0xe0 | (ch >> 12));
                // need room for middle byte?
                if (++currQuadBytes >= 4) {
                    _quadBuffer[_quadLength++] = currQuad;
                    currQuad = 0;
                    currQuadBytes = 0;
                }
                currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                ++currQuadBytes;
            } else { // 4 bytes (supplementary character)
                currQuad = (currQuad << 8) | (0xf0 | (ch >> 18));
                if (++currQuadBytes >= 4) {
                    _quadBuffer[_quadLength++] = currQuad;
                    currQuad = 0;
                    currQuadBytes = 0;
                }
                currQuad = (currQuad << 8) | (0x80 | ((ch >> 12) & 0x3f));
                if (++currQuadBytes >= 4) {
                    _quadBuffer[_quadLength++] = currQuad;
                    currQuad = 0;
                    currQuadBytes = 0;
                }
                currQuad = (currQuad << 8) | (0x80 | ((ch >> 6) & 0x3f));
                ++currQuadBytes;
            }
            // And same last byte in both cases, gets output below:
            ch = 0x80 | (ch & 0x3f);
        }
        if (currQuadBytes < 4) {
            ++currQuadBytes;
            currQuad = (currQuad << 8) | ch;
        } else {
            _quadBuffer[_quadLength++] = currQuad;
            currQuad = ch;
            currQuadBytes = 1;
        }
        if (_minorStateAfterSplit == MINOR_PROPERTY_APOS_NAME) {
            return _finishAposName(_quadLength, currQuad, currQuadBytes);
        }
        return _parseEscapedName(_quadLength, currQuad, currQuadBytes);
    }

    // Called when input ends within escape sequence in a name
    private JsonToken _suspendNameEscape(int minorStateAfterSplit,
            int qlen, int currQuad, int currQuadBytes)
    {
        _minorState = MINOR_PROPERTY_NAME_ESCAPE;
        _minorStateAfterSplit = minorStateAfterSplit;
        _quadLength = qlen;
        _pending32 = currQuad;
        _pendingBytes = currQuadBytes;
        return _updateTokenToNA();
    }

    /**
     * Method called after decoding high surrogate escape in a name, to decode
     * the following low surrogate escape.
     *
     * @return Combined code point; or -1 if input ran out (state saved to resume
     *    via {@link #_finishLowSurrogateInName})
     */
    private int _decodeLowSurrogateInName(int highSurrogate) throws JacksonException
    {
        _pendingSurrogateInName = highSurrogate;
        _quoted32 = 0;
        _quotedDigits = QUOTED_BEFORE_LOW_SURROGATE;
        return _finishLowSurrogateInName();
    }

    private int _finishLowSurrogateInName() throws JacksonException
    {
        // Clear up-front so failures below do not leave stale state; restored if suspending
        final int highSurrogate = _pendingSurrogateInName;
        _pendingSurrogateInName = 0;
        if (_quotedDigits == QUOTED_BEFORE_LOW_SURROGATE) {
            // Need to read the backslash that starts the low surrogate escape
            if (_inputPtr >= _inputEnd) {
                _pendingSurrogateInName = highSurrogate;
                return -1;
            }
            int b = getNextUnsignedByteFromBuffer();
            if (b != INT_BACKSLASH) {
                _reportError("Broken surrogate pair in property name: expected '\\' to start low surrogate, got 0x"
                        + Integer.toHexString(b));
            }
            _quotedDigits = QUOTED_AFTER_BACKSLASH;
            _quoted32 = 0;
        }
        // Nothing after backslash read yet? Can use fast path if fully buffered
        int ch = (_quotedDigits == QUOTED_AFTER_BACKSLASH) ? _decodeCharEscape()
                : _decodeSplitEscaped(_quoted32, _quotedDigits);
        if (ch < 0) {
            _pendingSurrogateInName = highSurrogate;
            return -1;
        }
        return _decodeSurrogate(highSurrogate, ch);
    }

    private int _decodeSplitEscaped(int value, int bytesRead) throws JacksonException
    {
        if (_inputPtr >= _inputEnd) {
            _quoted32 = value;
            _quotedDigits = bytesRead;
            return -1;
        }
        // within multi-byte UTF-8 character after backslash?
        if (bytesRead == QUOTED_UTF8_LEAD) {
            return _decodeEscapedUTF8Second(value, _utf8ContinuationCount(value));
        }
        if (bytesRead < QUOTED_UTF8_LEAD) {
            return _decodeEscapedUTF8(value, QUOTED_UTF8_LEAD - bytesRead);
        }
        int c = getNextSignedByteFromBuffer();
        if (bytesRead == QUOTED_AFTER_BACKSLASH) { // expecting first char after backslash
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
                return c;

            case 'u': // and finally hex-escaped
                break;

            default:
                if (c < 0) {
                    return _startEscapedUTF8(c & 0xFF);
                }
                return _handleUnrecognizedCharacterEscape((char) c);
            }
            if (_inputPtr >= _inputEnd) {
                _quotedDigits = 0;
                _quoted32 = 0;
                return -1;
            }
            c = getNextSignedByteFromBuffer();
            bytesRead = 0;
        }
        c &= 0xFF;
        while (true) {
            int digit = CharTypes.charToHex(c);
            if (digit < 0) {
                _reportUnexpectedChar(_decodeCharForError(c), "expected a hex-digit for character escape sequence");
            }
            value = (value << 4) | digit;
            if (++bytesRead == 4) {
                return value;
            }
            if (_inputPtr >= _inputEnd) {
                _quotedDigits = bytesRead;
                _quoted32 = value;
                return -1;
            }
            c = getNextUnsignedByteFromBuffer();
        }
    }

    /*
    /**********************************************************************
    /* Second-level decoding, String decoding
    /**********************************************************************
     */

    protected JsonToken _startString() throws JacksonException
    {
        int ptr = _inputPtr;
        int outPtr = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        final int[] codes = _icUTF8;

        final int max = Math.min(_inputEnd, (ptr + outBuf.length));
        while (ptr < max) {
            int c = getUnsignedByteFromBuffer(ptr);
            if (codes[c] != 0) {
                if (c == INT_QUOTE) {
                    _inputPtr = ptr+1;
                    _textBuffer.setCurrentLength(outPtr);
                    return _valueComplete(JsonToken.VALUE_STRING);
                }
                break;
            }
            ++ptr;
            outBuf[outPtr++] = (char) c;
        }
        _textBuffer.setCurrentLength(outPtr);
        _inputPtr = ptr;
        return _finishRegularString();
    }

    private final JsonToken _finishRegularString() throws JacksonException
    {
        int c;

        // Here we do want to do full decoding, hence:
        final int[] codes = _icUTF8;

        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();
        int ptr = _inputPtr;
        final int safeEnd = _inputEnd - 5; // longest escape is 6 chars

        main_loop:
        while (true) {
            // Then the tight ASCII non-funny-char loop:
            ascii_loop:
            while (true) {
                if (ptr >= _inputEnd) {
                    _inputPtr = ptr;
                    _minorState = MINOR_VALUE_STRING;
                    _textBuffer.setCurrentLength(outPtr);
                    return _updateTokenToNA();
                }
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                final int max = Math.min(
                    _inputEnd,
                    InternalJacksonUtil.addOverflowSafe(ptr, outBuf.length - outPtr));
                while (ptr < max) {
                    c = getUnsignedByteFromBuffer(ptr++);
                    if (codes[c] != 0) {
                        break ascii_loop;
                    }
                    outBuf[outPtr++] = (char) c;
                }
            }
            // Ok: end marker, escape or multi-byte?
            if (c == INT_QUOTE) {
                _inputPtr = ptr;
                _textBuffer.setCurrentLength(outPtr);
                return _valueComplete(JsonToken.VALUE_STRING);
            }
            // If possibly split, use off-lined longer version
            if (ptr >= safeEnd) {
                _inputPtr = ptr;
                _textBuffer.setCurrentLength(outPtr);
                if (!_decodeSplitMultiByte(c, codes[c], ptr < _inputEnd)) {
                    _minorStateAfterSplit = MINOR_VALUE_STRING;
                    return _updateTokenToNA();
                }
                outBuf = _textBuffer.getBufferWithoutReset();
                outPtr = _textBuffer.getCurrentSegmentSize();
                ptr = _inputPtr;
                continue main_loop;
            }
            // otherwise use inlined
            switch (codes[c]) {
                case 1: // backslash
                    _inputPtr = ptr;
                    c = _decodeFastCharEscape(); // since we know it's not split
                    ptr = _inputPtr;
                    break;
                case 2: // 2-byte UTF
                    // 19-Oct-2026, tatu: [core#1782] pass `ptr` (past sequence) for error location
                    c = _decodeUTF8_2(c, getByteFromBuffer(ptr++), ptr);
                    break;
                case 3: // 3-byte UTF
                    c = _decodeUTF8_3(c, getByteFromBuffer(ptr++), getByteFromBuffer(ptr++), ptr);
                    break;
                case 4: // 4-byte UTF
                    c = _decodeUTF8_4(c, getByteFromBuffer(ptr++), getByteFromBuffer(ptr++),
                            getByteFromBuffer(ptr++), ptr);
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
                    _inputPtr = ptr; // for location, row tracking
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
    }

    protected JsonToken _startAposString() throws JacksonException
    {
        int ptr = _inputPtr;
        int outPtr = 0;
        char[] outBuf = _textBuffer.emptyAndGetCurrentSegment();
        final int[] codes = _icUTF8;

        final int max = Math.min(_inputEnd, (ptr + outBuf.length));
        while (ptr < max) {
            int c = getUnsignedByteFromBuffer(ptr);
            if (c == INT_APOS) {
                _inputPtr = ptr+1;
                _textBuffer.setCurrentLength(outPtr);
                return _valueComplete(JsonToken.VALUE_STRING);
            }

            if (codes[c] != 0) {
                break;
            }
            ++ptr;
            outBuf[outPtr++] = (char) c;
        }
        _textBuffer.setCurrentLength(outPtr);
        _inputPtr = ptr;
        return _finishAposString();
    }

    private final JsonToken _finishAposString() throws JacksonException
    {
        int c;
        final int[] codes = _icUTF8;

        char[] outBuf = _textBuffer.getBufferWithoutReset();
        int outPtr = _textBuffer.getCurrentSegmentSize();
        int ptr = _inputPtr;
        final int safeEnd = _inputEnd - 5; // longest escape is 6 chars

        main_loop:
        while (true) {
            ascii_loop:
            while (true) {
                if (ptr >= _inputEnd) {
                    _inputPtr = ptr;
                    _minorState = MINOR_VALUE_APOS_STRING;
                    _textBuffer.setCurrentLength(outPtr);
                    return _updateTokenToNA();
                }
                if (outPtr >= outBuf.length) {
                    outBuf = _textBuffer.finishCurrentSegment();
                    outPtr = 0;
                }
                final int max = Math.min(
                    _inputEnd,
                    InternalJacksonUtil.addOverflowSafe(ptr, outBuf.length - outPtr));
                while (ptr < max) {
                    c = getUnsignedByteFromBuffer(ptr++);
                    if ((codes[c] != 0) && (c != INT_QUOTE)) {
                        break ascii_loop;
                    }
                    if (c == INT_APOS) {
                        _inputPtr = ptr;
                        _textBuffer.setCurrentLength(outPtr);
                        return _valueComplete(JsonToken.VALUE_STRING);
                    }
                    outBuf[outPtr++] = (char) c;
                }
            }
            // Escape or multi-byte?
            // If possibly split, use off-lined longer version
            if (ptr >= safeEnd) {
                _inputPtr = ptr;
                _textBuffer.setCurrentLength(outPtr);
                if (!_decodeSplitMultiByte(c, codes[c], ptr < _inputEnd)) {
                    _minorStateAfterSplit = MINOR_VALUE_APOS_STRING;
                    return _updateTokenToNA();
                }
                outBuf = _textBuffer.getBufferWithoutReset();
                outPtr = _textBuffer.getCurrentSegmentSize();
                ptr = _inputPtr;
                continue main_loop;
            }
            // otherwise use inlined
            switch (codes[c]) {
                case 1: // backslash
                    _inputPtr = ptr;
                    c = _decodeFastCharEscape(); // since we know it's not split
                    ptr = _inputPtr;
                    break;
                case 2: // 2-byte UTF
                    // 19-Oct-2026, tatu: [core#1782] pass `ptr` (past sequence) for error location
                    c = _decodeUTF8_2(c, getByteFromBuffer(ptr++), ptr);
                    break;
                case 3: // 3-byte UTF
                    c = _decodeUTF8_3(c, getByteFromBuffer(ptr++), getByteFromBuffer(ptr++), ptr);
                    break;
                case 4: // 4-byte UTF
                    c = _decodeUTF8_4(c, getByteFromBuffer(ptr++), getByteFromBuffer(ptr++),
                            getByteFromBuffer(ptr++), ptr);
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
                    _inputPtr = ptr; // for location, row tracking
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
    }

    private final boolean _decodeSplitMultiByte(int c, int type, boolean gotNext)
            throws JacksonException
    {
        switch (type) {
        case 1:
            c = _decodeSplitEscaped(0, QUOTED_AFTER_BACKSLASH);
            if (c < 0) {
                _minorState = MINOR_VALUE_STRING_ESCAPE;
                return false;
            }
            _textBuffer.append((char) c);
            return true;
        case 2: // 2-byte UTF; easy, either got both, or just miss one
            if (gotNext) {
                // NOTE: never needs more input (but throws if second byte is invalid)
                c = _decodeUTF8_2(c, getNextSignedByteFromBuffer(), _inputPtr);
                _textBuffer.append((char) c);
                return true;
            }
            _minorState = MINOR_VALUE_STRING_UTF8_2;
            _pending32 = c;
            return false;
        case 3: // 3-byte UTF
            c &= 0x0F;
            if (gotNext) {
                return _decodeSplitUTF8_3(c, 1, getNextSignedByteFromBuffer());
            }
            _minorState = MINOR_VALUE_STRING_UTF8_3;
            _pending32 = c;
            _pendingBytes = 1;
            return false;
        case 4: // 4-byte UTF
            c &= 0x07;
            if (gotNext) {
                return _decodeSplitUTF8_4(c, 1, getNextSignedByteFromBuffer());
            }
            _pending32 = c;
            _pendingBytes = 1;
            _minorState = MINOR_VALUE_STRING_UTF8_4;
            return false;
        default:
            _handleInvalidStringChar(c);
            _textBuffer.append((char) c);
            return true;
        }
    }

    @Override // @since 2.21.8
    protected void _handleLinefeedInString(int c)
    {
        // Like "_skipWS()": '\r' tracked separately, to handle "\r\n"
        if (c == INT_LF) {
            ++_currInputRow;
        } else {
            ++_currInputRowAlt;
        }
        _currInputRowStart = _inputPtr;
    }

    private final boolean _decodeSplitUTF8_3(int prev, int prevCount, int next)
        throws JacksonException
    {
        if (prevCount == 1) {
            if ((next & 0xC0) != 0x080) {
                _reportInvalidOther(next & 0xFF, _inputPtr);
            }
            prev = (prev << 6) | (next & 0x3F);
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_VALUE_STRING_UTF8_3;
                _pending32 = prev;
                _pendingBytes = 2;
                return false;
            }
            next = getNextSignedByteFromBuffer();
        }
        if ((next & 0xC0) != 0x080) {
            _reportInvalidOther(next & 0xFF, _inputPtr);
        }
        int c = (prev << 6) | (next & 0x3F);
        _verifyUTF8CodePoint3(c, _inputPtr);
        _textBuffer.append((char) c);
        return true;
    }

    // @return Character value <b>minus 0x10000</c>; this so that caller
    //    can readily expand it to actual surrogates
    private final boolean _decodeSplitUTF8_4(int prev, int prevCount, int next)
        throws JacksonException
    {
        if (prevCount == 1) {
            if ((next & 0xC0) != 0x080) {
                _reportInvalidOther(next & 0xFF, _inputPtr);
            }
            prev = (prev << 6) | (next & 0x3F);
            _verifyUtf8_4Range(prev);
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_VALUE_STRING_UTF8_4;
                _pending32 = prev;
                _pendingBytes = 2;
                return false;
            }
            prevCount = 2;
            next = getNextSignedByteFromBuffer();
        }
        // 10-Oct-2026, tatu: [core#1753] If suspended with `prevCount` of 2 or 3,
        //   range was already verified above
        if (prevCount == 2) {
            if ((next & 0xC0) != 0x080) {
                _reportInvalidOther(next & 0xFF, _inputPtr);
            }
            prev = (prev << 6) | (next & 0x3F);
            if (_inputPtr >= _inputEnd) {
                _minorState = MINOR_VALUE_STRING_UTF8_4;
                _pending32 = prev;
                _pendingBytes = 3;
                return false;
            }
            next = getNextSignedByteFromBuffer();
        }
        if ((next & 0xC0) != 0x080) {
            _reportInvalidOther(next & 0xFF, _inputPtr);
        }
        int c = (prev << 6) | (next & 0x3F);
        _verifyUTF8CodePoint4(c, _inputPtr);
        c -= 0x10000;
        // Let's add first part right away:
        _textBuffer.append((char) (0xD800 | (c >> 10)));
        c = 0xDC00 | (c & 0x3FF);
        // And let the other char output down below
        _textBuffer.append((char) c);
        return true;
    }

    /*
    /**********************************************************************
    /* Internal methods, UTF8 decoding
    /**********************************************************************
     */

    private final int _decodeCharEscape() throws JacksonException
    {
        int left = _inputEnd - _inputPtr;
        if (left < 5) { // offline boundary-checking case:
            return _decodeSplitEscaped(0, QUOTED_AFTER_BACKSLASH);
        }
        return _decodeFastCharEscape();
    }

    private final int _decodeFastCharEscape() throws JacksonException
    {
        int c = getNextSignedByteFromBuffer();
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
            if (c < 0) {
                c = _startEscapedUTF8(c & 0xFF);
                // callers ensure at least 4 bytes after backslash, so cannot suspend
                if (c < 0) {
                    _throwInternal();
                }
                return c;
            }
            return _handleUnrecognizedCharacterEscape((char) c);
        }

        int ch = getNextSignedByteFromBuffer();
        int digit = CharTypes.charToHex(ch);
        int result = digit;

        if (digit >= 0) {
            ch = getNextSignedByteFromBuffer();
            digit = CharTypes.charToHex(ch);
            if (digit >= 0) {
                result = (result << 4) | digit;
                ch = getNextSignedByteFromBuffer();
                digit = CharTypes.charToHex(ch);
                if (digit >= 0) {
                    result = (result << 4) | digit;
                    ch = getNextSignedByteFromBuffer();
                    digit = CharTypes.charToHex(ch);
                    if (digit >= 0) {
                        return (result << 4) | digit;
                    }
                }
            }
        }
        _reportUnexpectedChar(_decodeCharForError(ch), "expected a hex-digit for character escape sequence");
        return -1;
    }

    /*
    /**********************************************************************
    /* Internal methods, UTF8 decoding
    /**********************************************************************
     */

    // 10-Oct-2026, tatu: [core#1756] Decodes (possibly split) multi-byte UTF-8 character
    //   after backslash, like blocking parsers do ([core#1744]). If input runs out,
    //   suspends with `_quotedDigits` of `QUOTED_UTF8_LEAD` (before first continuation
    //   byte, checked against lead byte for overlong encodings) or `QUOTED_UTF8_LEAD - n`
    private int _startEscapedUTF8(int lead) throws JacksonException
    {
        final int needed = _utf8ContinuationCount(lead);
        if (needed < 0) {
            _reportInvalidInitial(lead);
            return -1; // never gets here
        }
        if (_inputPtr >= _inputEnd) {
            _quoted32 = lead;
            _quotedDigits = QUOTED_UTF8_LEAD;
            return -1;
        }
        return _decodeEscapedUTF8Second(lead, needed);
    }

    // Decodes first continuation byte (second byte) of multi-byte UTF-8 character
    // after backslash, with valid lead byte (and `needed` continuation bytes);
    // caller ensures it is available
    private int _decodeEscapedUTF8Second(int lead, int needed) throws JacksonException
    {
        int d = getNextUnsignedByteFromBuffer();
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d, _inputPtr);
        }
        _verifyUTF8NotOverlong(lead, d);
        int value = ((lead & (0x3F >> needed)) << 6) | (d & 0x3F);
        if (needed == 1) {
            return _handleEscapedUTF8Char(value);
        }
        return _decodeEscapedUTF8(value, needed - 1);
    }

    private int _decodeEscapedUTF8(int value, int remaining) throws JacksonException
    {
        do {
            if (_inputPtr >= _inputEnd) {
                _quoted32 = value;
                _quotedDigits = QUOTED_UTF8_LEAD - remaining;
                return -1;
            }
            int d = getNextUnsignedByteFromBuffer();
            if ((d & 0xC0) != 0x080) {
                _reportInvalidOther(d, _inputPtr);
            }
            value = (value << 6) | (d & 0x3F);
        } while (--remaining > 0);
        return _handleEscapedUTF8Char(value);
    }

    // 10-Oct-2026, tatu: [core#1753] `ptr` (end of sequence) passed separately as
    //   fast-path callers do not sync `_inputPtr`; only set for error reporting, to
    //   point right after offending byte (same as blocking and split-input decoding)
    private final int _decodeUTF8_2(int c, int d, int ptr) throws JacksonException
    {
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF, ptr);
        }
        return ((c & 0x1F) << 6) | (d & 0x3F);
    }

    private final int _decodeUTF8_3(int c, int d, int e, int ptr) throws JacksonException
    {
        c &= 0x0F;
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF, ptr - 1);
        }
        c = (c << 6) | (d & 0x3F);
        if ((e & 0xC0) != 0x080) {
            _reportInvalidOther(e & 0xFF, ptr);
        }
        c = (c << 6) | (e & 0x3F);
        _verifyUTF8CodePoint3(c, ptr);
        return c;
    }

    // @return Character value <b>minus 0x10000</c>; this so that caller
    //    can readily expand it to actual surrogates
    private final int _decodeUTF8_4(int c, int d, int e, int f, int ptr) throws JacksonException
    {
        if ((d & 0xC0) != 0x080) {
            _reportInvalidOther(d & 0xFF, ptr - 2);
        }
        c = ((c & 0x07) << 6) | (d & 0x3F);
        _verifyUtf8_4Range(c, ptr - 2);
        if ((e & 0xC0) != 0x080) {
            _reportInvalidOther(e & 0xFF, ptr - 1);
        }
        c = (c << 6) | (e & 0x3F);
        if ((f & 0xC0) != 0x080) {
            _reportInvalidOther(f & 0xFF, ptr);
        }
        c = (c << 6) | (f & 0x3F);
        _verifyUTF8CodePoint4(c, ptr);
        return c - 0x10000;
    }

    /*
    /**********************************************************************
    /* Internal methods, other
    /**********************************************************************
     */

    private void _setIntLength(final int len) throws StreamConstraintsException {
        _streamReadConstraints.validateIntegerLength(len);
        _intLength = len;
    }

    private void _setFractLength(final int len) throws StreamConstraintsException {
        // assumes that the _intLength has been updated first
        _streamReadConstraints.validateFPLength(_intLength + len);
        _fractLength = len;
    }

    private void _setExpLength(final int len) throws StreamConstraintsException {
        // assumes that the _intLength and _fractLength have been updated already
        _streamReadConstraints.validateFPLength(_intLength + _fractLength + len);
        _expLength = len;
    }
}

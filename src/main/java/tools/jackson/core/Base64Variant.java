/* Jackson JSON-processor.
 *
 * Copyright (c) 2007- Tatu Saloranta, tatu.saloranta@iki.fi
 */
package tools.jackson.core;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

import tools.jackson.core.util.ByteArrayBuilder;
import tools.jackson.core.util.Named;

/**
 * Class used to define specific details of which
 * variant of Base64 encoding/decoding is to be used. Although there is
 * somewhat standard basic version (so-called "MIME Base64"), other variants
 * exists, see <a href="http://en.wikipedia.org/wiki/Base64">Base64 Wikipedia entry</a> for details.
 *
 * @author Tatu Saloranta
 */
public final class Base64Variant
    implements Named, java.io.Serializable
{
    /**
     * Defines how the Base64Variant deals with Padding while reading
     *
     * @since 2.12
     */
    public enum PaddingReadBehaviour {
        /**
         * Padding is not allowed in Base64 content being read (finding something
         * that looks like padding at the end of content results in an exception)
         */
        PADDING_FORBIDDEN,

        /**
         * Padding is required in Base64 content being read
         * (missing padding for incomplete ending quartet results in an exception)
         */
        PADDING_REQUIRED,

        /**
         * Padding is allowed but not required in Base64 content being read: no
         * exception thrown based on existence or absence, as long as proper
         * padding characters are used.
         */
        PADDING_ALLOWED
    }

    private final static int INT_SPACE = 0x20;

    // We'll only serialize name
    private static final long serialVersionUID = 1L;

    /**
     * Placeholder used by "no padding" variant, to be used when a character
     * value is needed.
     */
    protected final static char PADDING_CHAR_NONE = '\0';

    /**
     * Marker used to denote ascii characters that do not correspond
     * to a 6-bit value (in this variant), and is not used as a padding
     * character.
     */
    public final static int BASE64_VALUE_INVALID = -1;

    /**
     * Marker used to denote ascii character (in decoding table) that
     * is the padding character using this variant (if any).
     */
    public final static int BASE64_VALUE_PADDING = -2;

    /*
    /**********************************************************
    /* Encoding/decoding tables
    /**********************************************************
     */

    /**
     * Decoding table used for base 64 decoding.
     */
    private final transient int[] _asciiToBase64 = new int[128];

    /**
     * Encoding table used for base 64 decoding when output is done
     * as characters.
     */
    private final transient char[] _base64ToAsciiC = new char[64];

    /**
     * Alternative encoding table used for base 64 decoding when output is done
     * as ascii bytes.
     */
    private final transient byte[] _base64ToAsciiB = new byte[64];

    /*
    /**********************************************************
    /* Other configuration
    /**********************************************************
     */

    /**
     * Symbolic name of variant; used for diagnostics/debugging.
     *<p>
     * Note that this is the only non-transient field; used when reading
     * back from serialized state.
     *<p>
     * Also: must not be private, accessed from `BaseVariants`
     */
    final String _name;

    /**
     * Character used for padding, if any ({@link #PADDING_CHAR_NONE} if not).
     */
    private final char _paddingChar;

    /**
     * Maximum number of encoded base64 characters to output during encoding
     * before adding a linefeed, if line length is to be limited
     * ({@link java.lang.Integer#MAX_VALUE} if not limited).
     *<p>
     * Note: for some output modes (when writing attributes) linefeeds may
     * need to be avoided, and this value ignored.
     */
    private final int _maxLineLength;

    /**
     * Whether this variant uses padding when writing out content or not.
     *
     * @since 2.12
     */
    private final boolean _writePadding;

    /**
     * Whether padding characters should be required or not while decoding
     *
     * @since 2.12
     */
    private final PaddingReadBehaviour _paddingReadBehaviour;

    /**
     * Linefeed used by {@link #encode(byte[], boolean)}: the 2-character JSON
     * (and Java source) escape sequence of backslash + {@code n}.
     */
    private final static String JSON_ESCAPED_LF = "\\n";

    private final static byte[] EMPTY_BYTES = new byte[0];

    private final static String STD_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private final static String URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    /**
     * Cached JDK RFC 4648 decoder when this variant uses the standard or URL-safe
     * alphabet and does not use a non-standard padding character; {@code null} otherwise.
     */
    private final transient Base64.Decoder _jdkDecoder;

    /**
     * Cached JDK RFC 4648 encoder when this variant uses the standard or URL-safe
     * alphabet and standard '=' padding (or no padding); {@code null} otherwise.
     */
    private final transient Base64.Encoder _jdkEncoder;

    /*
    /**********************************************************
    /* Life-cycle
    /**********************************************************
     */

    public Base64Variant(String name, String base64Alphabet, boolean writePadding, char paddingChar, int maxLineLength)
    {
        _name = name;
        _writePadding = writePadding;
        _paddingChar = paddingChar;
        _maxLineLength = maxLineLength;

        // Ok and then we need to create codec tables.

        // First the main encoding table:
        int alphaLen = base64Alphabet.length();
        if (alphaLen != 64) {
            throw new IllegalArgumentException("Base64Alphabet length must be exactly 64 (was "+alphaLen+")");
        }

        // And then secondary encoding table and decoding table:
        base64Alphabet.getChars(0, alphaLen, _base64ToAsciiC, 0);
        Arrays.fill(_asciiToBase64, BASE64_VALUE_INVALID);
        for (int i = 0; i < alphaLen; ++i) {
            char alpha = _base64ToAsciiC[i];
            _base64ToAsciiB[i] = (byte) alpha;
            _asciiToBase64[alpha] = i;
        }

        // Plus if we use padding, add that in too
        if (writePadding) {
            _asciiToBase64[paddingChar] = BASE64_VALUE_PADDING;
        }

        // By default, require padding on input if written on output; do not
        // accept if padding not written
        _paddingReadBehaviour = writePadding
                ? PaddingReadBehaviour.PADDING_REQUIRED
                : PaddingReadBehaviour.PADDING_FORBIDDEN;
        _jdkDecoder = _resolveJdkDecoder(_base64ToAsciiC, _paddingReadBehaviour, _paddingChar);
        _jdkEncoder = _resolveJdkEncoder(_base64ToAsciiC, _writePadding, _paddingChar);
    }

    /**
     * "Copy constructor" that can be used when the base alphabet is identical
     * to one used by another variant except for the maximum line length
     * (and obviously, name).
     *
     * @param base Variant to use for settings not specific by other parameters
     * @param name Name of this variant
     * @param maxLineLength Maximum length (in characters) of lines to output before
     *    using linefeed
     */
    public Base64Variant(Base64Variant base,
            String name, int maxLineLength)
    {
        this(base, name, base._writePadding, base._paddingChar, maxLineLength);
    }

    /**
     * "Copy constructor" that can be used when the base alphabet is identical
     * to one used by another variant, but other details (padding, maximum
     * line length) differ
     *
     * @param base Variant to use for settings not specific by other parameters
     * @param name Name of this variant
     * @param writePadding Whether variant will use padding when encoding
     * @param paddingChar Padding character used for encoding, excepted on reading, if any
     * @param maxLineLength Maximum length (in characters) of lines to output before
     *    using linefeed
     */
    public Base64Variant(Base64Variant base,
            String name, boolean writePadding, char paddingChar, int maxLineLength)
    {
        this(base, name, writePadding, paddingChar, base._paddingReadBehaviour, maxLineLength);
    }

    private Base64Variant(Base64Variant base,
            String name, boolean writePadding, char paddingChar, PaddingReadBehaviour paddingReadBehaviour, int maxLineLength)
    {
        _name = name;
        byte[] srcB = base._base64ToAsciiB;
        System.arraycopy(srcB, 0, this._base64ToAsciiB, 0, srcB.length);
        char[] srcC = base._base64ToAsciiC;
        System.arraycopy(srcC, 0, this._base64ToAsciiC, 0, srcC.length);
        int[] srcV = base._asciiToBase64;
        System.arraycopy(srcV, 0, this._asciiToBase64, 0, srcV.length);

        _writePadding = writePadding;
        _paddingChar = paddingChar;
        _maxLineLength = maxLineLength;
        _paddingReadBehaviour = paddingReadBehaviour;
        _jdkDecoder = _resolveJdkDecoder(_base64ToAsciiC, _paddingReadBehaviour, _paddingChar);
        _jdkEncoder = _resolveJdkEncoder(_base64ToAsciiC, _writePadding, _paddingChar);
    }

    private Base64Variant(Base64Variant base, PaddingReadBehaviour paddingReadBehaviour) {
        this(base, base._name, base._writePadding, base._paddingChar, paddingReadBehaviour, base._maxLineLength);
    }

    /**
     * @return Base64Variant which does not require padding on read
     *
     * @since 2.12
     */
    public Base64Variant withPaddingAllowed() {
        return withReadPadding(PaddingReadBehaviour.PADDING_ALLOWED);
    }

    /**
     * @return Base64Variant which requires padding on read
     * @since 2.12
     */
    public Base64Variant withPaddingRequired() {
        return withReadPadding(PaddingReadBehaviour.PADDING_REQUIRED);
    }

    /**
     * @return Base64Variant which does not accept padding on read
     * @since 2.12
     */
    public Base64Variant withPaddingForbidden() {
        return withReadPadding(PaddingReadBehaviour.PADDING_FORBIDDEN);
    }

    /**
     * @param readPadding Padding read behavior desired
     *
     * @return Instance with desired padding read behavior setting (this
     *   if already has setting; new instance otherwise)
     *
     * @since 2.12
     */
    public Base64Variant withReadPadding(PaddingReadBehaviour readPadding) {
        return (readPadding == _paddingReadBehaviour) ? this
                : new Base64Variant(this, readPadding);
    }

    /**
     * @param writePadding Determines if padding is output on write or not
     *
     * @return Base64Variant which writes padding or not depending on writePadding
     *
     * @since 2.12
     */
    public Base64Variant withWritePadding(boolean writePadding) {
        return (writePadding == _writePadding) ? this
                : new Base64Variant(this, _name, writePadding, _paddingChar, _maxLineLength);
    }

    /*
    /**********************************************************
    /* Serializable overrides
    /**********************************************************
     */

    // 26-Oct-2020, tatu: Much more complicated with 2.12 as it is
    //   possible to create differently configured instances.
    //   Need to start with name to regenerate tables etc but then
    //   handle overrides
    protected Object readResolve() {
        Base64Variant base = Base64Variants.valueOf(_name);
        if ((_writePadding != base._writePadding)
                || (_paddingChar != base._paddingChar)
                || (_paddingReadBehaviour != base._paddingReadBehaviour)
                || (_maxLineLength != base._maxLineLength)
                ) {
            return new Base64Variant(base,
                    _name, _writePadding, _paddingChar, _paddingReadBehaviour, _maxLineLength);
        }
        return base;
    }

    /*
    /**********************************************************
    /* Public accessors
    /**********************************************************
     */

    @Override
    public String getName() { return _name; }

    /**
     * @return True if this Base64 encoding will <b>write</b> padding on output
     *   (note: before Jackson 2.12 also dictated whether padding was accepted on read)
     */
    public boolean usesPadding() { return _writePadding; }

    /**
     * @return {@code True} if this variant requires padding on content decoded; {@code false} if not.
     *
     * @since 2.12
     */
    public boolean requiresPaddingOnRead() {
        return _paddingReadBehaviour == PaddingReadBehaviour.PADDING_REQUIRED;
    }

    /**
     * @return {@code True} if this variant accepts padding on content decoded; {@code false} if not.
     *
     * @since 2.12
     */
    public boolean acceptsPaddingOnRead() {
        return _paddingReadBehaviour != PaddingReadBehaviour.PADDING_FORBIDDEN;
    }

    public boolean usesPaddingChar(char c) { return c == _paddingChar; }
    public boolean usesPaddingChar(int ch) { return ch == _paddingChar; }

    /**
     * @return Indicator on how this Base64 encoding will handle possible padding
     *   in content when reading.
     *
     * @since 2.12
     */
    public PaddingReadBehaviour paddingReadBehaviour() { return _paddingReadBehaviour; }

    public char getPaddingChar() { return _paddingChar; }
    public byte getPaddingByte() { return (byte)_paddingChar; }

    public int getMaxLineLength() { return _maxLineLength; }

    /*
    /**********************************************************
    /* Decoding support
    /**********************************************************
     */

    /**
     * @param c Character to decode
     *
     * @return 6-bit decoded value, if valid character;
     */
    public int decodeBase64Char(char c)
    {
        int ch = c;
        return (ch <= 127) ? _asciiToBase64[ch] : BASE64_VALUE_INVALID;
    }

    public int decodeBase64Char(int ch)
    {
        return (ch <= 127) ? _asciiToBase64[ch] : BASE64_VALUE_INVALID;
    }

    public int decodeBase64Byte(byte b)
    {
        int ch = b;
        // note: cast retains sign, so it's from -128 to +127
        if (ch < 0) {
            return BASE64_VALUE_INVALID;
        }
        return _asciiToBase64[ch];
    }

    /*
    /**********************************************************
    /* Encoding support
    /**********************************************************
     */

    public char encodeBase64BitsAsChar(int value)
    {
        // Let's assume caller has done necessary checks; this
        // method must be fast and inlinable
        return _base64ToAsciiC[value];
    }

    /**
     * Method that encodes given right-aligned (LSB) 24-bit value
     * into 4 base64 characters, stored in given result buffer.
     * Caller must ensure there is sufficient space for 4 encoded characters
     * at specified position.
     *
     * @param b24 3-byte value to encode
     * @param buffer Output buffer to append characters to
     * @param outPtr Starting position within {@code buffer} to append encoded characters
     *
     * @return Pointer in output buffer after appending 4 encoded characters
     */
    public int encodeBase64Chunk(int b24, char[] buffer, int outPtr)
    {
        buffer[outPtr++] = _base64ToAsciiC[(b24 >> 18) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiC[(b24 >> 12) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiC[(b24 >> 6) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiC[b24 & 0x3F];
        return outPtr;
    }

    public void encodeBase64Chunk(StringBuilder sb, int b24)
    {
        sb.append(_base64ToAsciiC[(b24 >> 18) & 0x3F]);
        sb.append(_base64ToAsciiC[(b24 >> 12) & 0x3F]);
        sb.append(_base64ToAsciiC[(b24 >> 6) & 0x3F]);
        sb.append(_base64ToAsciiC[b24 & 0x3F]);
    }

    /**
     * Method that outputs partial chunk (which only encodes one
     * or two bytes of data). Data given is still aligned same as if
     * it as full data; that is, missing data is at the "right end"
     * (LSB) of int.
     *
     * @param bits 24-bit chunk containing 1 or 2 bytes to encode
     * @param outputBytes Number of input bytes to encode (either 1 or 2)
     * @param buffer Output buffer to append characters to
     * @param outPtr Starting position within {@code buffer} to append encoded characters
     *
     * @return Pointer in output buffer after appending encoded characters (2, 3 or 4)
     */
    public int encodeBase64Partial(int bits, int outputBytes, char[] buffer, int outPtr)
    {
        buffer[outPtr++] = _base64ToAsciiC[(bits >> 18) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiC[(bits >> 12) & 0x3F];
        if (usesPadding()) {
            buffer[outPtr++] = (outputBytes == 2) ?
                _base64ToAsciiC[(bits >> 6) & 0x3F] : _paddingChar;
            buffer[outPtr++] = _paddingChar;
        } else {
            if (outputBytes == 2) {
                buffer[outPtr++] = _base64ToAsciiC[(bits >> 6) & 0x3F];
            }
        }
        return outPtr;
    }

    public void encodeBase64Partial(StringBuilder sb, int bits, int outputBytes)
    {
        sb.append(_base64ToAsciiC[(bits >> 18) & 0x3F]);
        sb.append(_base64ToAsciiC[(bits >> 12) & 0x3F]);
        if (usesPadding()) {
            sb.append((outputBytes == 2) ?
                      _base64ToAsciiC[(bits >> 6) & 0x3F] : _paddingChar);
            sb.append(_paddingChar);
        } else {
            if (outputBytes == 2) {
                sb.append(_base64ToAsciiC[(bits >> 6) & 0x3F]);
            }
        }
    }

    public byte encodeBase64BitsAsByte(int value)
    {
        // As with above, assuming it is 6-bit value
        return _base64ToAsciiB[value];
    }

    private static int _detectRfc4648Alphabet(char[] table)
    {
        boolean isStd = true;
        boolean isUrl = true;
        for (int i = 0; i < 64; i++) {
            char c = table[i];
            if (c != STD_ALPHABET.charAt(i)) {
                isStd = false;
            }
            if (c != URL_ALPHABET.charAt(i)) {
                isUrl = false;
            }
        }
        if (isStd) {
            return 1;
        }
        return isUrl ? 2 : 0;
    }

    private static Base64.Decoder _resolveJdkDecoder(char[] table,
            PaddingReadBehaviour paddingReadBehaviour, char paddingChar)
    {
        int kind = _detectRfc4648Alphabet(table);
        if (kind == 0) {
            return null;
        }
        if ((paddingReadBehaviour != PaddingReadBehaviour.PADDING_FORBIDDEN)
                && (paddingChar != '=') && (paddingChar != PADDING_CHAR_NONE)) {
            return null;
        }
        return (kind == 1) ? Base64.getDecoder() : Base64.getUrlDecoder();
    }

    private static Base64.Encoder _resolveJdkEncoder(char[] table,
            boolean writePadding, char paddingChar)
    {
        int kind = _detectRfc4648Alphabet(table);
        if (kind == 0) {
            return null;
        }
        if (writePadding && (paddingChar != '=')) {
            return null;
        }
        Base64.Encoder enc = (kind == 1) ? Base64.getEncoder() : Base64.getUrlEncoder();
        return writePadding ? enc : enc.withoutPadding();
    }

    /**
     * Returns the exact number of ASCII bytes produced when encoding {@code inputLen}
     * raw bytes using this variant without inserting linefeeds.
     *
     * @throws IllegalArgumentException if {@code inputLen < 0}
     * @since 3.4
     */
    public long encodedLengthWithoutLinefeeds(int inputLen)
    {
        if (inputLen < 0) {
            throw new IllegalArgumentException("Negative input length: " + inputLen);
        }
        return _writePadding
                ? (((long) inputLen + 2L) / 3L) * 4L
                : (((long) inputLen * 4L + 2L) / 3L);
    }

    /**
     * Fast-path decoder for a contiguous slice of pure ASCII Base64 bytes (no whitespace,
     * JSON escapes, or non-standard alphabet).
     *<p>
     * Returns {@code null} when the fast path cannot be used and the caller must fall back
     * to full streaming decoding: namely when this variant uses a non-RFC4648 alphabet or
     * custom padding character, when the input contains whitespace/escapes/invalid bytes or
     * padding disallowed by this variant, or when the decoded length exceeds {@code maxDecodedLen}.
     *
     * @throws IndexOutOfBoundsException if {@code offset}/{@code len} are out of range for {@code input}
     * @throws IllegalArgumentException if {@code maxDecodedLen < 0}
     * @since 3.4
     */
    public byte[] tryDecodeAsciiBytes(byte[] input, int offset, int len, int maxDecodedLen)
    {
        Objects.checkFromIndexSize(offset, len, input.length);
        if (maxDecodedLen < 0) {
            throw new IllegalArgumentException("Negative maxDecodedLen: " + maxDecodedLen);
        }
        final Base64.Decoder dec = _jdkDecoder;
        if (dec == null) {
            return null;
        }
        if (len == 0) {
            return EMPTY_BYTES;
        }
        final int rem = len & 3;
        if (rem == 1) {
            return null;
        }
        final int end = offset + len;
        int pad = 0;
        if (rem == 0) {
            if (input[end - 1] == '=') {
                // Must match streaming decoder: padding '=' is accepted only when padding
                // is not forbidden, _paddingChar is '=', and _asciiToBase64['='] maps to padding.
                if ((_paddingReadBehaviour == PaddingReadBehaviour.PADDING_FORBIDDEN)
                        || (_paddingChar != '=')
                        || (_asciiToBase64['='] != BASE64_VALUE_PADDING)) {
                    return null;
                }
                pad = (input[end - 2] == '=') ? 2 : 1;
            }
        } else {
            if ((_paddingReadBehaviour == PaddingReadBehaviour.PADDING_REQUIRED)
                    || (input[end - 1] == '=')) {
                return null;
            }
        }
        final long decodedLen = ((long) (len >> 2)) * 3L + ((rem == 0) ? -pad : (rem - 1));
        if (decodedLen > maxDecodedLen) {
            return null;
        }
        try {
            ByteBuffer out = dec.decode(ByteBuffer.wrap(input, offset, len));
            byte[] arr = out.array();
            if ((out.position() == 0) && (out.limit() == arr.length)) {
                return arr;
            }
            return Arrays.copyOfRange(arr, out.position(), out.limit());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Encodes the complete range {@code input[inputOffset .. inputOffset + inputLen)}
     * (including any trailing 1- or 2-byte partial block and padding if enabled) into
     * {@code output[outputOffset .. outputOffset + encodedLengthWithoutLinefeeds(inputLen))},
     * without inserting linefeeds and without modifying any bytes outside that output range.
     *
     * @return Updated {@code outputOffset} pointing immediately after the written bytes
     * @throws IndexOutOfBoundsException if input or output ranges are out of bounds
     * @since 3.4
     */
    public int encodeWithoutLinefeeds(byte[] input, int inputOffset, int inputLen,
            byte[] output, int outputOffset)
    {
        Objects.checkFromIndexSize(inputOffset, inputLen, input.length);
        final long encodedLenLong = encodedLengthWithoutLinefeeds(inputLen);
        if ((outputOffset < 0) || (encodedLenLong > (long) output.length - outputOffset)) {
            throw new IndexOutOfBoundsException(String.format(
                    "Output range [%d, +%d) out of bounds for length %d",
                    outputOffset, encodedLenLong, output.length));
        }
        if (inputLen == 0) {
            return outputOffset;
        }
        final Base64.Encoder enc = _jdkEncoder;
        if ((enc != null) && (outputOffset == 0) && (inputOffset == 0) && (inputLen == input.length)) {
            return enc.encode(input, output);
        }
        final byte[] table = _base64ToAsciiB;
        int inPtr = inputOffset;
        final int inputEnd = inputOffset + inputLen;
        final int safeEnd = inputEnd - 3;
        int outPtr = outputOffset;
        while (inPtr <= safeEnd) {
            int b24 = ((input[inPtr++] & 0xFF) << 16)
                    | ((input[inPtr++] & 0xFF) << 8)
                    | (input[inPtr++] & 0xFF);
            output[outPtr++] = table[(b24 >> 18) & 0x3F];
            output[outPtr++] = table[(b24 >> 12) & 0x3F];
            output[outPtr++] = table[(b24 >> 6) & 0x3F];
            output[outPtr++] = table[b24 & 0x3F];
        }
        final int left = inputEnd - inPtr;
        if (left > 0) {
            int b24 = (input[inPtr++] & 0xFF) << 16;
            if (left == 2) {
                b24 |= (input[inPtr] & 0xFF) << 8;
            }
            outPtr = encodeBase64Partial(b24, left, output, outPtr);
        }
        return outPtr;
    }

    /**
     * Method that encodes given right-aligned (LSB) 24-bit value
     * into 4 base64 bytes (ascii), stored in given result buffer.
     *
     * @param b24 3-byte value to encode
     * @param buffer Output buffer to append characters (as bytes) to
     * @param outPtr Starting position within {@code buffer} to append encoded characters
     *
     * @return Pointer in output buffer after appending 4 encoded characters
     */
    public int encodeBase64Chunk(int b24, byte[] buffer, int outPtr)
    {
        buffer[outPtr++] = _base64ToAsciiB[(b24 >> 18) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiB[(b24 >> 12) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiB[(b24 >> 6) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiB[b24 & 0x3F];
        return outPtr;
    }

    /**
     * Method that outputs partial chunk (which only encodes one
     * or two bytes of data). Data given is still aligned same as if
     * it as full data; that is, missing data is at the "right end"
     * (LSB) of int.
     *
     * @param bits 24-bit chunk containing 1 or 2 bytes to encode
     * @param outputBytes Number of input bytes to encode (either 1 or 2)
     * @param buffer Output buffer to append characters to
     * @param outPtr Starting position within {@code buffer} to append encoded characters
     *
     * @return Pointer in output buffer after appending encoded characters (2, 3 or 4)
     */
    public int encodeBase64Partial(int bits, int outputBytes, byte[] buffer, int outPtr)
    {
        buffer[outPtr++] = _base64ToAsciiB[(bits >> 18) & 0x3F];
        buffer[outPtr++] = _base64ToAsciiB[(bits >> 12) & 0x3F];
        if (usesPadding()) {
            byte pb = (byte) _paddingChar;
            buffer[outPtr++] = (outputBytes == 2) ?
                _base64ToAsciiB[(bits >> 6) & 0x3F] : pb;
            buffer[outPtr++] = pb;
        } else {
            if (outputBytes == 2) {
                buffer[outPtr++] = _base64ToAsciiB[(bits >> 6) & 0x3F];
            }
        }
        return outPtr;
    }

    /*
    /**********************************************************
    /* Convenience conversion methods for String to/from bytes use case
    /**********************************************************
     */

    /**
     * Convenience method for converting given byte array as base64 encoded
     * String using this variant's settings.
     * Resulting value is "raw", that is, not enclosed in double-quotes.
     *
     * @param input Byte array to encode
     *
     * @return Base64 encoded String of encoded {@code input} bytes, not surrounded by quotes
     */
    public String encode(byte[] input)
    {
        return encode(input, false);
    }

    /**
     * Convenience method for converting given byte array as base64 encoded String
     * using this variant's settings, optionally enclosed in double-quotes.
     * Linefeeds added, if needed, are expressed as 2-character JSON (and Java source)
     * escape sequence of backslash + `n`.
     *
     * @param input Byte array to encode
     * @param addQuotes Whether to surround resulting value in double quotes or not
     *
     * @return Base64 encoded String of encoded {@code input} bytes, possibly
     *     surrounded by quotes (if {@code addQuotes} enabled)
     */
    public String encode(byte[] input, boolean addQuotes)
    {
        return _encodeToString(input, addQuotes, JSON_ESCAPED_LF);
    }

    /**
     * Convenience method for converting given byte array as base64 encoded String
     * using this variant's settings, optionally enclosed in double-quotes.
     * Linefeed character to use is passed explicitly.
     *
     * @param input Byte array to encode
     * @param addQuotes Whether to surround resulting value in double quotes or not
     * @param linefeed Linefeed to use for encoded content
     *
     * @return Base64 encoded String of encoded {@code input} bytes
     *
     * @throws NullPointerException if {@code linefeed} is {@code null}
     */
    public String encode(byte[] input, boolean addQuotes, String linefeed)
    {
        // 07-Sep-2026, tatu: [core#1674] Was implicitly allowed before (appended
        //   as literal "null"); rejected explicitly now
        Objects.requireNonNull(linefeed, "Argument \"linefeed\" cannot be null");
        return _encodeToString(input, addQuotes, linefeed);
    }

    // 23-Aug-2026, pjfanning: Encodes straight into an exactly-sized char[] rather
    //   than appending char-at-a-time to a StringBuilder: measured 2-4x faster,
    //   the win coming from the bulk array stores (merely fixing the old 1.375x
    //   capacity estimate, which under-shoots for shorter line lengths, recovers
    //   much less).
    private String _encodeToString(byte[] input, boolean addQuotes, String linefeed)
    {
        final int inputEnd = input.length;
        final int lfLen = linefeed.length();
        // Guard degenerate/unvalidated line lengths: loop below emits a linefeed
        // after every chunk once the counter cannot stay positive
        final int chunksPerLine = Math.max(1, getMaxLineLength() >> 2);

        final char[] buffer = new char[_encodedLength(inputEnd, addQuotes, lfLen, chunksPerLine)];
        int outPtr = 0;
        if (addQuotes) {
            buffer[outPtr++] = '"';
        }

        int chunksBeforeLF = chunksPerLine;

        // Ok, first we loop through all full triplets of data:
        int inputPtr = 0;
        final int safeInputEnd = inputEnd-3; // to get only full triplets

        while (inputPtr <= safeInputEnd) {
            // First, mash 3 bytes into lsb of 32-bit int
            int b24 = (input[inputPtr++]) << 8;
            b24 |= (input[inputPtr++]) & 0xFF;
            b24 = (b24 << 8) | ((input[inputPtr++]) & 0xFF);
            outPtr = encodeBase64Chunk(b24, buffer, outPtr);
            if (--chunksBeforeLF <= 0) {
                linefeed.getChars(0, lfLen, buffer, outPtr);
                outPtr += lfLen;
                chunksBeforeLF = chunksPerLine;
            }
        }

        // And then we may have 1 or 2 leftover bytes to encode
        final int inputLeft = inputEnd - inputPtr; // 0, 1 or 2
        if (inputLeft > 0) {
            int b24 = (input[inputPtr++]) << 16;
            if (inputLeft == 2) {
                b24 |= ((input[inputPtr]) & 0xFF) << 8;
            }
            outPtr = encodeBase64Partial(b24, inputLeft, buffer, outPtr);
        }

        if (addQuotes) {
            buffer[outPtr++] = '"';
        }
        return new String(buffer, 0, outPtr);
    }

    // Exact number of characters {@link #_encodeToString} will produce.
    private int _encodedLength(int inputLength, boolean addQuotes,
            int linefeedLength, int chunksPerLine)
    {
        final int fullChunks = inputLength / 3;
        long len = 4L * fullChunks;
        // Note: linefeed is written whenever a chunk completes a line, including
        // the last chunk -- so a trailing linefeed is possible (existing behavior)
        len += (long) linefeedLength * (fullChunks / chunksPerLine);
        final int leftover = inputLength - (fullChunks * 3);
        if (leftover > 0) {
            // 4 chars when padded; otherwise 2 chars for 1 byte, 3 for 2 bytes
            len += usesPadding() ? 4 : (leftover + 1);
        }
        if (addQuotes) {
            len += 2;
        }
        // 07-Sep-2026, tatu: [core#1674] Overflow unchecked, as before: encoding
        //   alone maxes at 4/3 * 2^31, always negative when cast. But `linefeed`
        //   is unbounded, so `len` can wrap positive and undersize the buffer.
        return (int) len;
    }

    /**
     * Convenience method for decoding contents of a Base64-encoded String,
     * using this variant's settings.
     *
     * @param input Base64-encoded input String to decode
     *
     * @return Byte array of decoded contents
     *
     * @throws IllegalArgumentException if input is not valid base64 encoded data
     */
    public byte[] decode(String input) throws IllegalArgumentException
    {
        // 28-Nov-2026, dnlee: [core#1844] Bound the decoded size, retaining the default
        // initial size for large inputs. Widen before multiplying to avoid overflow.
        int initialSize = (int) Math.min(500L, (input.length() * 3L) / 4L);
        try (ByteArrayBuilder b = new ByteArrayBuilder(initialSize)) {
            decode(input, b);
            return b.toByteArray();
        }
    }

    /**
     * Convenience method for decoding contents of a Base64-encoded String,
     * using this variant's settings
     * and appending decoded binary data using provided {@link ByteArrayBuilder}.
     *<p>
     * NOTE: builder will NOT be reset before decoding (nor cleared afterwards);
     * assumption is that caller will ensure it is given in proper state, and
     * used as appropriate afterwards.
     *
     * @param str Input to decode
     * @param builder Builder used for assembling decoded content
     *
     * @throws IllegalArgumentException if input is not valid base64 encoded data
     */
    public void decode(String str, ByteArrayBuilder builder) throws IllegalArgumentException
    {
        int ptr = 0;
        int len = str.length();

    main_loop:
        while (true) {
            // first, we'll skip preceding white space, if any
            char ch;
            do {
                if (ptr >= len) {
                    break main_loop;
                }
                ch = str.charAt(ptr++);
            } while (ch <= INT_SPACE);
            int bits = decodeBase64Char(ch);
            if (bits < 0) {
                _reportInvalidBase64(ch, 0, null);
            }
            int decodedData = bits;
            // then second base64 char; can't get padding yet, nor ws
            if (ptr >= len) {
                _reportBase64EOF();
            }
            ch = str.charAt(ptr++);
            bits = decodeBase64Char(ch);
            if (bits < 0) {
                _reportInvalidBase64(ch, 1, null);
            }
            decodedData = (decodedData << 6) | bits;
            // third base64 char; can be padding, but not ws
            if (ptr >= len) {
                // but as per [JACKSON-631] can be end-of-input, iff padding is not required
                if (!requiresPaddingOnRead()) {
                    decodedData >>= 4;
                    builder.append(decodedData);
                    break;
                }
                _reportBase64EOF();
            }
            ch = str.charAt(ptr++);
            bits = decodeBase64Char(ch);

            // First branch: can get padding (-> 1 byte)
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    _reportInvalidBase64(ch, 2, null);
                }
                if (!acceptsPaddingOnRead()) {
                    _reportBase64UnexpectedPadding();
                }
                // Ok, must get padding
                if (ptr >= len) {
                    _reportBase64EOF();
                }
                ch = str.charAt(ptr++);
                if (!usesPaddingChar(ch)) {
                    _reportInvalidBase64(ch, 3, "expected padding character '"+getPaddingChar()+"'");
                }
                // Got 12 bits, only need 8, need to shift
                decodedData >>= 4;
                builder.append(decodedData);
                continue;
            }
            // Nope, 2 or 3 bytes
            decodedData = (decodedData << 6) | bits;
            // fourth and last base64 char; can be padding, but not ws
            if (ptr >= len) {
                // but as per [JACKSON-631] can be end-of-input, iff padding on read is not required
                if (!requiresPaddingOnRead()) {
                    decodedData >>= 2;
                    builder.appendTwoBytes(decodedData);
                    break;
                }
                _reportBase64EOF();
            }
            ch = str.charAt(ptr++);
            bits = decodeBase64Char(ch);
            if (bits < 0) {
                if (bits != Base64Variant.BASE64_VALUE_PADDING) {
                    _reportInvalidBase64(ch, 3, null);
                }
                if (!acceptsPaddingOnRead()) {
                    _reportBase64UnexpectedPadding();
                }
                decodedData >>= 2;
                builder.appendTwoBytes(decodedData);
            } else {
                // otherwise, our triple is now complete
                decodedData = (decodedData << 6) | bits;
                builder.appendThreeBytes(decodedData);
            }
        }
    }

    /*
    /**********************************************************
    /* Overridden standard methods
    /**********************************************************
     */

    @Override
    public String toString() { return _name; }

    @Override
    public boolean equals(Object o) {
        // identity comparison should be fine
        // 26-Oct-2020, tatu: ... not any more with 2.12
        if (o == this) return true;
        if (o == null || o.getClass() != getClass()) return false;

        Base64Variant other = (Base64Variant) o;
        return (other._paddingChar == _paddingChar)
                && (other._maxLineLength == _maxLineLength)
                && (other._writePadding == _writePadding)
                && (other._paddingReadBehaviour == _paddingReadBehaviour)
                && (_name.equals(other._name))
                ;
    }

    @Override
    public int hashCode() {
        return _name.hashCode();
    }

    /*
    /**********************************************************
    /* Internal helper methods
    /**********************************************************
     */

    /**
     * @param ch Character to report on
     * @param bindex Relative index within base64 character unit; between 0
     *   and 3 (as unit has exactly 4 characters)
     * @param msg Base message to use for exception
     */
    protected void _reportInvalidBase64(char ch, int bindex, String msg)
        throws IllegalArgumentException
    {
        String base;
        if (ch <= INT_SPACE) {
            base = "Illegal white space character (code 0x"+Integer.toHexString(ch)+") as character #"+(bindex+1)+" of 4-char base64 unit: can only used between units";
        } else if (usesPaddingChar(ch)) {
            base = "Unexpected padding character ('"+getPaddingChar()+"') as character #"+(bindex+1)+" of 4-char base64 unit: padding only legal as 3rd or 4th character";
        } else if (!Character.isDefined(ch) || Character.isISOControl(ch)) {
            // Not sure if we can really get here... ? (most illegal xml chars are caught at lower level)
            base = "Illegal character (code 0x"+Integer.toHexString(ch)+") in base64 content";
        } else {
            base = "Illegal character '"+ch+"' (code 0x"+Integer.toHexString(ch)+") in base64 content";
        }
        if (msg != null) {
            base = base + ": " + msg;
        }
        throw new IllegalArgumentException(base);
    }

    protected void _reportBase64EOF() throws IllegalArgumentException {
        throw new IllegalArgumentException(missingPaddingMessage());
    }

    protected void _reportBase64UnexpectedPadding() throws IllegalArgumentException {
        throw new IllegalArgumentException(unexpectedPaddingMessage());
    }

    /**
     * Helper method that will construct a message to use in exceptions for cases where input ends
     * prematurely in place where padding is not expected.
     *
     * @return Exception message for indicating "unexpected padding" case
     *
     * @since 2.12
     */
    protected String unexpectedPaddingMessage() {
        return String.format("Unexpected end of base64-encoded String: base64 variant '%s' expects no padding at the end while decoding. This Base64Variant might have been incorrectly configured",
                getName());
    }

    /**
     * Helper method that will construct a message to use in exceptions for cases where input ends
     * prematurely in place where padding would be expected.
     *
     * @return Exception message for indicating "missing padding" case
     */
    public String missingPaddingMessage() { // !!! TODO: why is this 'public'?
        return String.format("Unexpected end of base64-encoded String: base64 variant '%s' expects padding (one or more '%c' characters) at the end. This Base64Variant might have been incorrectly configured",
                getName(), getPaddingChar());
    }
}

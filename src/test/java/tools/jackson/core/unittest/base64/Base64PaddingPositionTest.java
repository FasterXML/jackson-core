package tools.jackson.core.unittest.base64;

import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.Base64Variant;
import tools.jackson.core.Base64Variants;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Padding is only legal at the end of Base64 content (RFC 4648, section 3.2):
// content that continues after it must be rejected, not decoded as a further unit
class Base64PaddingPositionTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    // Each of these decodes, unit by unit, to the same bytes as a single
    // properly padded value: "QUE=" / "QUFBQUE=" respectively
    private final static String[] CONTENT_AFTER_PADDING = new String[] {
        "QQ==QQ==", "QUE=QUE=", "QQ==QUE=", "QUFBQQ==QUFB"
    };

    private final static String EXP_MSG = "Unexpected base64 content after padding";

    @Test
    void contentAfterPaddingFails() throws Exception
    {
        for (String b64 : CONTENT_AFTER_PADDING) {
            final String doc = _doc(b64);
            for (int mode : ALL_MODES) {
                try (JsonParser p = createParser(mode, doc)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    StreamReadException e = assertThrows(StreamReadException.class,
                            () -> p.getBinaryValue());
                    verifyException(e, EXP_MSG);
                }
                // ... and same for the streaming accessor
                try (JsonParser p = createParser(mode, doc)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    StreamReadException e = assertThrows(StreamReadException.class,
                            () -> p.readBinaryValue(new ByteArrayOutputStream()));
                    verifyException(e, EXP_MSG);
                }
            }
        }
    }

    @Test
    void contentAfterPaddingFailsAsync() throws Exception
    {
        for (String b64 : CONTENT_AFTER_PADDING) {
            final byte[] doc = utf8Bytes(_doc(b64));
            for (AsyncInput input : AsyncInput.values()) {
                try (AsyncReaderWrapper p = input.wrap(JSON_F, 1000, doc)) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    StreamReadException e = assertThrows(StreamReadException.class,
                            () -> p.getBinaryValue());
                    verifyException(e, EXP_MSG);
                }
            }
        }
    }

    @Test
    void contentAfterPaddingFailsForVariantDecode() throws Exception
    {
        for (String b64 : CONTENT_AFTER_PADDING) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Base64Variants.MIME.decode(b64));
            verifyException(e, EXP_MSG);
        }
    }

    // Trailing padding itself must keep working, for all unit lengths
    @Test
    void paddingAtEndStillAccepted() throws Exception
    {
        _verifyDecodes("QQ==", new byte[] { 'A' });
        _verifyDecodes("QUE=", new byte[] { 'A', 'A' });
        _verifyDecodes("QUFB", new byte[] { 'A', 'A', 'A' });
        _verifyDecodes("QUFBQQ==", new byte[] { 'A', 'A', 'A', 'A' });
    }

    private void _verifyDecodes(String b64, byte[] exp) throws Exception
    {
        final String doc = _doc(b64);
        for (int mode : ALL_MODES) {
            try (JsonParser p = createParser(mode, doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(exp, p.getBinaryValue());
            }
            try (JsonParser p = createParser(mode, doc)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                p.readBinaryValue(bytes);
                assertArrayEquals(exp, bytes.toByteArray());
            }
        }
        for (AsyncInput input : AsyncInput.values()) {
            try (AsyncReaderWrapper p = input.wrap(JSON_F, 1000, utf8Bytes(doc))) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(exp, p.getBinaryValue());
            }
        }
        final Base64Variant b64v = Base64Variants.MIME;
        assertArrayEquals(exp, b64v.decode(b64));
    }

    private String _doc(String b64) {
        return "[\"" + b64 + "\"]";
    }
}

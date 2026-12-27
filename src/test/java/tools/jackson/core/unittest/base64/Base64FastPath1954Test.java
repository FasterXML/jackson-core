package tools.jackson.core.unittest.base64;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.unittest.testutil.ThrottledInputStream;
import tools.jackson.core.util.BufferRecycler;
import tools.jackson.core.util.RecyclerPool;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for [core#1954]: fast-path Base64 encoding/decoding in
 * {@link Base64Variant}, {@link tools.jackson.core.json.UTF8StreamJsonParser},
 * and {@link tools.jackson.core.json.UTF8JsonGenerator}.
 */
class Base64FastPath1954Test
    extends JacksonCoreTestBase
{
    private final JsonFactory JSON_F = newStreamFactory();

    private static byte[] randomBytes(int len, long seed) {
        byte[] b = new byte[len];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static final class CountingOutputStream extends OutputStream {
        final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
        int writeCalls;

        @Override public void write(int b) {
            writeCalls++;
            delegate.write(b);
        }

        @Override public void write(byte[] b, int off, int len) {
            writeCalls++;
            delegate.write(b, off, len);
        }
    }

    @Test
    void roundtripAllVariantsAndCriticalLengths() throws Exception
    {
        final Base64Variant[] variants = {
            Base64Variants.MIME,
            Base64Variants.MIME_NO_LINEFEEDS,
            Base64Variants.PEM,
            Base64Variants.MODIFIED_FOR_URL,
            Base64Variants.MIME_NO_LINEFEEDS.withPaddingAllowed(),
            Base64Variants.MIME_NO_LINEFEEDS.withWritePadding(false).withPaddingForbidden(),
            Base64Variants.MIME_NO_LINEFEEDS.withWritePadding(false).withPaddingAllowed()
        };
        final int[] lengths = {
            0, 1, 2, 3, 4, 5, 6, 7, 47, 48, 49, 127, 128, 129,
            512, 1500, 1501, 2048, 4096, 5999, 6000, 6001, 8000, 16384, 32768
        };

        for (Base64Variant variant : variants) {
            for (int len : lengths) {
                final byte[] input = randomBytes(len, 1000L + len);

                // 1. Root value roundtrip
                final ByteArrayOutputStream rootOut = new ByteArrayOutputStream();
                try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), rootOut)) {
                    g.writeBinary(variant, input, 0, input.length);
                }
                final byte[] rootJson = rootOut.toByteArray();
                assertEquals(variant.encode(input, true), new String(rootJson, StandardCharsets.UTF_8),
                        "Encoded output mismatch for variant=" + variant.getName() + " len=" + len);

                // byte[] parser (hits contiguous fast path)
                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), rootJson)) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(input, p.getBinaryValue(variant));
                    assertNull(p.nextToken());
                }

                // byte[] parser with non-zero offset
                byte[] padded = new byte[rootJson.length + 10];
                System.arraycopy(rootJson, 0, padded, 5, rootJson.length);
                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), padded, 5, rootJson.length)) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(input, p.getBinaryValue(variant));
                    assertNull(p.nextToken());
                }

                // InputStream (tests 8KB buffer boundary for large inputs)
                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), new ByteArrayInputStream(rootJson))) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(input, p.getBinaryValue(variant));
                    assertNull(p.nextToken());
                }

                // ThrottledInputStream (forces streaming fallback)
                if (len <= 4096) {
                    try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(),
                            new ThrottledInputStream(rootJson, 7))) {
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        assertArrayEquals(input, p.getBinaryValue(variant));
                        assertNull(p.nextToken());
                    }
                }

                // 2. Nested inside JSON object (non-zero _outputTail & _inputPtr)
                final ByteArrayOutputStream objOut = new ByteArrayOutputStream();
                try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), objOut)) {
                    g.writeStartObject();
                    g.writeStringProperty("id", "doc-" + len);
                    g.writeName("payload");
                    g.writeBinary(variant, input, 0, input.length);
                    g.writeNumberProperty("size", len);
                    g.writeEndObject();
                }
                final byte[] objJson = objOut.toByteArray();

                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), objJson)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    assertEquals("id", p.nextName());
                    assertEquals("doc-" + len, p.nextStringValue());
                    assertEquals("payload", p.nextName());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(input, p.getBinaryValue(variant));
                    assertEquals("size", p.nextName());
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(len, p.getIntValue());
                    assertToken(JsonToken.END_OBJECT, p.nextToken());
                }
            }
        }
    }

    @Test
    void noExtraFlushesOnManyBinaryValuesInArray() throws Exception
    {
        // Regression test for B2: writing 1,000 values of 64/128/256/1024 bytes must keep
        // OutputStream.write() calls proportional to total output / 8000B buffer, NOT ~1,000!
        final int count = 1000;
        // Exact match with baseline 8000B buffer packing (0 extra flushes at every size!)
        final int[][] sizeAndMaxWrites = {
            { 64, 13 },
            { 128, 23 },
            { 256, 45 },
            { 1024, 173 },
            { 2048, 343 },
            { 3000, 502 },
            { 4096, 685 },
            { 6000, 1002 }
        };
        for (int[] pair : sizeAndMaxWrites) {
            final int size = pair[0];
            final int maxWrites = pair[1];
            final byte[] payload = randomBytes(size, 555L + size);
            final CountingOutputStream cos = new CountingOutputStream();
            try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), cos)) {
                g.writeStartArray();
                for (int i = 0; i < count; i++) {
                    g.writeBinary(Base64Variants.MIME_NO_LINEFEEDS, payload, 0, payload.length);
                }
                g.writeEndArray();
            }
            assertTrue(cos.writeCalls <= maxWrites,
                    "Too many OutputStream.write() calls for " + count + "x" + size + "B: got "
                            + cos.writeCalls + ", expected <= " + maxWrites);

            // Verify every single element decodes back cleanly
            try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), cos.delegate.toByteArray())) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                for (int i = 0; i < count; i++) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(payload, p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS));
                }
                assertToken(JsonToken.END_ARRAY, p.nextToken());
            }
        }
    }

    @Test
    void subArraySliceEncodeNeverLeaksAdjacentBytes() throws Exception
    {
        final byte[] backing = randomBytes(7000, 42L);
        final int[] slices = { 0, 1, 2, 3, 5, 64, 128, 512, 4096, 6001 };

        for (Base64Variant variant : new Base64Variant[] {
                Base64Variants.MIME_NO_LINEFEEDS, Base64Variants.MODIFIED_FOR_URL }) {
            for (int len : slices) {
                final int off = 37;
                final byte[] expected = new byte[len];
                System.arraycopy(backing, off, expected, 0, len);

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), out)) {
                    g.writeBinary(variant, backing, off, len);
                }
                assertEquals(variant.encode(expected, true), out.toString(StandardCharsets.UTF_8));
                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), out.toByteArray())) {
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    assertArrayEquals(expected, p.getBinaryValue(variant));
                }
            }
        }
    }

    @Test
    void directFastDecodeAndBoundsValidation()
    {
        // T4: prove fast decode actually runs (returns non-null!) for eligible variants
        final byte[] raw = randomBytes(130, 888L);
        final byte[] paddedInput = ("XXXXX" + Base64Variants.MIME_NO_LINEFEEDS.encode(raw, false) + "YYYYY")
                .getBytes(StandardCharsets.UTF_8);
        final int b64Len = paddedInput.length - 10;

        // Non-zero offset, exact maxDecodedLen -> must return non-null exact decoded bytes
        byte[] decoded = Base64Variants.MIME_NO_LINEFEEDS.tryDecodeAsciiBytes(paddedInput, 5, b64Len, raw.length);
        assertNotNull(decoded, "Fast decode must handle standard MIME_NO_LINEFEEDS");
        assertArrayEquals(raw, decoded);

        // Over maxDecodedLen by 1 byte -> must return null
        assertNull(Base64Variants.MIME_NO_LINEFEEDS.tryDecodeAsciiBytes(paddedInput, 5, b64Len, raw.length - 1));

        // URL-safe unpadded -> must return non-null exact decoded bytes
        byte[] urlBytes = Base64Variants.MODIFIED_FOR_URL.encode(raw, false).getBytes(StandardCharsets.UTF_8);
        byte[] urlDecoded = Base64Variants.MODIFIED_FOR_URL.tryDecodeAsciiBytes(urlBytes, 0, urlBytes.length, raw.length);
        assertNotNull(urlDecoded, "Fast decode must handle MODIFIED_FOR_URL");
        assertArrayEquals(raw, urlDecoded);

        // Bounds checks on both public methods
        assertThrows(IndexOutOfBoundsException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.tryDecodeAsciiBytes(new byte[8], 0, 9, 100));
        assertThrows(IndexOutOfBoundsException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.tryDecodeAsciiBytes(new byte[8], 4, -4, 100));
        assertThrows(IllegalArgumentException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.tryDecodeAsciiBytes(new byte[4], 0, 4, -1));
        assertThrows(IndexOutOfBoundsException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.encodeWithoutLinefeeds(new byte[3], 0, 4, new byte[8], 0));
        assertThrows(IndexOutOfBoundsException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.encodeWithoutLinefeeds(new byte[3], 0, 3, new byte[3], 0));
        assertThrows(IllegalArgumentException.class,
                () -> Base64Variants.MIME_NO_LINEFEEDS.encodedLengthWithoutLinefeeds(-1));
    }

    @Test
    void parityAcrossAllDecodeBackendsIncludingUrlAndNoWritePaddingVariants() throws Exception
    {
        // T1 & T2: verify exact parity between byte[] (fast path), 1-byte ThrottledInputStream (slow path),
        // Reader, and getString()->getBinaryValue() across all padding/variant combinations including B1 cases!
        final String stdAlpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        final Base64Variant stdNoWritePad = new Base64Variant("STD-NOPAD", stdAlpha, false, (char) 0, Integer.MAX_VALUE);
        final Base64Variant urlCopyWithPad = new Base64Variant(Base64Variants.MODIFIED_FOR_URL,
                "URL-COPY-PAD", true, (char) 61, Integer.MAX_VALUE);
        final Base64Variant mimeCopyNoPadChar = new Base64Variant(Base64Variants.MIME_NO_LINEFEEDS,
                "MIME-COPY-NOPAD", false, (char) 0, Integer.MAX_VALUE);

        final Base64Variant[] variants = {
            Base64Variants.MIME_NO_LINEFEEDS.withPaddingRequired(),
            Base64Variants.MIME_NO_LINEFEEDS.withPaddingForbidden(),
            Base64Variants.MIME_NO_LINEFEEDS.withPaddingAllowed(),
            Base64Variants.MODIFIED_FOR_URL,
            Base64Variants.MODIFIED_FOR_URL.withPaddingAllowed(),
            Base64Variants.MODIFIED_FOR_URL.withPaddingRequired(),
            urlCopyWithPad,
            urlCopyWithPad.withPaddingAllowed(),
            stdNoWritePad,
            stdNoWritePad.withPaddingAllowed(),
            stdNoWritePad.withPaddingRequired(),
            mimeCopyNoPadChar,
            mimeCopyNoPadChar.withPaddingAllowed(),
            mimeCopyNoPadChar.withPaddingRequired()
        };

        final String[] cases = {
            "\"\"",
            "\"AA==\"", "\"AAA=\"", "\"AAAA\"",
            "\"AA\"", "\"AAA\"",
            "\"AB==\"", "\"AAB=\"", "\"AB\"", "\"AAB\"",
            "\"AA==AA==\"",
            "\"A\"", "\"AAAAA\"", "\"AA=\"", "\"=AAA\"", "\"A=AA\"", "\"AA=A\"",
            "\"===\"", "\"====\"", "\"A===\"",
            "\"AA!A\"", "\"AA-A\"", "\"AA+A\"", "\"AA/A\"", "\"AA_A\"",
            "\"AA\u00e9A\""
        };

        for (Base64Variant v : variants) {
            for (String json : cases) {
                final byte[] wrappedBytes = ("[" + json + ",42]").getBytes(StandardCharsets.UTF_8);
                final String wrappedStr = "[" + json + ",42]";

                // Reference: 1-byte ThrottledInputStream (guaranteed to use existing streaming decoder)
                byte[] refBytes = null;
                boolean refFailed = false;
                try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(),
                        new ThrottledInputStream(wrappedBytes, 1))) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    refBytes = p.getBinaryValue(v);
                    assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                    assertEquals(42, p.getIntValue());
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                } catch (StreamReadException expected) {
                    refFailed = true;
                }

                // Compare byte[] parser (hits fast path when eligible)
                if (refFailed) {
                    assertThrows(StreamReadException.class, () -> {
                        try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), wrappedBytes)) {
                            assertToken(JsonToken.START_ARRAY, p.nextToken());
                            assertToken(JsonToken.VALUE_STRING, p.nextToken());
                            p.getBinaryValue(v);
                        }
                    }, "byte[] parser must match throttled failure for variant=" + v.getName()
                            + "/" + v.paddingReadBehaviour() + " input=" + json);
                } else {
                    try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), wrappedBytes)) {
                        assertToken(JsonToken.START_ARRAY, p.nextToken());
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        assertArrayEquals(refBytes, p.getBinaryValue(v),
                                "byte[] parser must match throttled result for variant=" + v.getName()
                                        + "/" + v.paddingReadBehaviour() + " input=" + json);
                        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                        assertEquals(42, p.getIntValue());
                        assertToken(JsonToken.END_ARRAY, p.nextToken());
                    }
                    // Also check Reader parser matches
                    try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), new StringReader(wrappedStr))) {
                        assertToken(JsonToken.START_ARRAY, p.nextToken());
                        assertToken(JsonToken.VALUE_STRING, p.nextToken());
                        assertArrayEquals(refBytes, p.getBinaryValue(v));
                        assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                        assertEquals(42, p.getIntValue());
                    }
                }
            }
        }
    }

    @Test
    void fallbackCasesEscapesWhitespaceNulTruncatedAndLocation() throws Exception
    {
        final byte[] expected = new byte[] { (byte) 0xFF, (byte) 0xEF, (byte) 0xFE, 0x01, 0x02, 0x03 };
        final String std = Base64Variants.MIME_NO_LINEFEEDS.encode(expected, false);
        assertTrue(std.contains("/"));

        // 1. Escaped forward slash / (PHP-style JSON)
        assertArrayEquals(expected, _decodeUtf8Bytes("\"" + std.replace("/", "\\/") + "\"",
                Base64Variants.MIME_NO_LINEFEEDS));

        // 2. Unicode escape u0041 (A) -> "\u0041AAA" == "AAAA" -> [0, 0, 0]
        assertArrayEquals(new byte[] { 0, 0, 0 },
                _decodeUtf8Bytes("\"\\u0041AAA\"", Base64Variants.MIME_NO_LINEFEEDS));

        // 3. Embedded whitespace & escaped newline (\n)
        final String withWhitespace = "\"  " + std.substring(0, 4) + " \\n " + std.substring(4) + " \"";
        assertArrayEquals(expected, _decodeUtf8Bytes(withWhitespace, Base64Variants.MIME_NO_LINEFEEDS));

        // 4. Multi-line MIME with literal \n inside JSON escape (tests D2 early scan stop)
        byte[] multiLineData = randomBytes(300, 321L);
        String mimeJson = Base64Variants.MIME.encode(multiLineData, true);
        assertTrue(mimeJson.contains("\\n"));
        assertArrayEquals(multiLineData, _decodeUtf8Bytes(mimeJson, Base64Variants.MIME));

        // 5. Embedded NUL, escaped quote, and unterminated string -> must fail with StreamReadException
        assertThrows(StreamReadException.class,
                () -> _decodeUtf8Bytes("\"AA\\u0000A\"", Base64Variants.MIME_NO_LINEFEEDS));
        assertThrows(StreamReadException.class,
                () -> _decodeUtf8Bytes("\"AA\\\"A\"", Base64Variants.MIME_NO_LINEFEEDS));
        assertThrows(StreamReadException.class, () -> {
            byte[] truncated = "\"AAAA".getBytes(StandardCharsets.UTF_8);
            try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), truncated)) {
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS);
            }
        });

        // 6. Location tracking after fast-path decode matches exact end of closing quote
        final byte[] objBytes = "{\"a\":\"AAAA\",\"b\":123}".getBytes(StandardCharsets.UTF_8);
        try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), objBytes)) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("a", p.nextName());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertArrayEquals(new byte[] { 0, 0, 0 }, p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS));
            TokenStreamLocation loc = p.currentLocation();
            assertEquals(1, loc.getLineNr());
            assertEquals(11L, loc.getByteOffset());
            assertEquals(12, loc.getColumnNr());
            assertEquals("b", p.nextName());
            assertEquals(123, p.nextIntValue(-1));
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    @Test
    void customAlphabetAndPaddingCharSkipFastPathCleanly() throws Exception
    {
        String customAlpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!?";
        Base64Variant custom = new Base64Variant("CUSTOM", customAlpha, true, (char) 46, Integer.MAX_VALUE);
        assertNull(custom.tryDecodeAsciiBytes("AAAA".getBytes(StandardCharsets.UTF_8), 0, 4, 100));

        String stdAlpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        Base64Variant dotPad = new Base64Variant("DOTPAD", stdAlpha, true, (char) 46, Integer.MAX_VALUE);
        assertNull(dotPad.tryDecodeAsciiBytes("AA..".getBytes(StandardCharsets.UTF_8), 0, 4, 100));

        for (Base64Variant v : new Base64Variant[] { custom, dotPad }) {
            byte[] data = randomBytes(513, 99L);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), out)) {
                g.writeBinary(v, data, 0, data.length);
            }
            assertEquals(v.encode(data, true), out.toString(StandardCharsets.UTF_8));
            try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), out.toByteArray())) {
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(data, p.getBinaryValue(v));
            }
        }
    }

    @Test
    void jdkSerializationPreservesFastPath() throws Exception
    {
        Base64Variant[] variants = {
            Base64Variants.MIME_NO_LINEFEEDS,
            Base64Variants.MODIFIED_FOR_URL,
            Base64Variants.MIME_NO_LINEFEEDS.withPaddingAllowed(),
            Base64Variants.MIME_NO_LINEFEEDS.withWritePadding(false).withPaddingAllowed()
        };
        byte[] data = randomBytes(512, 777L);

        for (Base64Variant orig : variants) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
                oos.writeObject(orig);
            }
            Base64Variant restored;
            try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
                restored = (Base64Variant) ois.readObject();
            }

            // Verify fast decode remains active after readResolve()
            byte[] encoded = restored.encode(data, false).getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(data, restored.tryDecodeAsciiBytes(encoded, 0, encoded.length, data.length));

            ByteArrayOutputStream jsonOut = new ByteArrayOutputStream();
            try (JsonGenerator g = JSON_F.createGenerator(ObjectWriteContext.empty(), jsonOut)) {
                g.writeBinary(restored, data, 0, data.length);
            }
            try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), jsonOut.toByteArray())) {
                assertToken(JsonToken.VALUE_STRING, p.nextToken());
                assertArrayEquals(data, p.getBinaryValue(restored));
            }
        }
    }

    @Test
    void streamReadConstraintsMaxStringLengthEnforced() throws Exception
    {
        JsonFactory limitedF = JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(100).build())
                .build();

        // Exactly at limit: 75 bytes -> 100 Base64 chars -> must succeed
        byte[] okData = randomBytes(75, 11L);
        byte[] okJson = ("\"" + Base64Variants.MIME_NO_LINEFEEDS.encode(okData, false) + "\"")
                .getBytes(StandardCharsets.UTF_8);
        try (JsonParser p = limitedF.createParser(ObjectReadContext.empty(), okJson)) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertArrayEquals(okData, p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS));
        }

        // Over limit: 76 bytes -> 104 Base64 chars -> must throw StreamConstraintsException
        byte[] overData = randomBytes(76, 12L);
        byte[] overJson = ("\"" + Base64Variants.MIME_NO_LINEFEEDS.encode(overData, false) + "\"")
                .getBytes(StandardCharsets.UTF_8);
        try (JsonParser p = limitedF.createParser(ObjectReadContext.empty(), overJson)) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertThrows(StreamConstraintsException.class,
                    () -> p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS));
        }
    }

    @Test
    void encodeWithoutLinefeedsDoesNotTouchBytesOutsideRange()
    {
        // Regression test: encodeWithoutLinefeeds must NEVER touch bytes before outputOffset or after end
        for (int inLen : new int[] { 1, 64, 127, 128, 129, 512 }) {
            byte[] input = randomBytes(inLen, 444L + inLen);
            int encLen = (int) Base64Variants.MIME_NO_LINEFEEDS.encodedLengthWithoutLinefeeds(inLen);
            byte[] out = new byte[encLen + 200];
            java.util.Arrays.fill(out, (byte) 35); // '#'
            int off = 10;
            int end = Base64Variants.MIME_NO_LINEFEEDS.encodeWithoutLinefeeds(input, 0, inLen, out, off);
            assertEquals(off + encLen, end);
            for (int i = 0; i < off; i++) {
                assertEquals((byte) 35, out[i], "Prefix byte modified at index " + i);
            }
            for (int i = end; i < out.length; i++) {
                assertEquals((byte) 35, out[i], "Suffix byte modified at index " + i + " for inLen=" + inLen);
            }
            assertEquals(Base64Variants.MIME_NO_LINEFEEDS.encode(input, false),
                    new String(out, off, encLen, StandardCharsets.UTF_8));
        }
    }

    @Test
    void encodedLengthHandlesLargeArraysAbove161GBWithoutOverflow()
    {
        // 1,610,612,737 raw bytes -> 2,147,483,656 Base64 bytes (exceeds Integer.MAX_VALUE)
        assertEquals(2_147_483_652L,
                Base64Variants.MIME_NO_LINEFEEDS.encodedLengthWithoutLinefeeds(1_610_612_737));
        assertEquals(2_863_311_532L,
                Base64Variants.MIME_NO_LINEFEEDS.encodedLengthWithoutLinefeeds(Integer.MAX_VALUE));
        assertEquals(2_863_311_530L,
                Base64Variants.MODIFIED_FOR_URL.encodedLengthWithoutLinefeeds(Integer.MAX_VALUE));
    }

    @Test
    void customSmallBufferRecyclerWorksForBase64Write() throws Exception
    {
        // Regression test: custom BufferRecycler returning 1000-byte Base64 buffer must still
        // handle 1200-byte value written after a 300-char string without IndexOutOfBoundsException
        RecyclerPool<BufferRecycler> smallPool = new RecyclerPool.NonRecyclingPoolBase<>() {
            private static final long serialVersionUID = 1L;
            @Override
            public BufferRecycler acquirePooled() {
                return new BufferRecycler() {
                    @Override
                    protected int byteBufferLength(int ix) {
                        return (ix == BYTE_BASE64_CODEC_BUFFER) ? 1000 : super.byteBufferLength(ix);
                    }
                };
            }
        };
        JsonFactory f = JsonFactory.builder().recyclerPool(smallPool).build();
        byte[] payload = randomBytes(1200, 999L);
        String prefix = "x".repeat(300);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), out)) {
            g.writeStartObject();
            g.writeStringProperty("p", prefix);
            g.writeName("b");
            g.writeBinary(Base64Variants.MIME_NO_LINEFEEDS, payload, 0, payload.length);
            g.writeEndObject();
        }
        try (JsonParser p = f.createParser(ObjectReadContext.empty(), out.toByteArray())) {
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            assertEquals("p", p.nextName());
            assertEquals(prefix, p.nextStringValue());
            assertEquals("b", p.nextName());
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            assertArrayEquals(payload, p.getBinaryValue(Base64Variants.MIME_NO_LINEFEEDS));
            assertToken(JsonToken.END_OBJECT, p.nextToken());
        }
    }

    private byte[] _decodeUtf8Bytes(String json, Base64Variant variant) throws Exception
    {
        try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(),
                json.getBytes(StandardCharsets.UTF_8))) {
            assertToken(JsonToken.VALUE_STRING, p.nextToken());
            return p.getBinaryValue(variant);
        }
    }
}

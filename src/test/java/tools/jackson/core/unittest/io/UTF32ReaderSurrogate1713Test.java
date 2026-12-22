package tools.jackson.core.unittest.io;

import java.io.CharArrayWriter;
import java.nio.charset.Charset;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.io.UTF32Reader;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [core#1713]: low surrogate corrupted/dropped when a supplementary character
// is split across a read() boundary
class UTF32ReaderSurrogate1713Test extends JacksonCoreTestBase
{
    // U+10000 is the interesting one: normalized value is 0, same as the
    // "no surrogate pending" sentinel
    private final static String SUPPLEMENTARY =
            "😀" // U+1F600
            + "𐀀" // U+10000
            + "􏿿"; // U+10FFFF

    @Test
    void singleCharRead() throws Exception
    {
        for (boolean bigEndian : new boolean[] { true, false }) {
            byte[] input = utf32(SUPPLEMENTARY, bigEndian);
            UTF32Reader r = new UTF32Reader(null, null, false, input, 0, input.length, bigEndian);
            StringBuilder sb = new StringBuilder();
            int ch;
            while ((ch = r.read()) >= 0) {
                sb.append((char) ch);
            }
            r.close();
            assertEquals(SUPPLEMENTARY, sb.toString(), "bigEndian="+bigEndian);
        }
    }

    @Test
    void chunkedReadSplitsPair() throws Exception
    {
        // Chunk sizes 1..7 make every surrogate pair straddle some chunk boundary
        String text = "a" + SUPPLEMENTARY + "b" + SUPPLEMENTARY;
        for (boolean bigEndian : new boolean[] { true, false }) {
            for (int chunkSize = 1; chunkSize <= 7; ++chunkSize) {
                byte[] input = utf32(text, bigEndian);
                UTF32Reader r = new UTF32Reader(null, null, false, input, 0, input.length, bigEndian);
                CharArrayWriter w = new CharArrayWriter();
                char[] buf = new char[chunkSize];
                int count;
                while ((count = r.read(buf, 0, chunkSize)) >= 0) {
                    w.write(buf, 0, count);
                }
                r.close();
                assertEquals(text, w.toString(),
                        "bigEndian="+bigEndian+", chunkSize="+chunkSize);
            }
        }
    }

    // Via parser: byte[] source has no InputStream so a single read() can
    // fill the whole 4000-char buffer and split the pair at its end
    @Test
    void viaParserAtBufferBoundary() throws Exception
    {
        final String alphabet = "abcdefghijklmnopqrstuvwxyz".repeat(160);
        for (int prefixLen = 3995; prefixLen <= 4001; ++prefixLen) {
            String value = alphabet.substring(0, prefixLen) + SUPPLEMENTARY;
            String doc = "[\""+value+"\"]";
            for (boolean bigEndian : new boolean[] { true, false }) {
                try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), utf32(doc, bigEndian))) {
                    assertToken(JsonToken.START_ARRAY, p.nextToken());
                    assertToken(JsonToken.VALUE_STRING, p.nextToken());
                    final String text = p.getString();
                    final String msg = "prefixLen="+prefixLen+", bigEndian="+bigEndian;
                    // Compare tail first to keep failure messages readable
                    assertEquals(value.substring(prefixLen - 5),
                            text.substring(Math.min(prefixLen - 5, text.length())), msg);
                    assertEquals(value, text, msg);
                    assertToken(JsonToken.END_ARRAY, p.nextToken());
                }
            }
        }
    }

    private static byte[] utf32(String text, boolean bigEndian)
    {
        return text.getBytes(Charset.forName(bigEndian ? "UTF-32BE" : "UTF-32LE"));
    }
}

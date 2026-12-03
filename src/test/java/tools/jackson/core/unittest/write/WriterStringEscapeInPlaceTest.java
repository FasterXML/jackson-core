package tools.jackson.core.unittest.write;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code WriterBasedJsonGenerator} escapes the rest of a String directly in the
 * output buffer if there is room for the worst case, and otherwise flushes
 * before each escape. Verify that both paths write the same as the UTF-8
 * generator, with escapes at different positions and different buffer fill levels.
 */
class WriterStringEscapeInPlaceTest extends JacksonCoreTestBase
{
    private final static char[] ESCAPED = { '\n', '\u0001', '"', '\\', '/', '\'' };

    private final static int[] LENGTHS = { 1, 2, 3, 7, 50, 333, 1000, 1999, 3000 };

    @Test
    void defaultEscapes()
    {
        _verify(JsonFactory.builder().build());
    }

    @Test
    void apostropheQuoting()
    {
        _verify(JsonFactory.builder().quoteChar('\'').build());
    }

    @Test
    void escapeForwardSlashes()
    {
        _verify(JsonFactory.builder()
                .enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build());
    }

    private void _verify(JsonFactory f)
    {
        List<String> values = new ArrayList<>();
        for (char esc : ESCAPED) {
            for (int len : LENGTHS) {
                values.add(_value(len, esc, 0));
                values.add(_value(len, esc, len / 2));
                values.add(_value(len, esc, len - 1));
                StringBuilder sb = new StringBuilder(len);
                for (int i = 0; i < len; ++i) {
                    sb.append((i % 3 == 0) ? esc : (char) ('a' + (i % 26)));
                }
                values.add(sb.toString());
                values.add(_value(len, esc, len - 1).replace('a', 'é'));
            }
        }
        assertThat(_writeWriter(f, values)).isEqualTo(_writeUTF8(f, values));
    }

    private static String _value(int len, char esc, int escIndex)
    {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; ++i) {
            sb.append((i == escIndex) ? esc : (char) ('a' + (i % 26)));
        }
        return sb.toString();
    }

    private String _writeWriter(JsonFactory f, List<String> values)
    {
        StringWriter sw = new StringWriter();
        try (JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), sw)) {
            g.writeStartArray();
            for (String value : values) {
                g.writeString(value);
            }
            g.writeEndArray();
        }
        return sw.toString();
    }

    private String _writeUTF8(JsonFactory f, List<String> values)
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JsonGenerator g = f.createGenerator(ObjectWriteContext.empty(), bytes)) {
            g.writeStartArray();
            for (String value : values) {
                g.writeString(value);
            }
            g.writeEndArray();
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}

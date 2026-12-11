package tools.jackson.core.unittest;

import org.junit.jupiter.api.Test;

import tools.jackson.core.io.SerializedString;
import tools.jackson.core.util.JsonpCharacterEscapes;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for class {@link JsonpCharacterEscapes}.
 */
class JsonpCharacterEscapesTest
    extends JacksonCoreTestBase
{
    @Test
    void getEscapeSequence() {
        JsonpCharacterEscapes esc = JsonpCharacterEscapes.instance();
        assertEquals(new SerializedString("\\u2028"), esc.getEscapeSequence(0x2028));
        assertEquals(new SerializedString("\\u2029"), esc.getEscapeSequence(0x2029));
    }
}

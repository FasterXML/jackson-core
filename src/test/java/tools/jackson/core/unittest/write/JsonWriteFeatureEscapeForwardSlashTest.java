package tools.jackson.core.unittest.write;

import java.io.*;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonGeneratorBase;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class JsonWriteFeatureEscapeForwardSlashTest
{
    @Test
    public void testDefaultSettings() {
        JsonFactory jsonF = JacksonCoreTestBase.sharedStreamFactory();
        // 11-Aug-2025, tatu: [core#1200] was reverted, so...
        assertFalse(jsonF.isEnabled(JsonWriteFeature.ESCAPE_FORWARD_SLASHES));
        try (JsonGeneratorBase g = (JsonGeneratorBase) jsonF.createGenerator(ObjectWriteContext.empty(),
                new StringWriter())) {
            assertFalse(g.isEnabled(JsonWriteFeature.ESCAPE_FORWARD_SLASHES));
        }
        try (JsonGeneratorBase g = (JsonGeneratorBase) jsonF.createGenerator(ObjectWriteContext.empty(),
                new ByteArrayOutputStream())) {
            assertFalse(g.isEnabled(JsonWriteFeature.ESCAPE_FORWARD_SLASHES));
        }
    }

    @Test
    public void testDontEscapeForwardSlash() throws Exception {
        final JsonFactory jsonF = JsonFactory.builder()
                .disable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES)
                .build();
        // Verifies both Writer- and byte-backed output
        assertEquals("{\"url\":\"http://example.com\"}", WriteTestHelper.writeBoth(jsonF,
                JsonWriteFeatureEscapeForwardSlashTest::_writeDoc));
    }

    @Test
    void escapeForwardSlash() throws Exception {
        final JsonFactory jsonF = JsonFactory.builder()
                .enable(JsonWriteFeature.ESCAPE_FORWARD_SLASHES)
                .build();
        assertEquals("{\"url\":\"http:\\/\\/example.com\"}", WriteTestHelper.writeBoth(jsonF,
                JsonWriteFeatureEscapeForwardSlashTest::_writeDoc));
    }

    private static void _writeDoc(JsonGenerator generator)
    {
        generator.writeStartObject(); // start object
        generator.writeStringProperty("url", "http://example.com");
        generator.writeEndObject(); // end object
    }
}

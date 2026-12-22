package tools.jackson.core.unittest.write;

import java.io.StringWriter;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.type.WritableTypeId;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

class WriteTypeIdTest
    extends JacksonCoreTestBase
{
    private final static JsonFactory JSON_F = sharedStreamFactory();

    @Test
    void noNativeTypeIdForJson() throws Exception
    {
        StringWriter sw = new StringWriter();
        try (JsonGenerator gen = JSON_F.createGenerator(ObjectWriteContext.empty(), sw)) {
            assertFalse(gen.canWriteTypeId());
            try {
                gen.writeTypeId("whatever");
                fail("Should not pass");
            } catch (StreamWriteException e) {
                verifyException(e, "No native support for writing Type Ids");
            }
        }
    }

    @Test
    void basicTypeIdWriteForObject() throws Exception
    {
        // First: value of Object type

        // using "As-property"
        WritableTypeId typeId = _typeId(JsonToken.START_OBJECT, WritableTypeId.Inclusion.METADATA_PROPERTY);
        typeId.asProperty = "type";
        assertEquals("{\"type\":\"typeId\",\"value\":13}", _writeObjectValue(typeId));

        // using "Wrapper array"
        typeId = _typeId(JsonToken.START_OBJECT, WritableTypeId.Inclusion.WRAPPER_ARRAY);
        assertEquals("[\"typeId\",{\"value\":13}]", _writeObjectValue(typeId));

        // using "Wrapper object"
        typeId = _typeId(JsonToken.START_OBJECT, WritableTypeId.Inclusion.WRAPPER_OBJECT);
        assertEquals("{\"typeId\":{\"value\":13}}", _writeObjectValue(typeId));

        // and finally "external property"
        final WritableTypeId extTypeId = _typeId(JsonToken.START_OBJECT,
                WritableTypeId.Inclusion.PARENT_PROPERTY);
        extTypeId.asProperty = "extId";
        assertEquals("{\"value\":{\"number\":42},\"extId\":\"typeId\"}",
                WriteTestHelper.write(JSON_F, false, gen -> {
                    gen.writeStartObject();
                    gen.writeName("value");
                    gen.writeTypePrefix(extTypeId);
                    gen.writeNumberProperty("number", 42);
                    gen.writeTypeSuffix(extTypeId);
                    gen.writeEndObject();
                }));
    }

    @Test
    void basicTypeIdWriteForArray() throws Exception
    {
        // using "Wrapper object"
        WritableTypeId typeId = _typeId(JsonToken.START_ARRAY, WritableTypeId.Inclusion.WRAPPER_OBJECT);
        assertEquals("{\"typeId\":[13,42]}", _writeArrayValue(typeId));

        // and then try using "As property" which can't succeed here:
        typeId = _typeId(JsonToken.START_ARRAY, WritableTypeId.Inclusion.PAYLOAD_PROPERTY);
        typeId.asProperty = "type";
        assertEquals("[\"typeId\",[13,42]]", _writeArrayValue(typeId));
    }

    private WritableTypeId _typeId(JsonToken valueShape, WritableTypeId.Inclusion incl) {
        WritableTypeId typeId = new WritableTypeId(new Object(), valueShape, "typeId");
        typeId.include = incl;
        return typeId;
    }

    private String _writeObjectValue(WritableTypeId typeId) {
        return WriteTestHelper.write(JSON_F, false, gen -> {
            gen.writeTypePrefix(typeId);
            gen.writeNumberProperty("value", 13);
            gen.writeTypeSuffix(typeId);
        });
    }

    private String _writeArrayValue(WritableTypeId typeId) {
        return WriteTestHelper.write(JSON_F, false, gen -> {
            gen.writeTypePrefix(typeId);
            gen.writeNumber(13);
            gen.writeNumber(42);
            gen.writeTypeSuffix(typeId);
        });
    }
}

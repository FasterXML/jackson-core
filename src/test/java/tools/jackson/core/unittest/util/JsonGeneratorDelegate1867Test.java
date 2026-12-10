package tools.jackson.core.unittest.util;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.type.WritableTypeId;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.JsonGeneratorDelegate;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [core#1867]: methods with default implementations in JsonGenerator must
// reach overrides of the wrapped generator
class JsonGeneratorDelegate1867Test extends JacksonCoreTestBase
{
    // Wrapped generator that records calls to methods of interest
    static class RecordingGenerator extends JsonGeneratorDelegate
    {
        final List<String> calls = new ArrayList<>();

        RecordingGenerator(JsonGenerator g) { super(g); }

        @Override
        public JsonGenerator writeRawValue(SerializableString text) {
            calls.add("writeRawValue(SerializableString)");
            return super.writeRawValue(text);
        }

        @Override
        public JsonGenerator writeBinary(byte[] data, int offset, int len) {
            calls.add("writeBinary(byte[],int,int)");
            return super.writeBinary(data, offset, len);
        }

        @Override
        public JsonGenerator writeBinary(byte[] data) {
            calls.add("writeBinary(byte[])");
            return super.writeBinary(data);
        }

        @Override
        public int writeBinary(InputStream data, int dataLength) {
            calls.add("writeBinary(InputStream,int)");
            return super.writeBinary(data, dataLength);
        }

        @Override
        public WritableTypeId writeTypePrefix(WritableTypeId typeIdDef) {
            calls.add("writeTypePrefix");
            return super.writeTypePrefix(typeIdDef);
        }

        @Override
        public WritableTypeId writeTypeSuffix(WritableTypeId typeIdDef) {
            calls.add("writeTypeSuffix");
            return super.writeTypeSuffix(typeIdDef);
        }

        @Override
        public void copyCurrentEventExact(JsonParser p) {
            calls.add("copyCurrentEventExact");
            super.copyCurrentEventExact(p);
        }

        @Override
        public void copyCurrentStructureExact(JsonParser p) {
            calls.add("copyCurrentStructureExact");
            super.copyCurrentStructureExact(p);
        }
    }

    private final JsonFactory JSON_F = newStreamFactory();

    @Test
    void delegateMethodsWithDefaultImpls() throws Exception
    {
        StringWriter sw = new StringWriter();
        RecordingGenerator rec = new RecordingGenerator(
                JSON_F.createGenerator(ObjectWriteContext.empty(), sw));
        _writeAll(new JsonGeneratorDelegate(rec, true));

        assertEquals(Arrays.asList(
                "writeRawValue(SerializableString)",
                "writeBinary(byte[])",
                "writeBinary(byte[],int,int)",
                "writeBinary(InputStream,int)",
                "writeTypePrefix",
                "writeTypeSuffix",
                "copyCurrentEventExact",
                "copyCurrentStructureExact"),
                rec.calls);
        assertEquals(_expectedOutput(), sw.toString());
    }

    // With "delegateCopyMethods" disabled, copy and type id methods are
    // handled locally; the rest still delegated
    @Test
    void notDelegateCopyMethods() throws Exception
    {
        StringWriter sw = new StringWriter();
        RecordingGenerator rec = new RecordingGenerator(
                JSON_F.createGenerator(ObjectWriteContext.empty(), sw));
        _writeAll(new JsonGeneratorDelegate(rec, false));

        assertEquals(Arrays.asList(
                "writeRawValue(SerializableString)",
                "writeBinary(byte[])",
                "writeBinary(byte[],int,int)",
                "writeBinary(InputStream,int)"),
                rec.calls);
        assertEquals(_expectedOutput(), sw.toString());
    }

    private void _writeAll(JsonGenerator g) throws Exception
    {
        final byte[] bytes = new byte[] { 1, 2, 3 };
        g.writeStartArray();
        g.writeRawValue(new SerializedString("true"));
        g.writeBinary(bytes);
        g.writeBinary(bytes, 1, 1);
        g.writeBinary(new ByteArrayInputStream(bytes), bytes.length);

        WritableTypeId typeId = new WritableTypeId("value", JsonToken.VALUE_STRING, "type");
        typeId.include = WritableTypeId.Inclusion.WRAPPER_ARRAY;
        g.writeTypePrefix(typeId);
        g.writeString("value");
        g.writeTypeSuffix(typeId);

        try (JsonParser p = JSON_F.createParser(ObjectReadContext.empty(), "[1.25,{\"a\":2.50}]")) {
            assertToken(JsonToken.START_ARRAY, p.nextToken());
            assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
            g.copyCurrentEventExact(p);
            assertToken(JsonToken.START_OBJECT, p.nextToken());
            g.copyCurrentStructureExact(p);
        }
        g.writeEndArray();
        g.close();
    }

    private String _expectedOutput() {
        return a2q("[true,'AQID','Ag==','AQID',['type','value'],1.25,{'a':2.50}]");
    }
}

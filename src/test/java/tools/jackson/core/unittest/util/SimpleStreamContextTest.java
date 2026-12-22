package tools.jackson.core.unittest.util;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.io.ContentReference;
import tools.jackson.core.json.DupDetector;
import tools.jackson.core.unittest.JacksonCoreTestBase;
import tools.jackson.core.util.SimpleStreamReadContext;
import tools.jackson.core.util.SimpleStreamWriteContext;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SimpleStreamReadContext} and {@link SimpleStreamWriteContext}.
 */
class SimpleStreamContextTest extends JacksonCoreTestBase
{
    /*
    /**********************************************************************
    /* SimpleStreamReadContext
    /**********************************************************************
     */

    @Test
    void readRootAndChildContexts()
    {
        SimpleStreamReadContext root = SimpleStreamReadContext.createRootContext(null);
        _verifyNew(root, "root", null, 0);
        assertNull(root.currentValue());
        assertNull(root.getDupDetector());

        SimpleStreamReadContext array = root.createChildArrayContext(2, 5);
        _verifyNew(array, "Array", root, 1);
        _verifyStart(array, 2, 5);

        SimpleStreamReadContext object = array.createChildObjectContext(3, 7);
        _verifyNew(object, "Object", array, 2);
        _verifyStart(object, 3, 7);
        assertNull(object.getDupDetector());

        _verifyNew(object.createChildArrayContext(1, 0), "Array", object, 3);

        // recycled as Object context
        assertSame(array, root.createChildObjectContext(1, 0));
        _verifyNew(array, "Object", root, 1);

        root = SimpleStreamReadContext.createRootContext(5, 10, null);
        _verifyNew(root, "root", null, 0);
        _verifyStart(root, 5, 10);
        assertEquals(-1L, root.startLocation(ContentReference.unknown()).getByteOffset());
    }

    @Test
    void readChildContextRecycling()
    {
        SimpleStreamReadContext root = SimpleStreamReadContext.createRootContext(null);

        SimpleStreamReadContext array1 = root.createChildArrayContext(1, 0);
        array1.setCurrentName("name1");
        array1.assignCurrentValue("value1");
        array1.valueRead();

        assertEquals("name1", array1.currentName());
        assertEquals("value1", array1.currentValue());
        assertEquals(0, array1.getCurrentIndex());

        // Simulate closing the array by going back to parent
        assertSame(root, array1.clearAndGetParent());
        assertNull(array1.currentValue(), "Value should be cleared");

        // Second child creation should reuse the same instance, with state reset
        SimpleStreamReadContext array2 = root.createChildArrayContext(2, 0);
        assertSame(array1, array2, "Context should be recycled");
        _verifyNew(array2, "Array", root, 1);
        assertNull(array2.currentValue());
        assertEquals(2, array2.startLocation(ContentReference.unknown()).getLineNr());
    }

    @Test
    void readCurrentNameValueAndIndex() throws Exception
    {
        SimpleStreamReadContext ctx = SimpleStreamReadContext.createRootContext(null);

        assertEquals(0, ctx.valueRead());
        assertEquals(0, ctx.getCurrentIndex());
        assertEquals(1, ctx.valueRead());
        assertEquals(1, ctx.getCurrentIndex());

        ctx.setCurrentName("field1");
        assertEquals("field1", ctx.currentName());
        assertTrue(ctx.hasCurrentName());
        // No DupDetector: duplicate names allowed
        ctx.setCurrentName("field1");
        ctx.setCurrentName("field2");
        assertEquals("field2", ctx.currentName());
        ctx.setCurrentName(null);
        assertNull(ctx.currentName());
        assertFalse(ctx.hasCurrentName());

        Object value = new Object();
        ctx.assignCurrentValue(value);
        assertSame(value, ctx.currentValue());
        ctx.assignCurrentValue(null);
        assertNull(ctx.currentValue());
    }

    @Test
    void readDuplicateDetection() throws Exception
    {
        DupDetector dups = DupDetector.rootDetector((JsonParser) null);
        SimpleStreamReadContext root = SimpleStreamReadContext.createRootContext(1, 0, dups);
        assertSame(dups, root.getDupDetector());

        root.setCurrentName("field1");
        assertEquals("field1", root.currentName());
        try {
            root.setCurrentName("field1");
            fail("Should have thrown StreamReadException for duplicate field");
        } catch (StreamReadException e) {
            verifyException(e, "Duplicate Object property");
            verifyException(e, "field1");
        }

        // Child should have its own DupDetector
        SimpleStreamReadContext object = root.createChildObjectContext(2, 0);
        assertNotNull(object.getDupDetector());
        assertNotSame(dups, object.getDupDetector());
        object.setCurrentName("prop1");
        try {
            object.setCurrentName("prop1");
            fail("Should have thrown StreamReadException for duplicate property");
        } catch (StreamReadException e) {
            verifyException(e, "Duplicate Object property");
            verifyException(e, "prop1");
        }

        // DupDetector of recycled child is reset
        object.clearAndGetParent();
        assertSame(object, root.createChildObjectContext(3, 0));
        object.setCurrentName("prop1");
    }

    /*
    /**********************************************************************
    /* SimpleStreamWriteContext
    /**********************************************************************
     */

    @Test
    void writeRootAndChildContexts()
    {
        SimpleStreamWriteContext root = SimpleStreamWriteContext.createRootContext(null);
        _verifyNew(root, "root", null, 0);
        assertNull(root.currentValue());

        Object arrayValue = new Object();
        SimpleStreamWriteContext array = root.createChildArrayContext(arrayValue);
        _verifyNew(array, "Array", root, 1);
        assertSame(arrayValue, array.currentValue());

        Object objectValue = new Object();
        SimpleStreamWriteContext object = array.createChildObjectContext(objectValue);
        _verifyNew(object, "Object", array, 2);
        assertSame(objectValue, object.currentValue());
        assertNull(object.getDupDetector());

        _verifyNew(object.createChildArrayContext(null), "Array", object, 3);

        // recycled as Object context
        assertSame(array, root.createChildObjectContext(null));
        _verifyNew(array, "Object", root, 1);
    }

    @Test
    void writeChildContextRecycling() throws Exception
    {
        SimpleStreamWriteContext root = SimpleStreamWriteContext.createRootContext(null);

        SimpleStreamWriteContext array1 = root.createChildArrayContext("arrayValue");
        assertEquals("arrayValue", array1.currentValue());
        assertSame(root, array1.clearAndGetParent());
        assertNull(array1.currentValue(), "Value should be cleared");

        SimpleStreamWriteContext array2 = root.createChildArrayContext("value2");
        assertSame(array1, array2, "Context should be recycled");
        _verifyNew(array2, "Array", root, 1);
        assertEquals("value2", array2.currentValue());
        array2.clearAndGetParent();

        SimpleStreamWriteContext object1 = root.createChildObjectContext("value1");
        object1.writeName("name1");
        object1.writeValue();

        assertEquals("name1", object1.currentName());
        assertEquals("value1", object1.currentValue());
        assertFalse(object1.hasCurrentName()); // hasCurrentName is false after writeValue()
        assertEquals(0, object1.getCurrentIndex());

        object1.clearAndGetParent();

        // Create new child (recycling previous one): state should be reset
        SimpleStreamWriteContext object2 = root.createChildObjectContext("value2");
        _verifyNew(object2, "Object", root, 1);
        assertEquals("value2", object2.currentValue());
    }

    @Test
    void writeNameAndValue() throws Exception
    {
        SimpleStreamWriteContext root = SimpleStreamWriteContext.createRootContext(null);
        assertFalse(root.writeName("field1"), "writeName should return false in root context");
        assertTrue(root.writeValue());
        assertEquals(0, root.getCurrentIndex());
        assertTrue(root.writeValue());
        assertEquals(1, root.getCurrentIndex());

        Object value = new Object();
        root.assignCurrentValue(value);
        assertSame(value, root.currentValue());
        root.assignCurrentValue(null);
        assertNull(root.currentValue());

        SimpleStreamWriteContext array = root.createChildArrayContext(null);
        assertFalse(array.writeName("field1"), "writeName should return false in array context");
        assertNull(array.currentName());
        assertFalse(array.hasCurrentName());
        assertTrue(array.writeValue());
        assertEquals(0, array.getCurrentIndex());
        assertTrue(array.writeValue());
        assertEquals(1, array.getCurrentIndex());
        array.clearAndGetParent();

        SimpleStreamWriteContext object = root.createChildObjectContext(null);
        // Cannot write value without property name first
        assertFalse(object.writeValue(), "writeValue should return false without property name");
        assertEquals(0, object.getCurrentIndex()); // getCurrentIndex() returns 0 when _index is -1

        assertTrue(object.writeName("field1"));
        assertEquals("field1", object.currentName());
        assertTrue(object.hasCurrentName());
        assertFalse(object.writeName("field2"), "writeName should return false when property name already set");
        assertEquals("field1", object.currentName(), "Name should not change");

        // Parent's current name should still be accessible after nested scope started
        object.createChildArrayContext(null);
        assertEquals("field1", object.currentName());

        assertTrue(object.writeValue());
        assertEquals(0, object.getCurrentIndex());
        assertFalse(object.hasCurrentName(), "Property ID flag should be cleared after value");
        // Note: currentName() still returns the name even after writeValue()
        assertEquals("field1", object.currentName());

        // Need another property name before next value
        assertFalse(object.writeValue());
        assertEquals(0, object.getCurrentIndex(), "Index should not change");

        // No DupDetector: duplicate names allowed
        assertTrue(object.writeName("field1"));
        assertTrue(object.writeValue());
        assertEquals(1, object.getCurrentIndex());
    }

    @Test
    void writeDuplicateDetection() throws Exception
    {
        DupDetector dups = DupDetector.rootDetector((JsonGenerator) null);
        assertSame(dups, SimpleStreamWriteContext.createRootContext(dups).getDupDetector());

        SimpleStreamWriteContext root = SimpleStreamWriteContext.createRootContext(null);
        assertNull(root.getDupDetector());
        assertSame(root, root.withDupDetector(dups), "Should return same instance");
        assertSame(dups, root.getDupDetector());

        SimpleStreamWriteContext object = root.createChildObjectContext(null);
        assertNotNull(object.getDupDetector());
        assertNotSame(dups, object.getDupDetector());

        object.writeName("field1");
        object.writeValue();
        try {
            object.writeName("field1");
            fail("Should have thrown StreamWriteException for duplicate field");
        } catch (StreamWriteException e) {
            verifyException(e, "Duplicate Object property");
            verifyException(e, "field1");
        }

        // Should be able to write "field1" again because DupDetector was reset
        object.clearAndGetParent();
        SimpleStreamWriteContext object2 = root.createChildObjectContext(null);
        assertTrue(object2.writeName("field1"));
        object2.writeValue();
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    private static void _verifyNew(TokenStreamContext ctxt, String typeDesc,
            TokenStreamContext parent, int depth)
    {
        assertEquals(typeDesc, ctxt.typeDesc());
        assertEquals(depth == 0, ctxt.inRoot());
        assertEquals("Array".equals(typeDesc), ctxt.inArray());
        assertEquals("Object".equals(typeDesc), ctxt.inObject());
        assertSame(parent, ctxt.getParent());
        assertEquals(depth, ctxt.getNestingDepth());
        assertEquals(0, ctxt.getCurrentIndex()); // getCurrentIndex() returns 0 when _index is -1
        assertNull(ctxt.currentName());
        assertFalse(ctxt.hasCurrentName());
    }

    private static void _verifyStart(SimpleStreamReadContext ctxt, int lineNr, int colNr)
    {
        TokenStreamLocation loc = ctxt.startLocation(ContentReference.unknown());
        assertEquals(lineNr, loc.getLineNr());
        assertEquals(colNr, loc.getColumnNr());
    }
}

package tools.jackson.core.unittest.util;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;

import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.PrettyPrinter;
import tools.jackson.core.unittest.*;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.core.util.Separators.Spacing;

import static org.junit.jupiter.api.Assertions.*;

class DefaultPrettyPrinterTest extends JacksonCoreTestBase
{
    @Test
    void indentsAndLinefeeds() throws Exception
    {
        final String LF = System.lineSeparator();
        _verifyIndent(new DefaultPrettyPrinter(), "  ", LF, " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter().withLinefeed("\n")), "  ", "\n", " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter().withLinefeed("\n").withIndent(" ")),
                " ", "\n", " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("  ", "\n")), "  ", "\n", " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("  ", "\r\n")), "  ", "\r\n", " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("\t", "\n")), "\t", "\n", " : ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("  ", "\n"))
                .withSeparators(new Separators().withObjectNameValueSpacing(Spacing.AFTER)),
                "  ", "\n", ": ");
        _verifyIndent(new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("  ", "\n"))
                .withSeparators(new Separators().withObjectNameValueSpacing(Spacing.NONE)),
                "  ", "\n", ":");
    }

    private void _verifyIndent(PrettyPrinter pp, String indent, String lf, String nameSep)
        throws Exception
    {
        final String EXP = "{" + lf
                + indent + "\"name\"" + nameSep + "\"John Doe\"," + lf
                + indent + "\"age\"" + nameSep + "3.14" + lf
                + "}";
        assertEquals(EXP, _printTestData(pp, false));
        assertEquals(EXP, _printTestData(pp, true));
    }

    @Test
    void copyConfigNew() throws Exception
    {
        Separators separators = new Separators()
                .withObjectNameValueSpacing(Spacing.AFTER)
                .withObjectEntrySpacing(Spacing.AFTER)
                .withArrayElementSpacing(Spacing.AFTER);
        DefaultPrettyPrinter pp = new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("    ", "\n"))
                .withSeparators(separators);
        String expected = _printTestData(pp, false);
        assertEquals(expected, _printTestData(pp, true));

        DefaultPrettyPrinter copy = new DefaultPrettyPrinter(pp);
        assertEquals(expected, _printTestData(copy, false));
        assertEquals(expected, _printTestData(copy, true));
    }

    @Test
    void rootSeparator() throws Exception
    {
        Separators separators = new Separators()
                .withRootSeparator("|");
        DefaultPrettyPrinter pp = new DefaultPrettyPrinter()
                .withSeparators(separators);
        final String EXP = "1|2|3";
        
        ThrowingConsumer<JsonGenerator> writeTestData = gen -> {
            gen.writeNumber(1);
            gen.writeNumber(2);
            gen.writeNumber(3);
        };
        
        assertEquals(EXP, _printTestData(pp, false, writeTestData));
        assertEquals(EXP, _printTestData(pp, true, writeTestData));
    }

    @Test
    void withoutSeparatorsAndEmptyContainers() throws Exception
    {
        Separators separators = new Separators()
                .withRootSeparator(null)
                .withObjectNameValueSpacing(Spacing.NONE);
        DefaultPrettyPrinter pp = _withoutIndenters(separators);

        ThrowingConsumer<JsonGenerator> writeTestData = gen -> {
            gen.writeNumber(1);
            gen.writeStartArray();
            gen.writeNumber(2);
            gen.writeEndArray();
            gen.writeStartObject();
            gen.writeName("a");
            gen.writeNumber(3);
            gen.writeEndObject();
        };
        // no root separator, nor array, object
        assertEquals("1[2]{\"a\":3}", _printTestData(pp, false, writeTestData));

        assertEquals("{\"objectEmptySeparatorDefault\":{ }}",
                _printTestData(pp, false, _emptyContainerIn("objectEmptySeparatorDefault", false)));
        assertEquals("{\"arrayEmptySeparatorDefault\":[ ]}",
                _printTestData(pp, false, _emptyContainerIn("arrayEmptySeparatorDefault", true)));
        assertEquals("{\"objectEmptySeparatorCustom\":{    }}",
                _printTestData(_withoutIndenters(separators.withObjectEmptySeparator("    ")), false,
                        _emptyContainerIn("objectEmptySeparatorCustom", false)));
        assertEquals("{\"arrayEmptySeparatorCustom\":[    ]}",
                _printTestData(_withoutIndenters(separators.withArrayEmptySeparator("    ")), false,
                        _emptyContainerIn("arrayEmptySeparatorCustom", true)));
    }

    private static DefaultPrettyPrinter _withoutIndenters(Separators separators) {
        return new DefaultPrettyPrinter()
                .withSeparators(separators)
                .withArrayIndenter(null)
                .withObjectIndenter(null);
    }

    private static ThrowingConsumer<JsonGenerator> _emptyContainerIn(String name, boolean array) {
        return gen -> {
            gen.writeStartObject();
            gen.writeName(name);
            if (array) {
                gen.writeStartArray();
                gen.writeEndArray();
            } else {
                gen.writeStartObject();
                gen.writeEndObject();
            }
            gen.writeEndObject();
        };
    }

    private String _printTestData(final PrettyPrinter pp, boolean useBytes) throws Exception
    {
        return _printTestData(pp, useBytes, gen -> {
            gen.writeStartObject();
            gen.writeName("name");
            gen.writeString("John Doe");
            gen.writeName("age");
            gen.writeNumber(3.14);
            gen.writeEndObject();       
        });
    }
    
    private String _printTestData(PrettyPrinter pp, boolean useBytes, ThrowingConsumer<JsonGenerator> writeTestData)
        throws Exception
    {
        JsonGenerator gen;
        StringWriter sw;
        ByteArrayOutputStream bytes;

        ObjectWriteContext ppContext = objectWriteContext(pp);

        if (useBytes) {
            sw = null;
            bytes = new ByteArrayOutputStream();
            gen = JSON_FACTORY.createGenerator(ppContext, bytes);
        } else {
            sw = new StringWriter();
            bytes = null;
            gen = JSON_FACTORY.createGenerator(ppContext, sw);
        }

        writeTestData.accept(gen);
        gen.close();
        
        if (useBytes) {
            return bytes.toString("UTF-8");
        }
        return sw.toString();
    }

    // Unit tests for DefaultIndenter: "with" methods return same instance if no change
    @Test
    void defaultIndenterWithMethods()
    {
        DefaultIndenter indenter = new DefaultIndenter();
        DefaultIndenter indenterTwo = indenter.withLinefeed("-XG'#x");
        DefaultIndenter indenterThree = indenterTwo.withLinefeed("-XG'#x");
        assertEquals("-XG'#x", indenterThree.getEol());
        assertNotSame(indenterThree, indenter);
        assertSame(indenterThree, indenterTwo);

        indenterTwo = indenter.withIndent("9Qh/6,~n");
        indenterThree = indenterTwo.withIndent("9Qh/6,~n");
        assertEquals(System.lineSeparator(), indenterThree.getEol());
        assertNotSame(indenterThree, indenter);
        assertSame(indenterThree, indenterTwo);
    }

    // Unit tests for Separators: "with" methods return same instance if no change
    @Test
    void separatorsWithMethods()
    {
        Separators separators = new Separators('5', '5', '5');
        assertSame(separators, separators.withArrayElementSeparator('5'));
        assertSame(separators, separators.withObjectNameValueSeparator('5'));
        assertSame(separators, separators.withObjectEntrySeparator('5'));

        _verifySeparators(separators.withArrayElementSeparator('6'), '5', '5', '6');
        _verifySeparators(separators.withObjectNameValueSeparator('6'), '5', '6', '5');
        Separators separatorsTwo = separators.withObjectEntrySeparator('!');
        assertSame(separatorsTwo, separatorsTwo.withObjectEntrySeparator('!'));
        _verifySeparators(separatorsTwo, '!', '5', '5');
        // original not modified
        _verifySeparators(separators, '5', '5', '5');
    }

    private static void _verifySeparators(Separators separators,
            char objectEntry, char objectNameValue, char arrayElement)
    {
        assertEquals(objectEntry, separators.getObjectEntrySeparator());
        assertEquals(objectNameValue, separators.getObjectNameValueSeparator());
        assertEquals(arrayElement, separators.getArrayElementSeparator());
    }

    // [core#502]: Force sub-classes to reimplement `createInstance`
    @Test
    void invalidSubClass() throws Exception
    {
        DefaultPrettyPrinter pp = new MyPrettyPrinter();
        try {
            pp.createInstance();
            fail("Should not pass");
        } catch (IllegalStateException e) {
            verifyException(e, "does not override");
        }
    }

    @SuppressWarnings("serial")
    static class MyPrettyPrinter extends DefaultPrettyPrinter { }

    private ObjectWriteContext objectWriteContext(PrettyPrinter pp) {
        return new ObjectWriteContext.Base() {
            @Override
            public PrettyPrinter getPrettyPrinter() { return pp; }
        };
    }
}

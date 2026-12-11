package tools.jackson.core.unittest.read.loc;

import java.io.*;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.core.JsonParser;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.async.ByteArrayFeeder;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that the {@link TokenStreamLocation} attached to a thrown {@link StreamReadException}
 * due to invalid JSON points to the correct character.
 */
class LocationOfError1173Test extends JacksonCoreTestBase
{
    /** Represents the different parser backends */
    enum ParserVariant
    {
        // supports: byte offsets, char offsets, column numbers (in reported location)
        BYTE_ARRAY(true, false, true),
        CHAR_ARRAY(false, true, true),
        DATA_INPUT(false, false, false),
        ASYNC(true, false, true);

        final boolean supportsByteOffset, supportsCharOffset, supportsColumnNr;

        ParserVariant(boolean supportsByteOffset, boolean supportsCharOffset,
                boolean supportsColumnNr)
        {
            this.supportsByteOffset = supportsByteOffset;
            this.supportsCharOffset = supportsCharOffset;
            this.supportsColumnNr = supportsColumnNr;
        }

        JsonParser createParser(String input)
        {
            final ObjectReadContext ctxt = ObjectReadContext.empty();
            return switch (this) {
            case BYTE_ARRAY -> JSON_FACTORY.createParser(ctxt, utf8Bytes(input));
            case CHAR_ARRAY -> JSON_FACTORY.createParser(ctxt, input.toCharArray());
            case DATA_INPUT -> JSON_FACTORY.createParser(ctxt,
                    (DataInput) new DataInputStream(new ByteArrayInputStream(utf8Bytes(input))));
            case ASYNC -> {
                JsonParser parser = JSON_FACTORY.createNonBlockingByteArrayParser(ctxt);
                ByteArrayFeeder feeder = (ByteArrayFeeder) parser.nonBlockingInputFeeder();
                assertTrue(feeder.needMoreInput());
                byte[] inputBytes = utf8Bytes(input);
                feeder.feedInput(inputBytes, 0, inputBytes.length);
                feeder.endOfInput();
                yield parser;
            }
            };
        }
    }

    /** Invalid JSON input case; all ASCII so byte and char offsets are the same */
    record InvalidJson(String name, String input, int offset, int lineNr, int columnNr,
            boolean asyncOffByOne)
    {
        InvalidJson(String name, String input, int offset, int lineNr, int columnNr) {
            this(name, input, offset, lineNr, columnNr, false);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Collection of differing invalid JSON input cases to test */
    private static final List<InvalidJson> INVALID_JSON_CASES = List.of(
        //                offset, line, column
        new InvalidJson("Object property missing colon",
            "{\"invalid\" \"json\"}", 11, 1, 12),
        new InvalidJson("Comma after key in object property",
            "{\"invalid\", \"json\"}", 10, 1, 11),
        new InvalidJson("Missing comma between object properties",
            "{\"key1\":\"value1\" \"key2\":\"value2\"}", 17, 1, 18),
        new InvalidJson("Number as a property key", "{1234: 5678}", 1, 1, 2),
        new InvalidJson("false literal as property key", "{false: true}", 1, 1, 2),
        new InvalidJson("true literal as property key", "{true: false}", 1, 1, 2),
        new InvalidJson("null literal as property key", "{null: \"content\"}", 1, 1, 2),
        new InvalidJson("Missing comma between list elements", "[\"no\" \"commas\"]", 6, 1, 7),
        new InvalidJson("Property key/value delimiter in list", "[\"still\":\"invalid\"]", 8, 1, 9),
        new InvalidJson("Unexpected EOF", "{", 1, 1, 2),
        new InvalidJson("Close marker without matching open marker", "}", 0, 1, 1),
        new InvalidJson("Mismatched open/close tokens", "{\"open\":\"close\"]", 15, 1, 16),
        new InvalidJson("Bare strings in JSON", "{missing: quotes}", 1, 1, 2),
        // missing comma delimiter between properties two and three
        new InvalidJson("Error in middle of line for multiline input",
            "{\n  \"one\": 1,\n  \"two\": 2\n  \"three\": 3\n}", 27, 4, 3),
        // double commas between keys
        new InvalidJson("Error at end of line for multiline input",
            "{\n\"key1\":\"value1\",,\n\"key2\":\"value2\"\n}", 18, 2, 17),

        // [core#1180]: incorrect case for literals; location of first char of token
        new InvalidJson("Incorrect case for false literal",
            "{\"isThisValidJson\": FALSE}", 20, 1, 21),
        new InvalidJson("Incorrect case for true literal",
            "{\"shouldYouAvoidWritingJsonLikeThis\": TRUE}", 38, 1, 39),
        new InvalidJson("Incorrect case for null literal",
            "{\"licensePlate\": NULL}", 17, 1, 18,
            // [core#1180]: Async parser off by 1 due to when token start position is captured
            true)
    );

    @ParameterizedTest
    @MethodSource("_generateTestData")
    void parserBackendWithInvalidJson(ParserVariant variant, InvalidJson invalidJson)
            throws Exception
    {
        try (JsonParser parser = variant.createParser(invalidJson.input))
        {
            StreamReadException e = assertThrows(StreamReadException.class,
                () -> {
                    // Blindly advance the parser through the end of input
                    while (parser.nextToken() != null) {}
                }
            );

            TokenStreamLocation location = e.getLocation();
            assertEquals(invalidJson.lineNr, location.getLineNr());
            final String msg = e.getOriginalMessage();

            if (variant.supportsByteOffset) {
                long actual = location.getByteOffset();
                if (variant == ParserVariant.ASYNC && invalidJson.asyncOffByOne && actual == invalidJson.offset + 1) {
                    actual = invalidJson.offset;
                }
                assertEquals(invalidJson.offset, actual, "Incorrect byte offset (for '"+msg+"')");
            }
            if (variant.supportsCharOffset) {
                assertEquals(invalidJson.offset, location.getCharOffset(), "Incorrect char offset (for '"+msg+"')");
            }
            if (variant.supportsColumnNr) {
                assertEquals(invalidJson.columnNr, location.getColumnNr(), "Incorrect column (for '"+msg+"')");
            }
        }
    }

    private static Stream<Arguments> _generateTestData()
    {
        return Stream.of(ParserVariant.values())
            .flatMap(variant -> INVALID_JSON_CASES.stream()
                    .map(invalidJson -> Arguments.of(variant, invalidJson)));
    }
}

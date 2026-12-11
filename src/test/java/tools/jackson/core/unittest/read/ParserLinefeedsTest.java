package tools.jackson.core.unittest.read;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.unittest.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Set of basic unit tests for verifying that the basic parser
 * functionality works as expected.
 */
class ParserLinefeedsTest
    extends JacksonCoreTestBase
{
    @Test
    void linefeeds() throws Exception
    {
        for (String lf : new String[] { "\r", "\n", "\r\n" }) {
            for (int mode : ALL_MODES) {
                _testLinefeeds(lf, mode);
            }
        }
    }

    /*
    /**********************************************************
    /* Helper methods
    /**********************************************************
     */

    private void _testLinefeeds(String lf, int mode)
    {
        final String DOC = "[1,@2,@-478@]".replace("@", lf);

        JsonParser jp = createParser(mode, DOC);

        assertToken(JsonToken.START_ARRAY, jp.nextToken());
        assertEquals(1, jp.currentLocation().getLineNr());

        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
        assertEquals(1, jp.getIntValue());
        assertEquals(1, jp.currentLocation().getLineNr());

        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
        assertEquals(2, jp.getIntValue());
        assertEquals(2, jp.currentLocation().getLineNr());

        assertToken(JsonToken.VALUE_NUMBER_INT, jp.nextToken());
        assertEquals(-478, jp.getIntValue());
        assertEquals(3, jp.currentLocation().getLineNr());

        assertToken(JsonToken.END_ARRAY, jp.nextToken());
        assertEquals(4, jp.currentLocation().getLineNr());

        jp.close();
    }
}

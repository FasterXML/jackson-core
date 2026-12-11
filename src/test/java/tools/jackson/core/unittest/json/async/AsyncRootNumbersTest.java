package tools.jackson.core.unittest.json.async;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.unittest.async.AsyncTestBase;
import tools.jackson.core.unittest.testutil.AsyncReaderWrapper;

import static org.junit.jupiter.api.Assertions.*;

class AsyncRootNumbersTest extends AsyncTestBase
{
    private final static JsonFactory JSON_F = new JsonFactory();

    // {padding, bytesPerRead}
    private final static int[][] READ_MODES = {
            { 0, 90 }, { 0, 3 }, { 0, 2 }, { 0, 1 }, { 1, 90 }, { 1, 3 }, { 1, 1 }
    };

    @Test
    void rootInts() throws Exception
    {
        _testRootInts("10", 10);
        _testRootInts("0", 0);
        _testRootInts("-1234", -1234);
    }

    @Test
    void rootDoublesSimple() throws Exception
    {
        _testRootDoubles("10.0", 10.0);
        _testRootDoubles("-1234.25", -1234.25);
        _testRootDoubles("0.25", 0.25);
    }

    @Test
    void rootDoublesScientific() throws Exception
    {
        _testRootDoubles("9e3", 9e3);
        _testRootDoubles("9e-2", 9e-2);
        _testRootDoubles("-12.5e3", -12.5e3);
        _testRootDoubles("-12.5E3", -12.5e3);
        _testRootDoubles("-12.5E-2", -12.5e-2);
        _testRootDoubles("0e-05", 0e-5);
        _testRootDoubles("0e-5", 0e-5);
        _testRootDoubles("0e1", 0e1);
    }

    private void _testRootInts(String value, int exp) throws Exception
    {
        _testRoot(value, JsonToken.VALUE_NUMBER_INT, r -> assertEquals(exp, r.getIntValue()));
    }

    private void _testRootDoubles(String value, double exp) throws Exception
    {
        _testRoot(value, JsonToken.VALUE_NUMBER_FLOAT, r -> assertEquals(exp, r.getDoubleValue()));
    }

    // Verifies value as is, and with leading and/or trailing white space
    private void _testRoot(String value, JsonToken expToken,
            Consumer<AsyncReaderWrapper> check) throws Exception
    {
        for (String doc : new String[] { value, "  " + value, value + "  ", " " + value + "  " }) {
            byte[] data = _jsonDoc(doc);
            for (int[] mode : READ_MODES) {
                AsyncReaderWrapper r = asyncForBytes(JSON_F, mode[1], data, mode[0]);
                assertNull(r.currentToken());
                assertToken(expToken, r.nextToken());
                check.accept(r);
                assertNull(r.nextToken());
                assertTrue(r.isClosed());
            }
        }
    }
}

package tools.jackson.core.unittest.constraints;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.util.JsonRecyclerPools;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Set of basic unit tests for verifying that "too big" number constraints
 * are caught by various JSON parser backends.
 */
@SuppressWarnings("resource")
class LargeNumberReadTest
    extends tools.jackson.core.unittest.JacksonCoreTestBase
{
    private final static int STRICT_MAX_NUM_LEN = 1_000;
    private final static int OVERSIZED_INT_LEN = 100_000;

    private final static JsonFactory UNLIMITED_F = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(Integer.MAX_VALUE).build())
            .build();

    private final static JsonFactory STRICT_F = JsonFactory.builder()
            .recyclerPool(JsonRecyclerPools.nonRecyclingPool())
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNumberLength(STRICT_MAX_NUM_LEN).build())
            .build();

    /*
    /**********************************************************************
    /* Tests, BigDecimal (core#677)
    /**********************************************************************
     */

    // Fails with default limits, passes with unlimited number length
    @Test
    void bigBigDecimals() throws Exception
    {
        for (int mode : new int[] { MODE_INPUT_STREAM, MODE_INPUT_STREAM_THROTTLED,
                MODE_READER, MODE_DATA_INPUT }) {
            _testBigBigDecimals(mode);
        }
    }

    @Test
    void tooLongDecimalIntegerFailsBeforeFullBuffering() throws Exception
    {
        for (int mode : new int[] { MODE_INPUT_STREAM, MODE_READER, MODE_DATA_INPUT }) {
            RecordingStreamReadConstraints constraints = _verifyTooLong(mode,
                    repeatDigit('1', OVERSIZED_INT_LEN) + " ");
            _verifyFailedEarly(mode, constraints.failingIntegerLength);
        }
    }

    // [core#1686]: oversized fraction/exponent must be caught while buffering, not after
    @Test
    void tooLongDecimalFloatFailsBeforeFullBuffering() throws Exception
    {
        for (boolean exponent : new boolean[] { false, true }) {
            final String doc = (exponent ? "1e" : "1.") + repeatDigit('1', OVERSIZED_INT_LEN) + " ";
            for (int mode : exponent ? new int[] { MODE_INPUT_STREAM, MODE_READER, MODE_DATA_INPUT }
                    : ALL_MODES) {
                RecordingStreamReadConstraints constraints = _verifyTooLong(mode, doc);
                _verifyFailedEarly(mode, constraints.failingFPLength);
            }
        }
    }

    @Test
    void decimalNumbersAtMaxLengthStillPass() throws Exception
    {
        final String intDigits = repeatDigit('7', STRICT_MAX_NUM_LEN);
        // Total length (int + fraction) exactly at maximum:
        final String fpDigits = "1." + repeatDigit('7', STRICT_MAX_NUM_LEN - 1);
        for (String sign : new String[] { "", "-" }) {
            for (int mode : new int[] { MODE_INPUT_STREAM, MODE_READER, MODE_DATA_INPUT }) {
                _testNumberAtMaxLength(mode, sign + intDigits);
                _testNumberAtMaxLength(mode, sign + fpDigits);
            }
        }
        _testNumberAtMaxLength(MODE_INPUT_STREAM_THROTTLED, fpDigits);
        _testNumberAtMaxLength(MODE_READER_THROTTLED, fpDigits);
    }

    private void _testBigBigDecimals(final int mode) throws Exception
    {
        final String BASE_FRACTION =
 "01610253934481930774151441507943554511027782188707463024288149352877602369090537"
+"80583522838238149455840874862907649203136651528841378405339370751798532555965157588"
+"51877960056849468879933122908090021571162427934915567330612627267701300492535817858"
+"36107216979078343419634586362681098115326893982589327952357032253344676618872460059"
+"52652865429180458503533715200184512956356092484787210672008123556320998027133021328"
+"04777044107393832707173313768807959788098545050700242134577863569636367439867566923"
+"33479277494056927358573496400831024501058434838492057410330673302052539013639792877"
+"76670882022964335417061758860066263335250076803973514053909274208258510365484745192"
+"39425298649420795296781692303253055152441850691276044546565109657012938963181532017"
+"97420631515930595954388119123373317973532146157980827838377034575940814574561703270"
+"54949003909864767732479812702835339599792873405133989441135669998398892907338968744"
+"39682249327621463735375868408190435590094166575473967368412983975580104741004390308"
+"45302302121462601506802738854576700366634229106405188353120298347642313881766673834"
+"60332729485083952142460470270121052469394888775064758246516888122459628160867190501"
+"92476878886543996441778751825677213412487177484703116405390741627076678284295993334"
+"23142914551517616580884277651528729927553693274406612634848943914370188078452131231"
+"17351787166509190240927234853143290940647041705485514683182501795615082930770566118"
+"77488417962195965319219352314664764649802231780262169742484818333055713291103286608"
+"64318433253572997833038335632174050981747563310524775762280529871176578487487324067"
+"90242862159403953039896125568657481354509805409457993946220531587293505986329150608"
+"18702520420240989908678141379300904169936776618861221839938283876222332124814830207"
+"073816864076428273177778788053613345444299361357958409716099682468768353446625063";

        for (String asText : new String[] {
                "50."+BASE_FRACTION,
                "-37."+BASE_FRACTION,
                "0.00"+BASE_FRACTION,
                "-0.012"+BASE_FRACTION,
                "9999998."+BASE_FRACTION,
                "-8888392."+BASE_FRACTION,
        }) {
            final String DOC = "[ "+asText+" ]";

            try (JsonParser p = createParser(mode, DOC)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                        () -> p.nextToken());
                verifyException(e, "Invalid numeric value ", "exceeds the maximum");
            }
            try (JsonParser p = createParser(UNLIMITED_F, mode, DOC)) {
                assertToken(JsonToken.START_ARRAY, p.nextToken());
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(new BigDecimal(asText), p.getDecimalValue());
            }
        }
    }

    private RecordingStreamReadConstraints _verifyTooLong(int mode, String doc)
    {
        RecordingStreamReadConstraints constraints =
                new RecordingStreamReadConstraints(STRICT_MAX_NUM_LEN);
        final JsonFactory f = JsonFactory.builder()
                .recyclerPool(JsonRecyclerPools.nonRecyclingPool())
                .streamReadConstraints(constraints)
                .build();
        try (JsonParser p = createParser(f, mode, doc)) {
            StreamConstraintsException e = assertThrows(StreamConstraintsException.class,
                    () -> p.nextToken());
            verifyException(e, "Number value length (");
            verifyException(e, "exceeds the maximum allowed");
        }
        return constraints;
    }

    private void _verifyFailedEarly(int mode, int failingLength)
    {
        assertTrue(failingLength > 0, "Mode "+mode+" did not record failing length validation");
        assertTrue(failingLength < (OVERSIZED_INT_LEN / 10),
                "Mode "+mode+": length validation occurred too late: "
                        + failingLength + " digits for " + OVERSIZED_INT_LEN + "-digit input");
    }

    private void _testNumberAtMaxLength(int mode, String value)
    {
        try (JsonParser p = createParser(STRICT_F, mode, value + " ")) {
            if (value.indexOf('.') < 0) {
                assertToken(JsonToken.VALUE_NUMBER_INT, p.nextToken());
                assertEquals(value, p.getString());
            } else {
                assertToken(JsonToken.VALUE_NUMBER_FLOAT, p.nextToken());
                assertEquals(new BigDecimal(value), p.getDecimalValue());
            }
            assertNull(p.nextToken());
        }
    }

    private static String repeatDigit(char digit, int count) {
        return String.valueOf(digit).repeat(count);
    }
}

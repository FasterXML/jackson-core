package tools.jackson.core.unittest.jsonptr;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JsonPointer;
import tools.jackson.core.unittest.JacksonCoreTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.assertThat;

class JsonPointer1328Test extends JacksonCoreTestBase
{
    // 5k enough on some systems to reproduce; use 10k
    private final static int DEPTH = 10_000;

    // [core#1328]: verify efficient operation of JsonPointer.head()
    @Test
    void deepHead()
    {
        final String INPUT = repeat("/a", DEPTH);
        JsonPointer origPtr = JsonPointer.compile(INPUT);
        JsonPointer head = origPtr.head();
        final String fullHead = head.toString();
        assertEquals(repeat("/a", DEPTH - 1), fullHead);

        // But let's also traverse the hierarchy to make sure (sampled, since
        // each `toString()` is O(length)):
        int count = 0;
        for (JsonPointer ctr = head; ctr != JsonPointer.empty(); ctr = ctr.tail()) {
            if ((++count % 97) == 1) {
                assertThat(fullHead).endsWith(ctr.toString());
            }
        }
        assertEquals(DEPTH - 1, count);
    }

    private final static String repeat(String part, int count) {
        StringBuilder sb = new StringBuilder(count * part.length());
        int index = 0;
        while (--count >= 0) {
            // Add variation so we'll have "a0" .. "a8"; this to try
            // to avoid possibility of accidentally "working" with
            // super-repetitive paths
            sb.append(part).append(index % 9);
            ++index;
        }
        return sb.toString();
    }
    
}

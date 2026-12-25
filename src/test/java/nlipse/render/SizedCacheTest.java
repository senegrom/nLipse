package nlipse.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class SizedCacheTest {
    /** Each value is as big as its number says. */
    private final SizedCache<String, Integer> cache = new SizedCache<>(10, Integer::longValue);

    @Test
    void valuesThatWereNotUsedForLongestMakeRoom() {
        cache.put("a", 4);
        cache.put("b", 3);
        cache.put("c", 3);
        assertEquals(10, cache.bytes());
        assertEquals(4, cache.get("a"));

        cache.put("d", 2);
        assertNull(cache.get("b"));
        assertEquals(4, cache.get("a"));
        assertEquals(3, cache.get("c"));
        assertEquals(2, cache.get("d"));
        assertEquals(9, cache.bytes());

        cache.put("e", 10);
        assertNull(cache.get("d"));
        assertEquals(10, cache.get("e"));
        assertEquals(10, cache.bytes());
    }

    @Test
    void aValueBiggerThanTheBudgetLeavesTheOthersAlone() {
        cache.put("a", 6);
        cache.put("b", 11);
        assertNull(cache.get("b"));
        assertEquals(6, cache.get("a"));
        assertEquals(6, cache.bytes());
    }

    @Test
    void aReplacedValueNoLongerCounts() {
        cache.put("a", 6);
        cache.put("a", 7);
        cache.put("b", 3);
        assertEquals(7, cache.get("a"));
        assertEquals(10, cache.bytes());
    }
}

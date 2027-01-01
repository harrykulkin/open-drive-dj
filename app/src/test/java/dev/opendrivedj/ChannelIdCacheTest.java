package dev.opendrivedj;

import dev.opendrivedj.dj.ChannelIdCache;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertNull;

public final class ChannelIdCacheTest {
    public static void runAll() {
        respects30DayTtlAndCaseInsensitivity();
        evictsOldestWhenOverCapacity();
    }

    @Test
    public void testRespects30DayTtlAndCaseInsensitivity() {
        respects30DayTtlAndCaseInsensitivity();
    }

    @Test
    public void testEvictsOldestWhenOverCapacity() {
        evictsOldestWhenOverCapacity();
    }

    public static void respects30DayTtlAndCaseInsensitivity() {
        ChannelIdCache cache = new ChannelIdCache();
        long t0 = 1_000_000L;
        cache.put("@IU_Official", "UC3SyT4_WLHzN7JmHQwKQZww", t0);
        assertEquals("UC3SyT4_WLHzN7JmHQwKQZww", cache.get("@iu_official", t0 + 1_000L), "case-insensitive hit");
        assertNull(cache.get("@iu_official", t0 + ChannelIdCache.TTL_MS), "expired at 30d");
    }

    public static void evictsOldestWhenOverCapacity() {
        ChannelIdCache cache = new ChannelIdCache(2, ChannelIdCache.TTL_MS);
        cache.put("a", "UC1", 0L);
        cache.put("b", "UC2", 0L);
        cache.put("c", "UC3", 0L);
        assertNull(cache.get("a", 10L), "oldest evicted");
        assertEquals("UC2", cache.get("b", 10L), "b kept");
        assertEquals("UC3", cache.get("c", 10L), "c kept");
    }
}

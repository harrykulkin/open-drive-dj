package dev.opendrivedj;

import dev.opendrivedj.dj.DjQueue;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertNull;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class DjQueueTest {
    public static void runAll() {
        filtersShortsTeasersAndDuplicates();
        capsAtFiveAndNavigatesHistory();
    }

    @Test
    public void testFiltersShortsTeasersAndDuplicates() {
        filtersShortsTeasersAndDuplicates();
    }

    @Test
    public void testCapsAtFiveAndNavigatesHistory() {
        capsAtFiveAndNavigatesHistory();
    }

    public static void filtersShortsTeasersAndDuplicates() {
        assertTrue(DjQueue.isFilteredOut("IU #shorts preview"), "shorts filtered");
        assertTrue(DjQueue.isFilteredOut("New Song MV Teaser"), "teaser filtered");
        assertTrue(DjQueue.isFilteredOut("컴백 티저 공개"), "ko teaser filtered");
        assertFalse(DjQueue.isFilteredOut("IU - Through the Night (Official MV)"), "valid mv kept");

        DjQueue q = new DjQueue();
        int added = q.replaceWithFiltered(List.of(
                new DjQueue.Item("vid00000001", "Song One #shorts", "ch"),
                new DjQueue.Item("vid00000002", "Song Two Teaser", "ch"),
                new DjQueue.Item("vid00000003", "Real Song A", "ch"),
                new DjQueue.Item("vid00000003", "Real Song A CopyId", "ch"),
                new DjQueue.Item("vid00000004", "Real Song A", "ch"),
                new DjQueue.Item("shortid", "Invalid Short ID", "ch"),
                new DjQueue.Item("vid00000005", "Real Song B", "ch")
        ));
        assertEquals(2, added, "only 2 clean unique tracks added");
        assertEquals("vid00000003", q.peek().videoId, "first clean track");
    }

    public static void capsAtFiveAndNavigatesHistory() {
        DjQueue q = new DjQueue(5);
        int added = q.replaceWithFiltered(List.of(
                new DjQueue.Item("aaaaaaaaa01", "Track 1", "c"),
                new DjQueue.Item("aaaaaaaaa02", "Track 2", "c"),
                new DjQueue.Item("aaaaaaaaa03", "Track 3", "c"),
                new DjQueue.Item("aaaaaaaaa04", "Track 4", "c"),
                new DjQueue.Item("aaaaaaaaa05", "Track 5", "c"),
                new DjQueue.Item("aaaaaaaaa06", "Track 6", "c")
        ));
        assertEquals(5, added, "capped at 5");
        assertEquals("aaaaaaaaa01", q.next().videoId, "next 1");
        assertEquals("aaaaaaaaa02", q.next().videoId, "next 2");
        assertEquals(1, q.historySize(), "history has 1");
        assertEquals("aaaaaaaaa01", q.previous().videoId, "prev returns track 1");
        assertNull(q.previous(), "no more history");
    }
}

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
        prefersSinglesOverCompilationsUnlessRequested();
        enqueueRadioMixSkipsHistorySeedAndDuplicates();
    }

    @Test
    public void testFiltersShortsTeasersAndDuplicates() {
        filtersShortsTeasersAndDuplicates();
    }

    @Test
    public void testCapsAtFiveAndNavigatesHistory() {
        capsAtFiveAndNavigatesHistory();
    }

    @Test
    public void testPrefersSinglesOverCompilationsUnlessRequested() {
        prefersSinglesOverCompilationsUnlessRequested();
    }

    @Test
    public void testEnqueueRadioMixSkipsHistorySeedAndDuplicates() {
        enqueueRadioMixSkipsHistorySeedAndDuplicates();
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

        q.markPlayed(new DjQueue.Item("bbbbbbbbb01", "Radio Seed", "c"));
        q.replaceWithFiltered(List.of(new DjQueue.Item("bbbbbbbbb02", "Same Song Cover", "c")));
        assertEquals(1, q.size(), "upcoming populated before clearUpcoming");
        assertEquals("https://www.youtube.com/watch?v=bbbbbbbbb01&list=RDbbbbbbbbb01&autoplay=1",
                q.getCurrent().watchUrl, "queue item watchUrl includes radio mix");
        int prevHistory = q.historySize();
        q.clearUpcoming();
        assertEquals(0, q.size(), "clearUpcoming empties upcoming");
        assertEquals("bbbbbbbbb01", q.getCurrent().videoId, "clearUpcoming keeps current");
        assertEquals(prevHistory, q.historySize(), "clearUpcoming preserves history");
    }

    public static void prefersSinglesOverCompilationsUnlessRequested() {
        String compTitle = "올페스 - 머무르 7곡 꿈꾸던 어른이 되었나요? 26분";
        assertTrue(DjQueue.isCompilationItem(compTitle), "7곡/26분 flagged as compilation");
        assertFalse(DjQueue.isCompilationItem("올페스 - 머무르 (Official Audio)"), "single track not compilation");
        assertFalse(DjQueue.isCompilationRequested("올페스 머무르"), "normal query does not request compilation");
        assertTrue(DjQueue.isCompilationRequested("올페스 모음 틀어줘"), "ko compilation query");
        assertTrue(DjQueue.isCompilationRequested("아이유 플레이리스트"), "ko playlist query");
        assertTrue(DjQueue.isCompilationRequested("90s ballad medley"), "en medley query");
        assertTrue(DjQueue.isCompilationRequested("city pop playlist"), "en playlist query");

        List<DjQueue.Item> mixed = List.of(
                new DjQueue.Item("comp0000001", compTitle, "ch"),
                new DjQueue.Item("single00001", "올페스 - 머무르 (Official Audio)", "ch"),
                new DjQueue.Item("single00002", "머무르 - 꿈꾸던 어른이 되었나요?", "ch")
        );

        DjQueue q = new DjQueue();
        assertEquals(3, q.replaceWithFiltered(mixed, "올페스 머무르"), "all kept but reordered");
        assertEquals("single00001", q.next().videoId, "single placed #1");
        assertEquals("single00002", q.next().videoId, "second single placed #2");
        assertEquals("comp0000001", q.next().videoId, "compilation deferred as fallback #3");

        DjQueue qExplicit = new DjQueue();
        assertEquals(3, qExplicit.replaceWithFiltered(mixed, "올페스 모음"), "explicit compilation keeps order");
        assertEquals("comp0000001", qExplicit.next().videoId, "compilation kept #1 when requested");

        DjQueue qOnlyComp = new DjQueue();
        assertEquals(1, qOnlyComp.replaceWithFiltered(List.of(
                new DjQueue.Item("comp0000001", compTitle, "ch")
        ), "올페스 머무르"), "compilation fallback kept when no singles exist");
        assertEquals("comp0000001", qOnlyComp.next().videoId, "fallback compilation playable");
    }

    public static void enqueueRadioMixSkipsHistorySeedAndDuplicates() {
        DjQueue q = new DjQueue(5);
        q.markPlayed(new DjQueue.Item("hist0000001", "Already Played", "ch"));
        q.markPlayed(new DjQueue.Item("curr0000001", "Current Song", "ch"));
        q.enqueueFiltered(List.of(new DjQueue.Item("up000000001", "Already Queued", "ch")));

        int added = q.enqueueRadioMix(List.of(
                new DjQueue.Item("hist0000001", "Already Played", "ch"),
                new DjQueue.Item("curr0000001", "Current Song", "ch"),
                new DjQueue.Item("seed0000001", "Seed Song", "ch"),
                new DjQueue.Item("up000000001", "Already Queued", "ch"),
                new DjQueue.Item("mix00000001", "Fresh Track 1", "ch"),
                new DjQueue.Item("mix00000002", "Fresh Track 2 #shorts", "ch"),
                new DjQueue.Item("mix00000003", "Fresh Track 3", "ch")
        ), "seed0000001");

        assertEquals(2, added, "only 2 fresh tracks added");
        assertEquals(3, q.size(), "existing upcoming preserved + 2 fresh");
        assertEquals("up000000001", q.next().videoId, "existing upcoming stays first");
        assertEquals("mix00000001", q.next().videoId, "fresh mix track 1");
        assertEquals("mix00000003", q.next().videoId, "fresh mix track 3");
    }
}

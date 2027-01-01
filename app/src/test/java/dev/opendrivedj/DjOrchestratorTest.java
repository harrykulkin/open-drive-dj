package dev.opendrivedj;

import dev.opendrivedj.dj.DjLlmClient;
import dev.opendrivedj.dj.DjOrchestrator;
import dev.opendrivedj.dj.DjQueue;
import dev.opendrivedj.dj.YouTubeApiClient;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;

public final class DjOrchestratorTest {
    public static void runAll() {
        resolvesUpToThreeUniqueQueriesOrFallback();
        capsPerQueryResultsForMultiQuery();
        interleavesMultipleQueriesRoundRobinIntoQueue();
    }

    @Test
    public void testResolvesUpToThreeUniqueQueriesOrFallback() {
        resolvesUpToThreeUniqueQueriesOrFallback();
    }

    @Test
    public void testCapsPerQueryResultsForMultiQuery() {
        capsPerQueryResultsForMultiQuery();
    }

    @Test
    public void testInterleavesMultipleQueriesRoundRobinIntoQueue() {
        interleavesMultipleQueriesRoundRobinIntoQueue();
    }

    public static void resolvesUpToThreeUniqueQueriesOrFallback() {
        DjLlmClient.DjPlan plan = new DjLlmClient.DjPlan(
                "playlist",
                Arrays.asList("  alpha  ", "beta", "alpha", "", "gamma", "delta"),
                "",
                "");
        List<String> resolved = DjOrchestrator.resolveSearchQueries(plan, "fallback");
        assertEquals(3, resolved.size(), "capped at 3 unique non-empty queries");
        assertEquals("alpha", resolved.get(0), "query 0");
        assertEquals("beta", resolved.get(1), "query 1");
        assertEquals("gamma", resolved.get(2), "query 2");

        DjLlmClient.DjPlan empty = new DjLlmClient.DjPlan("single", List.of("  "), "", "");
        List<String> fb = DjOrchestrator.resolveSearchQueries(empty, "city pop");
        assertEquals(1, fb.size(), "fallback used when plan queries empty");
        assertEquals("city pop", fb.get(0), "fallback query");
    }

    public static void capsPerQueryResultsForMultiQuery() {
        assertEquals(YouTubeApiClient.DEFAULT_MAX_RESULTS, DjOrchestrator.perQueryMaxResults(1),
                "single query keeps default 8");
        assertEquals(4, DjOrchestrator.perQueryMaxResults(2), "2 queries use 4 each");
        assertEquals(4, DjOrchestrator.perQueryMaxResults(3), "3 queries use 4 each");
    }

    public static void interleavesMultipleQueriesRoundRobinIntoQueue() {
        List<YouTubeApiClient.SearchResult> q0 = Arrays.asList(
                new YouTubeApiClient.SearchResult("q0000000001", "Q0 Song 1", "c0"),
                new YouTubeApiClient.SearchResult("q0000000002", "Q0 Song 2", "c0"),
                new YouTubeApiClient.SearchResult("q0000000003", "Q0 Song 3", "c0"),
                new YouTubeApiClient.SearchResult("q0000000004", "Q0 Song 4", "c0"));
        List<YouTubeApiClient.SearchResult> q1 = Arrays.asList(
                new YouTubeApiClient.SearchResult("q1000000001", "Q1 Song 1", "c1"),
                new YouTubeApiClient.SearchResult("q0000000001", "Duplicate Q0 Song 1", "c0"),
                new YouTubeApiClient.SearchResult("q1000000002", "Q1 Song 2", "c1"));
        List<YouTubeApiClient.SearchResult> q2 = Arrays.asList(
                new YouTubeApiClient.SearchResult("q2000000001", "Q2 Song 1", "c2"),
                new YouTubeApiClient.SearchResult("q2000000002", "Q2 Song 2", "c2"));

        List<YouTubeApiClient.SearchResult> interleaved = DjOrchestrator.interleaveResults(Arrays.asList(q0, q1, q2));
        List<DjQueue.Item> items = new ArrayList<>();
        for (YouTubeApiClient.SearchResult r : interleaved) {
            items.add(r.toQueueItem());
        }

        DjQueue queue = new DjQueue(5);
        int added = queue.replaceWithFiltered(items);
        assertEquals(5, added, "queue filled to cap 5");
        assertEquals("q0000000001", queue.next().videoId, "slot 0 is q0[0]");
        assertEquals("q1000000001", queue.next().videoId, "slot 1 is q1[0]");
        assertEquals("q2000000001", queue.next().videoId, "slot 2 is q2[0]");
        assertEquals("q0000000002", queue.next().videoId, "slot 3 is q0[1]");
        assertEquals("q2000000002", queue.next().videoId, "slot 4 is q2[1] (dup skipped)");
    }
}

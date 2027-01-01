package dev.opendrivedj;

import dev.opendrivedj.dj.DjLlmClient;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class DjLlmClientPlanTest {
    public static void runAll() {
        parsesStructuredJsonPlan();
        parsesMarkdownFencedJson();
        fallsBackToPlainTextQuery();
    }

    @Test
    public void testParsesStructuredJsonPlan() {
        parsesStructuredJsonPlan();
    }

    @Test
    public void testParsesMarkdownFencedJson() {
        parsesMarkdownFencedJson();
    }

    @Test
    public void testFallsBackToPlainTextQuery() {
        fallsBackToPlainTextQuery();
    }

    public static void parsesStructuredJsonPlan() {
        String raw = "{\"mode\":\"playlist\",\"queries\":[\"rainy korean indie\",\"oohyo youth\",\"hyukoh wi ing\"],"
                + "\"artist_handle\":\"@OOHYO\",\"spoken_intro\":\"Playing calm indie for a rainy drive.\"}";
        DjLlmClient.DjPlan plan = DjLlmClient.parsePlanJson(raw, "rainy indie");
        assertEquals("playlist", plan.mode, "mode");
        assertEquals(3, plan.queries.size(), "3 queries");
        assertEquals("rainy korean indie", plan.queries.get(0), "first query");
        assertEquals("@OOHYO", plan.artistHandle, "artist handle");
        assertEquals("Playing calm indie for a rainy drive.", plan.spokenIntro, "spoken intro");
    }

    public static void parsesMarkdownFencedJson() {
        String raw = "```json\n{\"mode\":\"single\",\"queries\":[\"IU Through the Night\"],\"artist_handle\":\"\",\"spoken_intro\":\"Enjoy IU!\"}\n```";
        DjLlmClient.DjPlan plan = DjLlmClient.parsePlanJson(raw, "iu");
        assertEquals("single", plan.mode, "fenced mode");
        assertEquals("IU Through the Night", plan.primaryQuery("fb"), "fenced query");
        assertEquals("Enjoy IU!", plan.spokenIntro, "fenced intro");
    }

    public static void fallsBackToPlainTextQuery() {
        DjLlmClient.DjPlan plan = DjLlmClient.parsePlanJson("city pop driving mix", "fallback");
        assertEquals("single", plan.mode, "plain mode");
        assertEquals("city pop driving mix", plan.primaryQuery("fallback"), "plain query");
        assertTrue(plan.artistHandle.isEmpty(), "empty handle");
    }
}

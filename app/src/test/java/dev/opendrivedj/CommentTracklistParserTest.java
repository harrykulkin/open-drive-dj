package dev.opendrivedj;

import dev.opendrivedj.lyrics.CommentTracklistParser;
import dev.opendrivedj.lyrics.DescriptionChapterParser;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class CommentTracklistParserTest {
    public static void runAll() {
        picksBestTracklistFromComments();
        ignoresSingleTimestampNoise();
        extractsCommentTextsFromJson();
    }

    @Test
    public void testPicksBestTracklistFromComments() {
        picksBestTracklistFromComments();
    }

    @Test
    public void testIgnoresSingleTimestampNoise() {
        ignoresSingleTimestampNoise();
    }

    @Test
    public void testExtractsCommentTextsFromJson() {
        extractsCommentTextsFromJson();
    }

    public static void picksBestTracklistFromComments() {
        String c1 = "Great video! 01:23 best part";
        String c2 = "00:00 Track A\n03:10 Track B\n06:45 Track C\n";
        List<DescriptionChapterParser.Chapter> best = CommentTracklistParser.parseBestFromComments(List.of(c1, c2));
        assertEquals(3, best.size(), "picks comment with 3 chapters");
        assertEquals("Track B", best.get(1).label, "second chapter label");
    }

    public static void ignoresSingleTimestampNoise() {
        assertTrue(CommentTracklistParser.parse("02:15 amazing vocals").isEmpty(), "single timestamp ignored");
        assertTrue(CommentTracklistParser.parse("").isEmpty(), "empty ignored");
    }

    public static void extractsCommentTextsFromJson() {
        String json = "{"
                + "\"items\":["
                + "  {\"snippet\":{\"topLevelComment\":{\"snippet\":{\"textOriginal\":\"00:00 First\\n02:30 Second\"}}}},"
                + "  {\"snippet\":{\"topLevelComment\":{\"snippet\":{\"textDisplay\":\"Fallback display text\"}}}},"
                + "  {\"snippet\":{\"topLevelComment\":{\"snippet\":{}}}}"
                + "]}";
        List<String> extracted = CommentTracklistParser.extractCommentTextsFromJson(json);
        assertEquals(2, extracted.size(), "extracts textOriginal and textDisplay fallback");
        assertEquals("00:00 First\n02:30 Second", extracted.get(0), "first comment textOriginal");
        assertEquals("Fallback display text", extracted.get(1), "second comment textDisplay");
        assertTrue(CommentTracklistParser.extractCommentTextsFromJson("").isEmpty(), "empty json");
        assertTrue(CommentTracklistParser.extractCommentTextsFromJson("{bad json").isEmpty(), "malformed json");
    }
}

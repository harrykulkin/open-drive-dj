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
    }

    @Test
    public void testPicksBestTracklistFromComments() {
        picksBestTracklistFromComments();
    }

    @Test
    public void testIgnoresSingleTimestampNoise() {
        ignoresSingleTimestampNoise();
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
}

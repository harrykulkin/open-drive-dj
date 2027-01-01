package dev.opendrivedj;

import dev.opendrivedj.lyrics.DescriptionChapterParser;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertNull;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class DescriptionChapterParserTest {
    public static void runAll() {
        parsesStandardAndBracketedChapters();
        findsActiveChapterByPosition();
    }

    @Test
    public void testParsesStandardAndBracketedChapters() {
        parsesStandardAndBracketedChapters();
    }

    @Test
    public void testFindsActiveChapterByPosition() {
        findsActiveChapterByPosition();
    }

    public static void parsesStandardAndBracketedChapters() {
        String desc = "Tracklist:\n"
                + "00:00 Artist One - Opening Track\n"
                + "[03:45] Second Track\n"
                + "1:02:15 Encore Live\n"
                + "Not a chapter line 99:99 invalid\n";
        List<DescriptionChapterParser.Chapter> chapters = DescriptionChapterParser.parse(desc);
        assertEquals(3, chapters.size(), "chapter count");
        assertEquals(0L, chapters.get(0).startMs, "ch0 start");
        assertEquals("Artist One - Opening Track", chapters.get(0).label, "ch0 label");
        assertEquals(225_000L, chapters.get(1).startMs, "ch1 start");
        assertEquals("Second Track", chapters.get(1).label, "ch1 label");
        assertEquals(3_735_000L, chapters.get(2).startMs, "ch2 start");
    }

    public static void findsActiveChapterByPosition() {
        List<DescriptionChapterParser.Chapter> chapters = DescriptionChapterParser.parse(
                "00:10 Intro\n01:00 Verse\n02:30 Chorus\n");
        assertNull(DescriptionChapterParser.chapterAt(chapters, 5_000L), "before first chapter");
        assertEquals("Intro", DescriptionChapterParser.chapterAt(chapters, 10_000L).label, "at ch0");
        assertEquals("Verse", DescriptionChapterParser.chapterAt(chapters, 90_000L).label, "inside ch1");
        assertTrue(DescriptionChapterParser.chapterAt(chapters, 200_000L).label.equals("Chorus"), "inside ch2");
    }
}

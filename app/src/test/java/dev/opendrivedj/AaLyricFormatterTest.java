package dev.opendrivedj;

import dev.opendrivedj.lyrics.AaLyricFormatter;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class AaLyricFormatterTest {
    public static void runAll() {
        normalizesWhitespaceAndTruncatesCleanly();
        fallsBackToArtistTitleWhenLyricEmpty();
    }

    @Test
    public void testNormalizesWhitespaceAndTruncatesCleanly() {
        normalizesWhitespaceAndTruncatesCleanly();
    }

    @Test
    public void testFallsBackToArtistTitleWhenLyricEmpty() {
        fallsBackToArtistTitleWhenLyricEmpty();
    }

    public static void normalizesWhitespaceAndTruncatesCleanly() {
        assertEquals("Hello world", AaLyricFormatter.formatLine("  Hello\n\tworld  "), "whitespace collapsed");
        String longLine = "This is a very long lyric line that definitely exceeds the Android Auto subtitle cap";
        String out = AaLyricFormatter.formatLine(longLine, 30);
        assertTrue(out.length() <= 30, "truncated within limit: " + out);
        assertTrue(out.endsWith("…"), "ellipsis appended");
    }

    public static void fallsBackToArtistTitleWhenLyricEmpty() {
        assertEquals("IU - Through the Night",
                AaLyricFormatter.formatSubtitle("IU", "Through the Night", "", 44),
                "artist-title fallback");
    }
}

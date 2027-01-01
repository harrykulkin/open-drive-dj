package dev.opendrivedj.lyrics;

/**
 * Pure-JVM formatter for mirroring the active lyric line into Android Auto MediaSession metadata.
 * Truncates long lines cleanly at word boundaries and sanitizes control characters.
 */
public final class AaLyricFormatter {
    public static final int DEFAULT_MAX_CHARS = 44;

    private AaLyricFormatter() {
    }

    public static String formatLine(String line) {
        return formatLine(line, DEFAULT_MAX_CHARS);
    }

    public static String formatLine(String line, int maxChars) {
        if (line == null) {
            return "";
        }
        int limit = Math.max(8, maxChars);
        String clean = line.replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (clean.isEmpty()) {
            return "";
        }
        if (clean.length() <= limit) {
            return clean;
        }
        int cut = limit - 1;
        int lastSpace = clean.lastIndexOf(' ', cut);
        if (lastSpace >= limit / 2) {
            return clean.substring(0, lastSpace).trim() + "…";
        }
        return clean.substring(0, cut).trim() + "…";
    }

    public static String formatSubtitle(String artist, String title, String lyricLine, int maxChars) {
        String formatted = formatLine(lyricLine, maxChars);
        if (!formatted.isEmpty()) {
            return formatted;
        }
        String a = artist == null ? "" : artist.trim();
        String t = title == null ? "" : title.trim();
        if (!a.isEmpty() && !t.isEmpty()) {
            return formatLine(a + " - " + t, maxChars);
        }
        return formatLine(t.isEmpty() ? a : t, maxChars);
    }
}

package dev.opendrivedj.lyrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JVM parser for timestamped chapter / tracklist lines inside YouTube video descriptions.
 * Supports formats like:
 * <ul>
 *   <li>{@code 00:00 Artist - Title}</li>
 *   <li>{@code [03:45] Title (Artist)}</li>
 *   <li>{@code 1:02:15 Track Name}</li>
 * </ul>
 */
public final class DescriptionChapterParser {
    private static final Pattern CHAPTER_LINE = Pattern.compile(
            "^\\s*(?:\\d+\\.\\s*)?\\[?(\\d{1,2}:)?(\\d{1,2}):(\\d{2})\\]?\\s*[-–—|•·:]*\\s*(.+?)\\s*$");

    public static final class Chapter implements Comparable<Chapter> {
        public final long startMs;
        public final String label;

        public Chapter(long startMs, String label) {
            this.startMs = startMs;
            this.label = label == null ? "" : label.trim();
        }

        @Override
        public int compareTo(Chapter other) {
            return Long.compare(this.startMs, other.startMs);
        }
    }

    private DescriptionChapterParser() {
    }

    public static List<Chapter> parse(String description) {
        List<Chapter> out = new ArrayList<>();
        if (description == null || description.trim().isEmpty()) {
            return out;
        }
        for (String line : description.split("\\r?\\n")) {
            Matcher m = CHAPTER_LINE.matcher(line);
            if (!m.matches()) {
                continue;
            }
            long hours = 0L;
            if (m.group(1) != null) {
                String h = m.group(1).replace(":", "");
                hours = Long.parseLong(h);
            }
            long mins = Long.parseLong(m.group(2));
            long secs = Long.parseLong(m.group(3));
            if (mins >= 60 && hours == 0) {
                continue;
            }
            if (secs >= 60) {
                continue;
            }
            String label = m.group(4).trim();
            if (label.isEmpty()) {
                continue;
            }
            long startMs = (hours * 3600L + mins * 60L + secs) * 1000L;
            out.add(new Chapter(startMs, label));
        }
        Collections.sort(out);
        return out;
    }

    /** Returns the active chapter at {@code positionMs}, or null when before the first chapter. */
    public static Chapter chapterAt(List<Chapter> chapters, long positionMs) {
        if (chapters == null || chapters.isEmpty()) {
            return null;
        }
        long target = Math.max(0L, positionMs);
        Chapter active = null;
        for (Chapter ch : chapters) {
            if (ch.startMs <= target) {
                active = ch;
            } else {
                break;
            }
        }
        return active;
    }
}

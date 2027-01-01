package dev.opendrivedj.lyrics;

import java.util.Collections;
import java.util.List;

/**
 * Pure-JVM opt-in parser for timestamped tracklists posted inside YouTube comments.
 * Only used when the user explicitly enables the comment tracklist option in Settings.
 */
public final class CommentTracklistParser {
    private CommentTracklistParser() {
    }

    /**
     * Parses the best tracklist (>= 2 timestamped entries) from a list of comment bodies.
     */
    public static List<DescriptionChapterParser.Chapter> parseBestFromComments(List<String> comments) {
        if (comments == null || comments.isEmpty()) {
            return Collections.emptyList();
        }
        List<DescriptionChapterParser.Chapter> best = Collections.emptyList();
        for (String comment : comments) {
            if (comment == null || comment.trim().isEmpty()) continue;
            List<DescriptionChapterParser.Chapter> parsed = DescriptionChapterParser.parse(comment);
            if (parsed.size() >= 2 && parsed.size() > best.size()) {
                best = parsed;
            }
        }
        return best;
    }

    /**
     * Convenience wrapper for a single raw comment text block.
     */
    public static List<DescriptionChapterParser.Chapter> parse(String commentText) {
        if (commentText == null || commentText.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<DescriptionChapterParser.Chapter> parsed = DescriptionChapterParser.parse(commentText);
        return parsed.size() >= 2 ? parsed : Collections.emptyList();
    }
}

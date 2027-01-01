package dev.opendrivedj.playback;

/**
 * Immutable snapshot of the currently tracked media session.
 */
public final class ActiveTrackContext {
    public final String packageName;
    public final String title;
    public final String artist;
    public final long durationMs;
    public final long positionMs;
    public final boolean playing;
    public final long actions;
    public final String videoId;

    public ActiveTrackContext(
            String packageName,
            String title,
            String artist,
            long durationMs,
            long positionMs,
            boolean playing,
            long actions) {
        this(packageName, title, artist, durationMs, positionMs, playing, actions, "");
    }

    public ActiveTrackContext(
            String packageName,
            String title,
            String artist,
            long durationMs,
            long positionMs,
            boolean playing,
            long actions,
            String videoId) {
        this.packageName = packageName == null ? "" : packageName;
        this.title = title == null ? "" : title.trim();
        this.artist = artist == null ? "" : artist.trim();
        this.durationMs = Math.max(0L, durationMs);
        this.positionMs = Math.max(0L, positionMs);
        this.playing = playing;
        this.actions = actions;
        this.videoId = videoId == null ? "" : videoId.trim();
    }

    public ActiveTrackContext withVideoId(String newVideoId) {
        return new ActiveTrackContext(packageName, title, artist, durationMs, positionMs, playing, actions, newVideoId);
    }

    public String trackKey() {
        return packageName + "|" + title + "|" + artist;
    }

    public boolean hasTitle() {
        return !title.isEmpty();
    }

    /** Formats a natural spoken description such as "Artist - Title". */
    public String toSpokenLabel() {
        if (title.isEmpty()) {
            return "";
        }
        String cleanTitle = title.replaceAll("[\\[(【].*?[\\])】]", " ").replaceAll("\\s+", " ").trim();
        if (cleanTitle.isEmpty()) {
            cleanTitle = title;
        }
        String cleanArtist = artist.replaceAll("(?i)\\s*(- Topic|VEVO|Official)\\s*$", "").trim();
        return cleanArtist.isEmpty() ? cleanTitle : cleanArtist + " - " + cleanTitle;
    }
}

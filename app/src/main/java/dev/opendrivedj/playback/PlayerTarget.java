package dev.opendrivedj.playback;

/**
 * Supported media player targets for playback routing and session tracking.
 */
public enum PlayerTarget {
    BRAVE("com.brave.browser", "Brave Browser"),
    YOUTUBE_MUSIC("com.google.android.apps.youtube.music", "YouTube Music"),
    YOUTUBE("com.google.android.youtube", "YouTube"),
    SPOTIFY("com.spotify.music", "Spotify"),
    ANY_ACTIVE("", "Any Active Player");

    public final String packageName;
    public final String displayName;

    PlayerTarget(String packageName, String displayName) {
        this.packageName = packageName;
        this.displayName = displayName;
    }

    public static PlayerTarget fromStorage(String value) {
        if (value == null || value.trim().isEmpty()) {
            return BRAVE;
        }
        for (PlayerTarget t : values()) {
            if (t.name().equalsIgnoreCase(value.trim()) || t.packageName.equalsIgnoreCase(value.trim())) {
                return t;
            }
        }
        return BRAVE;
    }
}

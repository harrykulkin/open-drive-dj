package dev.opendrivedj.dj;

import dev.opendrivedj.playback.ActiveTrackContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-JVM decision and formatting logic for {@link DjRemoteActivity}.
 * Keeps UI action routing, candidate filtering, and track status formatting testable without Android.
 */
public final class DjRemoteActionPlanner {
    public enum ActionType {
        EMPTY,
        SEARCH_CANDIDATES,
        ZERO_KEY_SEARCH,
        PAUSE,
        RESUME,
        NEXT,
        PREV,
        NOW_PLAYING,
        KARAOKE_OPEN,
        KARAOKE_CLOSE,
        STOP_VOICE
    }

    public static final class Action {
        public final ActionType type;
        public final String query;

        public Action(ActionType type, String query) {
            this.type = type;
            this.query = query == null ? "" : query.trim();
        }
    }

    private DjRemoteActionPlanner() {
    }

    /**
     * Maps raw text input from the DJ remote screen into a concrete UI action.
     * Plain text that does not match a transport command is treated as a music search query.
     */
    public static Action plan(String rawInput, boolean hasYouTubeApiKey) {
        String trimmed = rawInput == null ? "" : rawInput.trim();
        if (trimmed.isEmpty()) {
            return new Action(ActionType.EMPTY, "");
        }
        DjIntentParser.Intent intent = DjIntentParser.parse(trimmed);
        switch (intent.type) {
            case PAUSE:
                return new Action(ActionType.PAUSE, "");
            case RESUME:
                return new Action(ActionType.RESUME, "");
            case NEXT:
                return new Action(ActionType.NEXT, "");
            case PREV:
                return new Action(ActionType.PREV, "");
            case NOW_PLAYING:
                return new Action(ActionType.NOW_PLAYING, "");
            case KARAOKE_OPEN:
                return new Action(ActionType.KARAOKE_OPEN, "");
            case KARAOKE_CLOSE:
                return new Action(ActionType.KARAOKE_CLOSE, "");
            case STOP_VOICE:
                return new Action(ActionType.STOP_VOICE, "");
            case PLAY_QUERY:
            case UNKNOWN:
            default: {
                String query = intent.query.isEmpty() ? trimmed : intent.query;
                return new Action(
                        hasYouTubeApiKey ? ActionType.SEARCH_CANDIDATES : ActionType.ZERO_KEY_SEARCH,
                        query);
            }
        }
    }

    /**
     * Filters out shorts, teasers, trailers, and duplicate/invalid video IDs from search candidates.
     * If all items are filtered out, returns an empty list.
     */
    public static List<DjQueue.Item> filterCandidates(List<DjQueue.Item> raw, int limit) {
        if (raw == null || raw.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        DjQueue temp = new DjQueue(limit);
        temp.enqueueFiltered(raw);
        return temp.snapshot();
    }

    /**
     * Builds the remaining upcoming queue after the user selects {@code selectedIndex}.
     */
    public static List<DjQueue.Item> remainingAfterSelection(List<DjQueue.Item> items, int selectedIndex) {
        if (items == null || items.isEmpty() || selectedIndex < 0 || selectedIndex >= items.size()) {
            return Collections.emptyList();
        }
        List<DjQueue.Item> remaining = new ArrayList<>();
        for (int i = selectedIndex + 1; i < items.size(); i++) {
            remaining.add(items.get(i));
        }
        return remaining;
    }

    /**
     * Formats a compact 1-line status string for the current media session.
     */
    public static String formatTrackStatusLine(ActiveTrackContext track) {
        if (track == null || !track.hasTitle()) {
            return "No active track";
        }
        String label = track.toSpokenLabel();
        if (label.isEmpty()) {
            label = track.title;
        }
        String statePrefix = track.playing ? "Playing: " : "Paused: ";
        return statePrefix + label;
    }

    public static String formatLyricsToggleLabel(boolean overlayShowing) {
        return overlayShowing ? "Lyrics: ON" : "Lyrics: OFF";
    }

    public static String formatPlayPauseLabel(ActiveTrackContext track) {
        return (track != null && track.playing) ? "Pause" : "Play";
    }
}

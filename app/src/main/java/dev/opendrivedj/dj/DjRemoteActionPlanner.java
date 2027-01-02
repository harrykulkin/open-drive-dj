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
    public static final String ACTION_ASK_DJ = "dev.opendrivedj.action.ASK_DJ";
    public static final String EXTRA_QUERY = "dev.opendrivedj.extra.QUERY";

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
     * Extracts a direct DJ query string from intent extras, preferring {@link #EXTRA_QUERY}
     * and falling back to {@code android.intent.extra.TEXT}. Returns an empty string when absent.
     */
    public static String extractQuery(String extraQuery, String extraText) {
        if (extraQuery != null) {
            String q = extraQuery.trim();
            if (!q.isEmpty()) {
                return q;
            }
        }
        if (extraText != null) {
            String t = extraText.trim();
            if (!t.isEmpty()) {
                return t;
            }
        }
        return "";
    }

    /**
     * Extracts a direct DJ query string from an {@code opendrivedj://ask?q=...} URI.
     * Supports {@code q}, {@code query}, and {@code text} query parameters.
     */
    public static String extractQueryFromUri(String rawUri) {
        if (rawUri == null) {
            return "";
        }
        String uri = rawUri.trim();
        if (!uri.toLowerCase(java.util.Locale.ROOT).startsWith("opendrivedj://")) {
            return "";
        }
        int qIdx = uri.indexOf('?');
        if (qIdx < 0 || qIdx + 1 >= uri.length()) {
            return "";
        }
        String queryPart = uri.substring(qIdx + 1);
        int hashIdx = queryPart.indexOf('#');
        if (hashIdx >= 0) {
            queryPart = queryPart.substring(0, hashIdx);
        }
        for (String pair : queryPart.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = pair.substring(0, eq).trim();
            if ("q".equals(key) || "query".equals(key) || "text".equals(key)) {
                String rawVal = pair.substring(eq + 1);
                String decoded;
                try {
                    decoded = java.net.URLDecoder.decode(rawVal, "UTF-8").trim();
                } catch (IllegalArgumentException | java.io.UnsupportedEncodingException ignored) {
                    decoded = rawVal.trim();
                }
                if (!decoded.isEmpty()) {
                    return decoded;
                }
            }
        }
        return "";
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
     * Prefers single tracks over compilation/medley uploads unless {@code query} explicitly requests one.
     * If all items are filtered out, returns an empty list.
     */
    public static List<DjQueue.Item> filterCandidates(List<DjQueue.Item> raw, int limit) {
        return filterCandidates(raw, limit, "");
    }

    public static List<DjQueue.Item> filterCandidates(List<DjQueue.Item> raw, int limit, String query) {
        if (raw == null || raw.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        DjQueue temp = new DjQueue(limit);
        temp.enqueueFiltered(raw, query);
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
     * Returns true when a BYOK LLM key should be invoked to plan/enrich a music search request.
     * Transport commands (pause/next/prev/lyrics) bypass the LLM for instant deterministic response.
     */
    public static boolean shouldInvokeLlm(Action action, boolean hasLlmKey) {
        if (!hasLlmKey || action == null) {
            return false;
        }
        return action.type == ActionType.SEARCH_CANDIDATES
                || action.type == ActionType.ZERO_KEY_SEARCH;
    }

    /**
     * Selects the primary search query from an LLM {@link DjLlmClient.DjPlan}, falling back
     * cleanly to {@code fallbackQuery} when the plan is null or contains no valid query.
     */
    public static String resolvePlannedQuery(DjLlmClient.DjPlan plan, String fallbackQuery) {
        String fb = fallbackQuery == null ? "" : fallbackQuery.trim();
        if (plan == null) {
            return fb;
        }
        String planned = plan.primaryQuery(fb).trim();
        return planned.isEmpty() ? fb : planned;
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

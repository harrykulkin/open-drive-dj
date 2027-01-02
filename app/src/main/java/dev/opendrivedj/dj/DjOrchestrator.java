package dev.opendrivedj.dj;

import android.content.Context;

import dev.opendrivedj.R;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.overlay.LyricsTracker;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Coordinates voice intent parsing, boilerplate taste substitution, Zero-Key search fallback,
 * BYOK LLM structured JSON planning, {@link DjQueue} population, and playback routing.
 */
public final class DjOrchestrator {
    private static final Pattern BOILERPLATE_RE = Pattern.compile(
            "(?i)^(?:trending\\s*music|top\\s*music\\s*playlist|music|song|songs|recommend(?:\\s*a\\s*song)?|"
                    + "노래|음악|곡|추천곡|노래\\s*추천|음악\\s*추천|아무\\s*노래|신나는\\s*노래\\s*추천)$");

    public static final class Outcome {
        public final String spokenReply;
        public final boolean stopVoiceAfter;

        public Outcome(String spokenReply, boolean stopVoiceAfter) {
            this.spokenReply = spokenReply == null ? "" : spokenReply;
            this.stopVoiceAfter = stopVoiceAfter;
        }
    }

    private DjOrchestrator() {
    }

    /** Returns true for generic boilerplate requests that should draw from {@link LocalTasteStore}. */
    public static boolean isBoilerplateQuery(String query) {
        if (query == null || query.trim().isEmpty()) {
            return true;
        }
        return BOILERPLATE_RE.matcher(query.trim()).matches();
    }

    /** Extracts up to 3 unique non-empty search queries from the LLM plan (or falls back). */
    public static List<String> resolveSearchQueries(DjLlmClient.DjPlan plan, String fallbackQuery) {
        Set<String> unique = new LinkedHashSet<>();
        if (plan != null && plan.queries != null) {
            for (String q : plan.queries) {
                if (q != null && !q.trim().isEmpty()) {
                    unique.add(q.trim());
                    if (unique.size() >= 3) {
                        break;
                    }
                }
            }
        }
        if (unique.isEmpty() && fallbackQuery != null && !fallbackQuery.trim().isEmpty()) {
            unique.add(fallbackQuery.trim());
        }
        return new ArrayList<>(unique);
    }
    /** Computes per-query maxResults to reduce quota/latency when issuing multiple queries. */
    public static int perQueryMaxResults(int queryCount) {
        return queryCount <= 1 ? YouTubeApiClient.DEFAULT_MAX_RESULTS : 4;
    }

    /**
     * Returns true only when multiple distinct planned queries are available to interleave.
     * Single-query searches leave {@link DjQueue} empty so YouTube Mix/Radio ({@code list=RD...})
     * plays diverse related tracks instead of repeating 4-5 versions of the same song.
     */
    public static boolean shouldPopulateQueue(int plannedQueryCount) {
        return plannedQueryCount > 1;
    }

    /**
     * Interleaves search result batches round-robin (q0[0], q1[0], q2[0], q0[1], ...)
     * while deduplicating by videoId.
     */
    public static List<YouTubeApiClient.SearchResult> interleaveResults(
            List<List<YouTubeApiClient.SearchResult>> batches) {
        List<YouTubeApiClient.SearchResult> out = new ArrayList<>();
        if (batches == null || batches.isEmpty()) {
            return out;
        }
        Set<String> seenVideoIds = new HashSet<>();
        int maxLen = 0;
        for (List<YouTubeApiClient.SearchResult> b : batches) {
            if (b != null && b.size() > maxLen) {
                maxLen = b.size();
            }
        }
        for (int idx = 0; idx < maxLen; idx++) {
            for (List<YouTubeApiClient.SearchResult> b : batches) {
                if (b == null || idx >= b.size()) {
                    continue;
                }
                YouTubeApiClient.SearchResult r = b.get(idx);
                if (r != null && r.videoId != null && !r.videoId.isEmpty() && seenVideoIds.add(r.videoId)) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    public static String resolveQueryWithTaste(String rawQuery, List<String> favorites) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (isBoilerplateQuery(q) && favorites != null && !favorites.isEmpty()) {
            for (String fav : favorites) {
                if (fav != null && !fav.trim().isEmpty()) {
                    return fav.trim();
                }
            }
        }
        return q.isEmpty() ? "top music playlist" : q;
    }

    public static Outcome handleUtterance(Context ctx, String utterance) {
        Context app = ctx.getApplicationContext();
        DjIntentParser.Intent intent = DjIntentParser.parse(utterance);
        switch (intent.type) {
            case PAUSE:
                PlaybackRouter.setPlaying(app, false);
                return new Outcome(app.getString(R.string.dj_reply_paused), true);
            case RESUME:
                PlaybackRouter.setPlaying(app, true);
                return new Outcome(app.getString(R.string.dj_reply_resuming), true);
            case NEXT: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(app, true, overlayCallback(app));
                return new Outcome(app.getString(ok ? R.string.dj_reply_next : R.string.dj_reply_no_next), true);
            }
            case PREV: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(app, false, overlayCallback(app));
                return new Outcome(app.getString(ok ? R.string.dj_reply_prev : R.string.dj_reply_no_prev), true);
            }
            case STOP_VOICE:
                return new Outcome(app.getString(R.string.dj_reply_stop_voice), true);
            case KARAOKE_OPEN:
                LyricsOverlayManager.show(app, "", "");
                return new Outcome(app.getString(R.string.dj_reply_lyrics_open), true);
            case KARAOKE_CLOSE:
                LyricsOverlayManager.hide(app);
                return new Outcome(app.getString(R.string.dj_reply_lyrics_close), true);
            case NOW_PLAYING: {
                PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
                ActiveTrackContext track = MediaSessionInspector.inspect(app, target);
                if (track != null && track.hasTitle()) {
                    return new Outcome(app.getString(R.string.dj_reply_now_playing_fmt, track.toSpokenLabel()), true);
                }
                return new Outcome(app.getString(R.string.dj_reply_nothing_playing), true);
            }
            case PLAY_QUERY:
            case UNKNOWN: {
                List<String> favs = LocalTasteStore.topFavorites(app, 5);
                String baseQuery = intent.query.isEmpty() ? utterance : intent.query;
                String query = resolveQueryWithTaste(baseQuery, favs);

                // Zero-Key Onboarding: resolve queue candidates directly for browser/YouTube targets,
                // falling back to search results page on network/parse failure.
                String ytKey = SecureSettingsStore.getYouTubeApiKey(app);
                if (ytKey.isEmpty()) {
                    PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
                    if (target != PlayerTarget.YOUTUBE_MUSIC && target != PlayerTarget.SPOTIFY) {
                        List<DjQueue.Item> candidates = YouTubeZeroKeyResolver.resolveVideoItems(query, 1);
                        if (!candidates.isEmpty()) {
                            DjQueue.Item first = candidates.get(0);
                            if (PlaybackRouter.isAllowedWatchUrl(first.watchUrl)) {
                                DjQueue.shared().clearUpcoming();
                                DjQueue.shared().markPlayed(first);
                                String playTitle = first.title.isEmpty() ? query : first.title;
                                LocalTasteStore.recordPlay(app, query);
                                PlaybackRouter.playUrl(app, first.watchUrl, playTitle, overlayCallback(app));
                                return new Outcome(app.getString(R.string.dj_reply_playing_fmt, playTitle), true);
                            }
                        }
                    }
                    boolean launched = PlaybackRouter.playSearchIntent(app, query);
                    if (launched) {
                        LocalTasteStore.recordPlay(app, query);
                        return new Outcome(app.getString(R.string.dj_reply_zero_key_fmt, query), true);
                    }
                    return new Outcome(app.getString(R.string.dj_reply_search_failed), true);
                }

                DjLlmClient.DjPlan plan = DjLlmClient.planFromUtterance(
                        SecureSettingsStore.getLlmProvider(app),
                        SecureSettingsStore.getLlmApiKey(app),
                        SecureSettingsStore.getLlmBaseUrl(app),
                        SecureSettingsStore.getLlmModel(app),
                        query,
                        favs);
                List<String> plannedQueries = resolveSearchQueries(plan, query);
                String primaryQuery = plannedQueries.isEmpty() ? query : plannedQueries.get(0);
                String planHandle = (plan != null && !plan.artistHandle.isEmpty()) ? plan.artistHandle : "";

                int perQueryLimit = perQueryMaxResults(plannedQueries.size());
                List<List<YouTubeApiClient.SearchResult>> resultBatches = new ArrayList<>();
                for (int i = 0; i < plannedQueries.size(); i++) {
                    String searchTerm = plannedQueries.get(i);
                    String handle = (i == 0) ? planHandle : "";
                    if (handle.isEmpty() && searchTerm.startsWith("@")) {
                        int sp = searchTerm.indexOf(' ');
                        handle = sp > 0 ? searchTerm.substring(0, sp) : searchTerm;
                    }
                    String channelId = handle.isEmpty() ? null : YouTubeApiClient.resolveChannelId(ytKey, handle);
                    List<YouTubeApiClient.SearchResult> batch = YouTubeApiClient.searchMusicVideos(
                            ytKey, searchTerm, channelId, perQueryLimit);
                    resultBatches.add(batch);
                }
                List<YouTubeApiClient.SearchResult> combinedResults = interleaveResults(resultBatches);
                if (combinedResults.isEmpty()) {
                    return new Outcome(app.getString(R.string.dj_reply_not_found_fmt, query), true);
                }
                List<DjQueue.Item> queueItems = new ArrayList<>();
                for (YouTubeApiClient.SearchResult r : combinedResults) {
                    queueItems.add(r.toQueueItem());
                }
                DjQueue.Item first;
                if (shouldPopulateQueue(plannedQueries.size())) {
                    DjQueue.shared().replaceWithFiltered(queueItems, query);
                    first = DjQueue.shared().next();
                    if (first == null) {
                        YouTubeApiClient.SearchResult rawFirst = combinedResults.get(0);
                        first = rawFirst.toQueueItem();
                        DjQueue.shared().markPlayed(first);
                    }
                } else {
                    DjQueue temp = new DjQueue(1);
                    temp.replaceWithFiltered(queueItems, query);
                    first = temp.next();
                    if (first == null) {
                        first = combinedResults.get(0).toQueueItem();
                    }
                    DjQueue.shared().clearUpcoming();
                    DjQueue.shared().markPlayed(first);
                }
                LocalTasteStore.recordPlay(app, primaryQuery);
                PlaybackRouter.playUrl(app, first.watchUrl, first.title, overlayCallback(app));
                String reply = (plan != null && !plan.spokenIntro.isEmpty())
                        ? plan.spokenIntro
                        : app.getString(R.string.dj_reply_playing_fmt, first.title);
                return new Outcome(reply, true);
            }
            default:
                return new Outcome(app.getString(R.string.dj_reply_help), true);
        }
    }

    private static PlaybackRouter.Callback overlayCallback(Context app) {
        return new PlaybackRouter.Callback() {
            @Override
            public void onLog(String message) {
                // diagnostics hook
            }

            @Override
            public void onPlaybackConfirmed(ActiveTrackContext track) {
                LyricsTracker.setActiveVideoId(track.videoId);
                if (SecureSettingsStore.isAaAutoOverlayEnabled(app)) {
                    LyricsOverlayManager.show(app, track.title, track.artist, track.videoId);
                }
            }
        };
    }
}

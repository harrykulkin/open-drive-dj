package dev.opendrivedj.dj;

import android.content.Context;

import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.overlay.LyricsTracker;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.ArrayList;
import java.util.List;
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

    /** Picks a taste-based query from favorites when the user gives a boilerplate request. */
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
                return new Outcome("Paused.", true);
            case RESUME:
                PlaybackRouter.setPlaying(app, true);
                return new Outcome("Resuming playback.", true);
            case NEXT: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(app, true, overlayCallback(app));
                return new Outcome(ok ? "Skipping to the next track." : "No next track in queue.", true);
            }
            case PREV: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(app, false, overlayCallback(app));
                return new Outcome(ok ? "Going back." : "No previous track.", true);
            }
            case STOP_VOICE:
                return new Outcome("Stopping voice mode.", true);
            case KARAOKE_OPEN:
                LyricsOverlayManager.show(app, "", "");
                return new Outcome("Opening lyrics overlay.", true);
            case KARAOKE_CLOSE:
                LyricsOverlayManager.hide(app);
                return new Outcome("Closing lyrics overlay.", true);
            case NOW_PLAYING: {
                PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
                ActiveTrackContext track = MediaSessionInspector.inspect(app, target);
                if (track != null && track.hasTitle()) {
                    return new Outcome("Now playing " + track.toSpokenLabel(), true);
                }
                return new Outcome("Nothing is playing right now.", true);
            }
            case PLAY_QUERY:
            case UNKNOWN: {
                List<String> favs = LocalTasteStore.topFavorites(app, 5);
                String baseQuery = intent.query.isEmpty() ? utterance : intent.query;
                String query = resolveQueryWithTaste(baseQuery, favs);

                // Zero-Key Onboarding: launch native search intent / YouTube search URL when no API key.
                String ytKey = SecureSettingsStore.getYouTubeApiKey(app);
                if (ytKey.isEmpty()) {
                    boolean launched = PlaybackRouter.playSearchIntent(app, query);
                    if (launched) {
                        LocalTasteStore.recordPlay(app, query);
                        return new Outcome("Searching " + query + " without an API key.", true);
                    }
                    return new Outcome("Could not open player search. Add a YouTube API key in Settings for auto-play.", true);
                }

                DjLlmClient.DjPlan plan = DjLlmClient.planFromUtterance(
                        SecureSettingsStore.getLlmProvider(app),
                        SecureSettingsStore.getLlmApiKey(app),
                        SecureSettingsStore.getLlmBaseUrl(app),
                        SecureSettingsStore.getLlmModel(app),
                        query,
                        favs);
                String searchTerm = (plan != null && !plan.queries.isEmpty()) ? plan.queries.get(0) : query;
                String handle = (plan != null && !plan.artistHandle.isEmpty()) ? plan.artistHandle : "";
                if (handle.isEmpty() && searchTerm.startsWith("@")) {
                    int sp = searchTerm.indexOf(' ');
                    handle = sp > 0 ? searchTerm.substring(0, sp) : searchTerm;
                }
                String channelId = handle.isEmpty() ? null : YouTubeApiClient.resolveChannelId(ytKey, handle);

                List<YouTubeApiClient.SearchResult> results = YouTubeApiClient.searchMusicVideos(
                        ytKey, searchTerm, channelId, YouTubeApiClient.DEFAULT_MAX_RESULTS);
                if (results.isEmpty()) {
                    return new Outcome("Could not find a matching track for " + query, true);
                }
                List<DjQueue.Item> queueItems = new ArrayList<>();
                for (YouTubeApiClient.SearchResult r : results) {
                    queueItems.add(r.toQueueItem());
                }
                DjQueue.shared().replaceWithFiltered(queueItems);
                DjQueue.Item first = DjQueue.shared().next();
                if (first == null) {
                    YouTubeApiClient.SearchResult rawFirst = results.get(0);
                    first = rawFirst.toQueueItem();
                    DjQueue.shared().markPlayed(first);
                }
                LocalTasteStore.recordPlay(app, searchTerm);
                LyricsTracker.setActiveVideoId(first.videoId);
                PlaybackRouter.playUrl(app, first.watchUrl, first.title, overlayCallback(app));
                String reply = (plan != null && !plan.spokenIntro.isEmpty())
                        ? plan.spokenIntro
                        : ("Playing " + first.title);
                return new Outcome(reply, true);
            }
            default:
                return new Outcome("Try asking to play a song, skip, or open lyrics.", true);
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

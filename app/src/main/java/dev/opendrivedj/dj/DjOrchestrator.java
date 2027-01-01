package dev.opendrivedj.dj;

import android.content.Context;

import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.overlay.LyricsTracker;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.List;

/**
 * Coordinates voice intent parsing, optional BYOK LLM query refinement,
 * YouTube search, playback routing, and karaoke overlay updates.
 */
public final class DjOrchestrator {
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
            case NEXT:
                PlaybackRouter.skipIfPlaying(app, true);
                return new Outcome("Skipping to the next track.", true);
            case PREV:
                PlaybackRouter.skipIfPlaying(app, false);
                return new Outcome("Going back.", true);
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
                String ytKey = SecureSettingsStore.getYouTubeApiKey(app);
                if (ytKey.isEmpty()) {
                    return new Outcome("Add a YouTube API key in OpenDriveDJ Settings to search and play music.", true);
                }
                String query = intent.query.isEmpty() ? utterance : intent.query;
                List<String> favs = LocalTasteStore.topFavorites(app, 5);
                String refined = DjLlmClient.refineSearchQuery(
                        SecureSettingsStore.getLlmProvider(app),
                        SecureSettingsStore.getLlmApiKey(app),
                        SecureSettingsStore.getLlmBaseUrl(app),
                        SecureSettingsStore.getLlmModel(app),
                        query,
                        favs);
                String searchTerm = (refined != null && !refined.isEmpty()) ? refined : query;
                String channelId = null;
                if (searchTerm.startsWith("@")) {
                    int sp = searchTerm.indexOf(' ');
                    String handle = sp > 0 ? searchTerm.substring(0, sp) : searchTerm;
                    channelId = YouTubeApiClient.resolveChannelId(ytKey, handle);
                }
                YouTubeApiClient.SearchResult res = YouTubeApiClient.searchTopMusicVideo(ytKey, searchTerm, channelId);
                if (res == null) {
                    return new Outcome("Could not find a matching track for " + query, true);
                }
                LocalTasteStore.recordPlay(app, searchTerm);
                LyricsTracker.setActiveVideoId(res.videoId);
                PlaybackRouter.playUrl(app, res.watchUrl, res.title, new PlaybackRouter.Callback() {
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
                });
                return new Outcome("Playing " + res.title, true);
            }
            default:
                return new Outcome("Try asking to play a song, skip, or open lyrics.", true);
        }
    }
}

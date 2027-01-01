package dev.opendrivedj.overlay;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import dev.opendrivedj.auto.AutoDjMediaService;
import dev.opendrivedj.lyrics.AaLyricFormatter;
import dev.opendrivedj.lyrics.DescriptionChapterParser;
import dev.opendrivedj.lyrics.LrclibFetcher;
import dev.opendrivedj.lyrics.LrclibLyrics;
import dev.opendrivedj.lyrics.YouTubeMetaEnricher;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Independent lyrics tracking controller decoupled from overlay UI views.
 * Keeps running for Android Auto subtitle mirroring even when the phone overlay is OFF.
 * Wires {@link YouTubeMetaEnricher#enrich} and {@link DescriptionChapterParser#chapterAt}
 * using the tracked {@link ActiveTrackContext#videoId}.
 */
public final class LyricsTracker {
    public interface UiListener {
        void onStatus(String displayTitle, String statusText, String chapterBadge);
        void onLyrics(String prev, String current, String next, String badge);
        void onAutoHideRequested();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final long TICK_MS = 200L;
    private static final long AUTO_HIDE_PAUSED_MS = 25_000L;

    private static Context appCtx;
    private static UiListener uiListener;
    private static boolean running = false;

    private static String activeTrackKey = "";
    private static String activeVideoId = "";
    private static String enrichedVideoId = "";
    private static boolean enriching = false;
    private static YouTubeMetaEnricher.VideoMeta activeMeta = null;

    private static String overrideTitle = "";
    private static String overrideArtist = "";
    private static String displayTitle = "OpenDriveDJ";
    private static String activeBadge = "";
    private static LrclibLyrics.Track activeTrack = null;
    private static boolean fetching = false;
    private static long offsetMs = 0L;
    private static long pausedSinceMs = 0L;
    private static long demoStartMs = 0L;
    private static String lastPublishedAaLine = "";
    private static long lastPublishedAaMs = 0L;

    private LyricsTracker() {
    }

    public static void setUiListener(UiListener listener) {
        uiListener = listener;
        if (listener != null) {
            emitStatus();
        }
    }

    public static void start(Context ctx, String hintTitle, String hintArtist) {
        start(ctx, hintTitle, hintArtist, "");
    }

    public static void start(Context ctx, String hintTitle, String hintArtist, String videoId) {
        final Context app = ctx.getApplicationContext();
        MAIN.post(() -> {
            appCtx = app;
            if (hintTitle != null && !hintTitle.trim().isEmpty()) {
                overrideTitle = hintTitle.trim();
                overrideArtist = hintArtist == null ? "" : hintArtist.trim();
            }
            if (videoId != null && !videoId.trim().isEmpty()) {
                activeVideoId = videoId.trim();
            }
            pausedSinceMs = 0L;
            demoStartMs = SystemClock.elapsedRealtime();
            running = true;
            MAIN.removeCallbacks(TICK);
            MAIN.post(TICK);
        });
    }

    public static void stop() {
        MAIN.post(() -> {
            running = false;
            MAIN.removeCallbacks(TICK);
            activeTrackKey = "";
            activeTrack = null;
            activeMeta = null;
            enrichedVideoId = "";
            fetching = false;
            enriching = false;
            pausedSinceMs = 0L;
            lastPublishedAaLine = "";
            activeBadge = "";
        });
    }

    public static void setActiveVideoId(String videoId) {
        MAIN.post(() -> {
            String vid = videoId == null ? "" : videoId.trim();
            if (!vid.equals(activeVideoId)) {
                activeVideoId = vid;
                activeMeta = null;
                enrichedVideoId = "";
                activeTrackKey = "";
            }
        });
    }

    public static void addOffset(long deltaMs) {
        MAIN.post(() -> {
            offsetMs += deltaMs;
            emitStatus();
        });
    }

    public static void refresh() {
        MAIN.post(() -> {
            LrclibLyrics.clearCache();
            activeTrackKey = "";
            activeTrack = null;
            emitStatus();
        });
    }

    private static void emitStatus() {
        String syncTag = activeTrack == null
                ? (fetching ? "Searching lyrics..." : "Lyrics unavailable")
                : (activeTrack.synced ? "Synced (LRCLIB)" : "Plain lyrics");
        String offTag = offsetMs == 0L ? "" : String.format(" · offset %+.1fs", offsetMs / 1000.0);
        String badge = activeBadge == null ? "" : activeBadge;
        UiListener l = uiListener;
        if (l != null) {
            l.onStatus(displayTitle, syncTag + offTag, badge);
        }
    }

    private static String computeChapterBadge(List<DescriptionChapterParser.Chapter> chapters,
                                              DescriptionChapterParser.Chapter active) {
        if (chapters == null || chapters.isEmpty() || active == null) {
            return "";
        }
        int idx = chapters.indexOf(active);
        if (idx < 0) return "";
        return "[" + (idx + 1) + "/" + chapters.size() + "]";
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            if (!running || appCtx == null) {
                return;
            }
            PlayerTarget target = SecureSettingsStore.getPlayerTarget(appCtx);
            ActiveTrackContext ctx = MediaSessionInspector.inspect(appCtx, target);
            String title = ctx == null ? "" : ctx.title;
            String artist = ctx == null ? "" : ctx.artist;
            long durationMs = ctx == null ? 0L : ctx.durationMs;
            long posMs = ctx == null ? 0L : ctx.positionMs;
            boolean playing = ctx != null && ctx.playing;
            String vid = (ctx != null && !ctx.videoId.isEmpty()) ? ctx.videoId : activeVideoId;
            if (vid.isEmpty()) {
                vid = PlaybackRouter.getLastLaunchedVideoId();
            }

            if (title.isEmpty() && !overrideTitle.isEmpty()) {
                title = overrideTitle;
                artist = overrideArtist;
                posMs = SystemClock.elapsedRealtime() - demoStartMs;
                playing = true;
            }

            if (!playing) {
                if (pausedSinceMs == 0L) {
                    pausedSinceMs = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - pausedSinceMs > AUTO_HIDE_PAUSED_MS) {
                    UiListener l = uiListener;
                    if (l != null) {
                        l.onAutoHideRequested();
                    }
                    // Keep AA tracker idle-polling slowly if mirroring is enabled.
                    if (SecureSettingsStore.isAaLyricMirrorEnabled(appCtx)) {
                        MAIN.postDelayed(this, 1000L);
                    } else {
                        running = false;
                    }
                    return;
                }
            } else {
                pausedSinceMs = 0L;
            }

            // Dead-code wiring: enrich videoId metadata once for chapters (1 quota unit, cached).
            String ytKey = SecureSettingsStore.getYouTubeApiKey(appCtx);
            if (!ytKey.isEmpty() && !vid.isEmpty() && !vid.equals(enrichedVideoId) && !enriching) {
                enriching = true;
                final String fVid = vid;
                final String fKey = ytKey;
                EXEC.execute(() -> {
                    YouTubeMetaEnricher.VideoMeta meta = YouTubeMetaEnricher.enrich(fKey, fVid);
                    MAIN.post(() -> {
                        enriching = false;
                        enrichedVideoId = fVid;
                        if (meta != null) {
                            activeMeta = meta;
                        }
                    });
                });
            }

            // Resolve active chapter from description when available.
            String chapterBadge = "";
            if (activeMeta != null && !activeMeta.chapters.isEmpty()) {
                DescriptionChapterParser.Chapter ch =
                        DescriptionChapterParser.chapterAt(activeMeta.chapters, posMs);
                if (ch != null && !ch.label.isEmpty()) {
                    title = ch.label;
                    chapterBadge = computeChapterBadge(activeMeta.chapters, ch);
                }
            }
            activeBadge = chapterBadge;

            String trackKey = title + "|" + artist + "|" + vid;
            if (!title.isEmpty() && !trackKey.equals(activeTrackKey) && !fetching) {
                activeTrackKey = trackKey;
                activeTrack = null;
                offsetMs = 0L;
                String[] norm = LrclibLyrics.normalizeTrack(title, artist);
                displayTitle = norm[1].isEmpty() ? norm[0] : (norm[1] + " - " + norm[0]);
                fetching = true;
                emitStatus();
                UiListener l = uiListener;
                if (l != null) {
                    l.onLyrics("", "♪ Loading lyrics...", "", activeBadge);
                }
                final String fTitle = title;
                final String fArtist = artist;
                final long fDur = durationMs;
                final String fKey = trackKey;
                EXEC.execute(() -> {
                    LrclibLyrics.Track fetched = LrclibFetcher.fetch(fTitle, fArtist, fDur);
                    MAIN.post(() -> {
                        if (!fKey.equals(activeTrackKey)) return;
                        fetching = false;
                        activeTrack = fetched;
                        if (fetched != null && fetched.title != null && !fetched.title.isEmpty()) {
                            displayTitle = fetched.artist == null || fetched.artist.isEmpty()
                                    ? fetched.title
                                    : (fetched.artist + " - " + fetched.title);
                        }
                        emitStatus();
                        UiListener l2 = uiListener;
                        if (fetched == null && l2 != null) {
                            l2.onLyrics("", "♪ " + displayTitle, "Synced lyrics not found", activeBadge);
                        }
                    });
                });
            }

            if (activeTrack != null && !activeTrack.lines.isEmpty()) {
                LrclibLyrics.Window w = LrclibLyrics.windowAt(activeTrack.lines, posMs + offsetMs);
                UiListener l = uiListener;
                if (l != null) {
                    l.onLyrics(w.prev, w.current, w.next, activeBadge);
                }
                long nowMs = SystemClock.elapsedRealtime();
                if (SecureSettingsStore.isAaLyricMirrorEnabled(appCtx)
                        && !w.current.isEmpty()
                        && !w.current.equals(lastPublishedAaLine)
                        && nowMs - lastPublishedAaMs >= 2500L) {
                    lastPublishedAaLine = w.current;
                    lastPublishedAaMs = nowMs;
                    String formatted = AaLyricFormatter.formatLine(w.current);
                    AutoDjMediaService.updateIdleLyricSubtitle(displayTitle, formatted);
                }
            }

            MAIN.postDelayed(this, TICK_MS);
        }
    };
}

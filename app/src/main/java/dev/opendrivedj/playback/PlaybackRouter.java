package dev.opendrivedj.playback;

import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Browser;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import dev.opendrivedj.R;
import dev.opendrivedj.assist.BrowserUnmuteHook;
import dev.opendrivedj.dj.DjQueue;
import dev.opendrivedj.dj.YouTubeZeroKeyResolver;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.overlay.LyricsTracker;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Routes DJ playback commands (play/pause/resume/next/prev) to the configured {@link PlayerTarget}.
 * Supports Zero-Key search intents, {@link DjQueue} next-track fallback (for Brave),
 * and {@code relaunchLast} recovery.
 */
public final class PlaybackRouter {
    private static final String TAG = "OpenDriveDJ";
    private static final Pattern WATCH_URL = Pattern.compile(
            "^https://www\\.youtube\\.com/watch\\?v=([A-Za-z0-9_-]{11})(?:&list=RD[A-Za-z0-9_-]{11})?(?:&autoplay=1)?$");
    private static final ExecutorService RADIO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpenDriveDJ-RadioMix");
        t.setDaemon(true);
        return t;
    });
    private static Handler mainHandler;
    private static int generation;
    private static volatile int radioPrefetchGeneration;
    private static volatile String lastLaunchedVideoId = "";
    private static volatile String lastLaunchedUrl = "";
    private static volatile String lastLaunchedTitle = "";

    private static synchronized Handler main() {
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        return mainHandler;
    }

    public interface Callback {
        void onLog(String message);
        void onPlaybackConfirmed(ActiveTrackContext track);
    }

    private PlaybackRouter() {
    }

    public static boolean isAllowedWatchUrl(String url) {
        return url != null && WATCH_URL.matcher(url).matches();
    }

    public static String extractVideoId(String url) {
        if (url == null) return "";
        Matcher m = WATCH_URL.matcher(url);
        return m.matches() ? m.group(1) : "";
    }

    public static String getLastLaunchedVideoId() {
        return lastLaunchedVideoId;
    }

    public static String buildZeroKeySearchUrl(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "";
        try {
            return "https://www.youtube.com/results?search_query="
                    + URLEncoder.encode(q, StandardCharsets.UTF_8.name());
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Zero-Key onboarding fallback: launches target player search intent without requiring an API key. */
    public static boolean playSearchIntent(Context ctx, String query) {
        if (ctx == null || query == null || query.trim().isEmpty()) {
            return false;
        }
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        String q = query.trim();

        // Try native MEDIA_PLAY_FROM_SEARCH for dedicated music apps first.
        if (target == PlayerTarget.YOUTUBE_MUSIC || target == PlayerTarget.SPOTIFY) {
            try {
                Intent mediaSearch = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
                mediaSearch.putExtra(SearchManager.QUERY, q);
                mediaSearch.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
                mediaSearch.setPackage(target.packageName);
                mediaSearch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(mediaSearch);
                return true;
            } catch (RuntimeException ignored) {
                // Fall through to YouTube search URL
            }
        }

        String url = buildZeroKeySearchUrl(q);
        if (url.isEmpty()) {
            return false;
        }
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            if (target != PlayerTarget.ANY_ACTIVE && !target.packageName.isEmpty()) {
                view.setPackage(target.packageName);
            }
            view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(view);
            return true;
        } catch (RuntimeException ignored) {
            try {
                Intent fallback = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(fallback);
                return true;
            } catch (RuntimeException e2) {
                return false;
            }
        }
    }

    /** Relaunches the last played watch URL when a player fails to respond to transport skip/play. */
    public static boolean relaunchLast(Context ctx, Callback cb) {
        if (lastLaunchedUrl.isEmpty() || !isAllowedWatchUrl(lastLaunchedUrl)) {
            return false;
        }
        playUrl(ctx, lastLaunchedUrl, lastLaunchedTitle, cb);
        return true;
    }

    public static boolean playUrl(Context ctx, String url, String title, Callback cb) {
        if (!isAllowedWatchUrl(url)) {
            Log.w(TAG, "playUrl skipped unsupported url pkg=" + (ctx == null ? "?" : ctx.getPackageName()));
            if (cb != null) cb.onLog("Skipped unsupported URL");
            return false;
        }
        String videoId = extractVideoId(url);
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        ActiveTrackContext before = MediaSessionInspector.inspect(app, target);
        String beforeTitle = before == null ? "" : before.title;

        lastLaunchedVideoId = videoId;
        lastLaunchedUrl = url;
        lastLaunchedTitle = title == null ? "" : title;
        if (!videoId.isEmpty()) {
            LyricsTracker.setActiveVideoId(videoId, beforeTitle);
        }

        int gen = ++generation;

        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        if (target != PlayerTarget.ANY_ACTIVE && !target.packageName.isEmpty()) {
            i.setPackage(target.packageName);
        }
        if (target == PlayerTarget.BRAVE) {
            i.putExtra(Browser.EXTRA_APPLICATION_ID, app.getPackageName());
            if (LyricsOverlayManager.isFullscreenShowing()) {
                Log.i(TAG, "playUrl hiding fullscreen overlay for Brave unmute pkg=" + app.getPackageName());
                LyricsOverlayManager.hideForLaunch(app);
            }
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(i);
            Log.i(TAG, "playUrl launched pkg=" + app.getPackageName()
                    + " target=" + target.packageName
                    + " videoId=" + videoId
                    + " queueRemaining=" + DjQueue.shared().size());
            if (cb != null) cb.onLog("Launched " + (title == null ? url : title));
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "playUrl target missing pkg=" + app.getPackageName() + " target=" + target.packageName);
            if (cb != null) cb.onLog("Target player not installed: " + target.displayName);
            return false;
        } catch (RuntimeException e) {
            Log.e(TAG, "playUrl failed pkg=" + app.getPackageName()
                    + " videoId=" + videoId
                    + " err=" + e.getClass().getSimpleName() + ": " + e.getMessage());
            if (cb != null) {
                cb.onLog("Launch failed: " + e.getClass().getSimpleName());
            } else {
                Toast.makeText(app, "Launch failed: " + e.getClass().getSimpleName(), Toast.LENGTH_SHORT).show();
            }
            return false;
        }

        if (target == PlayerTarget.BRAVE && BrowserUnmuteHook.isAvailable()) {
            BrowserUnmuteHook.arm(12_000L);
        }
        if (target != PlayerTarget.YOUTUBE_MUSIC
                && target != PlayerTarget.SPOTIFY
                && !videoId.isEmpty()
                && DjQueue.shared().size() <= 1) {
            prefetchRadioMixAsync(app.getPackageName(), videoId);
        }
        pollPlayback(app, target, gen, beforeTitle, videoId, 0, false, cb);
        return true;
    }

    private static void prefetchRadioMixAsync(String pkg, String videoId) {
        final int prefetchGen = ++radioPrefetchGeneration;
        RADIO_EXECUTOR.execute(() -> {
            List<DjQueue.Item> mix = YouTubeZeroKeyResolver.resolveRadioMixItems(
                    videoId, DjQueue.DEFAULT_MAX_UPCOMING + 5);
            if (prefetchGen != radioPrefetchGeneration || !videoId.equals(lastLaunchedVideoId)) {
                return;
            }
            if (DjQueue.shared().size() > 1) {
                return;
            }
            int added = DjQueue.shared().enqueueRadioMix(mix, videoId);
            Log.i(TAG, "radioMix prefetched pkg=" + pkg
                    + " seed=" + videoId
                    + " fetched=" + mix.size()
                    + " added=" + added
                    + " queueSize=" + DjQueue.shared().size());
        });
    }

    public static void setPlaying(Context ctx, boolean play) {
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        int gen = ++generation;
        main().postDelayed(() -> sendChecked(app, target, play, gen, 0), 800L);
    }

    public static void togglePlayPause(Context ctx) {
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        ActiveTrackContext cur = MediaSessionInspector.inspect(app, target);
        boolean isPlaying = cur != null && cur.playing;
        setPlaying(app, !isPlaying);
    }

    /**
     * Attempts native MediaSession skip first; when unsupported (e.g. Brave browser):
     * - {@code forward=true}: falls back to {@link DjQueue#next()}; returns {@code false}
     *   when the queue is exhausted so the caller can trigger voice DJ fallback
     *   ({@link #relaunchLast} is reserved strictly for playback-failure recovery).
     * - {@code forward=false}: prefers {@link DjQueue#previous()} at {@code <= 3s},
     *   or seeks to {@code 0L} when {@code > 3s}.
     */
    public static boolean skipOrQueueFallback(Context ctx, boolean forward, Callback cb) {
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        MediaController c = MediaSessionInspector.pickController(app, target);
        ActiveTrackContext trackCtx = MediaSessionInspector.toContext(c);
        boolean isPlaying = trackCtx != null && trackCtx.playing;
        long actions = trackCtx == null ? 0L : trackCtx.actions;
        boolean hasSkipNext = (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0;
        boolean hasSkipPrev = (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0;
        long posMs = trackCtx == null ? 0L : Math.max(0L, trackCtx.positionMs);

        boolean isBrave = target == PlayerTarget.BRAVE
                || (trackCtx != null && "com.brave.browser".equals(trackCtx.packageName));
        String beforeTitle = trackCtx == null ? "" : trackCtx.title;
        boolean hasQueueNext = DjQueue.shared().hasNext();
        int queueSize = DjQueue.shared().size();
        boolean hasNativeNextFallback = c != null && (isPlaying || hasSkipNext);
        PlaybackSkipPolicy.Action decision = PlaybackSkipPolicy.resolve(
                isPlaying,
                hasSkipNext,
                hasSkipPrev,
                posMs,
                forward,
                hasQueueNext,
                DjQueue.shared().historySize() > 0,
                hasNativeNextFallback,
                isBrave);
        Log.i(TAG, "skipOrQueueFallback pkg=" + app.getPackageName()
                + " forward=" + forward
                + " decision=" + decision
                + " isBrave=" + isBrave
                + " hasSkipNext=" + hasSkipNext
                + " hasQueueNext=" + hasQueueNext
                + " queueSize=" + queueSize);

        try {
            switch (decision) {
                case NATIVE_NEXT:
                    if (isBrave && !hasSkipNext && !hasQueueNext) {
                        String seedId = (trackCtx != null
                                && trackCtx.videoId != null
                                && trackCtx.videoId.length() == 11)
                                ? trackCtx.videoId
                                : lastLaunchedVideoId;
                        if (!seedId.isEmpty()) {
                            Log.i(TAG, "skipOrQueueFallback on-demand radioMix pkg=" + app.getPackageName()
                                    + " seed=" + seedId);
                            fetchMixAndPlayNextAsync(app, seedId, cb);
                            return true;
                        }
                    }
                    if (c != null) {
                        c.getTransportControls().skipToNext();
                        if (isBrave && !hasSkipNext && !beforeTitle.isEmpty()) {
                            main().postDelayed(() -> {
                                ActiveTrackContext after = MediaSessionInspector.inspect(app, target);
                                if (after != null && beforeTitle.equals(after.title)) {
                                    Log.w(TAG, "skipToNext ignored by Brave pkg=" + app.getPackageName()
                                            + " queueSize=" + DjQueue.shared().size());
                                    Toast.makeText(app, R.string.dj_reply_no_next, Toast.LENGTH_SHORT).show();
                                    if (cb != null) cb.onLog("No next track in queue (Brave ignored skipToNext)");
                                }
                            }, 1500L);
                        }
                        return true;
                    }
                    return false;
                case NATIVE_PREV:
                    if (c != null) {
                        c.getTransportControls().skipToPrevious();
                        return true;
                    }
                    return false;
                case QUEUE_NEXT: {
                    DjQueue.Item nextItem = DjQueue.shared().next();
                    if (nextItem != null) {
                        return playUrl(app, nextItem.watchUrl, nextItem.title, cb);
                    }
                    return false;
                }
                case QUEUE_PREV: {
                    DjQueue.Item prevItem = DjQueue.shared().previous();
                    if (prevItem != null) {
                        return playUrl(app, prevItem.watchUrl, prevItem.title, cb);
                    }
                    return false;
                }
                case SEEK_TO_ZERO:
                    if (c != null) {
                        c.getTransportControls().seekTo(0L);
                        return true;
                    }
                    return false;
                case NONE:
                default:
                    return false;
            }
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean skipIfPlaying(Context ctx, boolean forward) {
        return skipOrQueueFallback(ctx, forward, null);
    }

    private static void fetchMixAndPlayNextAsync(Context app, String seedId, Callback cb) {
        final int prefetchGen = ++radioPrefetchGeneration;
        RADIO_EXECUTOR.execute(() -> {
            List<DjQueue.Item> mix = YouTubeZeroKeyResolver.resolveRadioMixItems(
                    seedId, DjQueue.DEFAULT_MAX_UPCOMING + 5);
            int added = DjQueue.shared().enqueueRadioMix(mix, seedId);
            DjQueue.Item nextItem = DjQueue.shared().next();
            Log.i(TAG, "radioMix on-demand pkg=" + app.getPackageName()
                    + " seed=" + seedId
                    + " fetched=" + mix.size()
                    + " added=" + added
                    + " hasNext=" + (nextItem != null));
            main().post(() -> {
                if (nextItem != null && prefetchGen == radioPrefetchGeneration) {
                    playUrl(app, nextItem.watchUrl, nextItem.title, cb);
                } else {
                    Toast.makeText(app, R.string.dj_reply_no_next, Toast.LENGTH_SHORT).show();
                    if (cb != null) cb.onLog("No next track available from YouTube Mix");
                }
            });
        });
    }

    private static void sendChecked(Context app, PlayerTarget target, boolean play, int gen, int attempt) {
        if (gen != generation) return;
        MediaController c = MediaSessionInspector.pickController(app, target);
        if (c == null) return;
        PlaybackState st = c.getPlaybackState();
        boolean isPlaying = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        if (isPlaying == play || attempt >= 4) return;
        try {
            if (play) {
                c.getTransportControls().play();
            } else {
                c.getTransportControls().pause();
            }
        } catch (RuntimeException ignored) {
            return;
        }
        main().postDelayed(() -> sendChecked(app, target, play, gen, attempt + 1), 1000L);
    }

    private static void pollPlayback(
            Context app,
            PlayerTarget target,
            int gen,
            String beforeTitle,
            String videoId,
            int attempt,
            boolean sentPlay,
            Callback cb) {
        main().postDelayed(() -> {
            if (gen != generation) return;
            ActiveTrackContext cur = MediaSessionInspector.inspect(app, target);
            boolean loaded = cur != null && cur.hasTitle() && !cur.title.equals(beforeTitle);
            if (loaded && cur.playing) {
                if (target == PlayerTarget.BRAVE && BrowserUnmuteHook.isAvailable()) {
                    BrowserUnmuteHook.arm(6_000L);
                }
                if (cb != null) cb.onPlaybackConfirmed(cur.withVideoId(videoId));
                return;
            }
            boolean sent = sentPlay;
            if (loaded && !sentPlay) {
                sendChecked(app, target, true, gen, 0);
                if (target == PlayerTarget.BRAVE && BrowserUnmuteHook.isAvailable()) {
                    BrowserUnmuteHook.arm(8_000L);
                }
                sent = true;
            }
            if (attempt + 1 < 10) {
                pollPlayback(app, target, gen, beforeTitle, videoId, attempt + 1, sent, cb);
            }
        }, 2000L);
    }
}

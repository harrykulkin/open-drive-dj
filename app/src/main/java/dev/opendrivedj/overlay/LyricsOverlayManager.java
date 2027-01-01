package dev.opendrivedj.overlay;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import dev.opendrivedj.auto.AutoDjMediaService;
import dev.opendrivedj.lyrics.AaLyricFormatter;
import dev.opendrivedj.lyrics.LrclibFetcher;
import dev.opendrivedj.lyrics.LrclibLyrics;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages switching between {@link FullscreenKaraokeView} and {@link MiniFloatingLyricBar}.
 * Strictly ephemeral in-memory lyrics (never saved to disk).
 */
public final class LyricsOverlayManager {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final long TICK_MS = 200L;
    private static final long AUTO_HIDE_PAUSED_MS = 25_000L;

    private static Context appCtx;
    private static WindowManager wm;
    private static View rootView;
    private static FullscreenKaraokeView fullView;
    private static MiniFloatingLyricBar miniView;
    private static SecureSettingsStore.OverlayMode currentMode = SecureSettingsStore.OverlayMode.OFF;

    private static boolean showing = false;
    private static String activeTrackKey = "";
    private static String overrideTitle = "";
    private static String overrideArtist = "";
    private static String displayTitle = "OpenDriveDJ";
    private static LrclibLyrics.Track activeTrack = null;
    private static boolean fetching = false;
    private static long offsetMs = 0L;
    private static long pausedSinceMs = 0L;
    private static long demoStartMs = 0L;
    private static String lastPublishedAaLine = "";
    private static long lastPublishedAaMs = 0L;

    private LyricsOverlayManager() {
    }

    public static boolean isShowing() {
        return showing;
    }

    public static void show(Context ctx, String hintTitle, String hintArtist) {
        SecureSettingsStore.OverlayMode mode = SecureSettingsStore.getOverlayMode(ctx);
        if (mode == SecureSettingsStore.OverlayMode.OFF) {
            mode = SecureSettingsStore.OverlayMode.FULLSCREEN;
        }
        show(ctx, mode, hintTitle, hintArtist);
    }

    public static void show(
            Context ctx,
            SecureSettingsStore.OverlayMode mode,
            String hintTitle,
            String hintArtist) {
        final Context app = ctx.getApplicationContext();
        MAIN.post(() -> {
            if (!Settings.canDrawOverlays(app)) {
                return;
            }
            appCtx = app;
            overrideTitle = hintTitle == null ? "" : hintTitle.trim();
            overrideArtist = hintArtist == null ? "" : hintArtist.trim();
            pausedSinceMs = 0L;
            demoStartMs = SystemClock.elapsedRealtime();
            if (showing && currentMode != mode) {
                detachView();
            }
            currentMode = mode;
            if (!showing) {
                attachView(app, mode);
            }
            MAIN.removeCallbacks(TICK);
            MAIN.post(TICK);
        });
    }

    public static void hide(Context ctx) {
        MAIN.post(() -> {
            MAIN.removeCallbacks(TICK);
            detachView();
            activeTrackKey = "";
            activeTrack = null;
            fetching = false;
            pausedSinceMs = 0L;
            lastPublishedAaLine = "";
        });
    }

    private static void detachView() {
        if (wm != null && rootView != null) {
            try {
                wm.removeView(rootView);
            } catch (RuntimeException ignored) {
                // already removed
            }
        }
        rootView = null;
        fullView = null;
        miniView = null;
        showing = false;
    }

    private static void attachView(Context app, SecureSettingsStore.OverlayMode mode) {
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp;
        if (mode == SecureSettingsStore.OverlayMode.MINI) {
            miniView = new MiniFloatingLyricBar(app, new MiniFloatingLyricBar.Listener() {
                @Override
                public void onExpand() {
                    show(app, SecureSettingsStore.OverlayMode.FULLSCREEN, overrideTitle, overrideArtist);
                }

                @Override
                public void onClose() {
                    hide(app);
                }
            });
            rootView = miniView;
            lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM;
            lp.y = (int) (36 * app.getResources().getDisplayMetrics().density);
        } else {
            fullView = new FullscreenKaraokeView(app, new FullscreenKaraokeView.Listener() {
                @Override
                public void onOffsetDelta(long deltaMs) {
                    offsetMs += deltaMs;
                    updateStatus();
                }

                @Override
                public void onRefresh() {
                    LrclibLyrics.clearCache();
                    activeTrackKey = "";
                    activeTrack = null;
                }

                @Override
                public void onSwitchToMini() {
                    show(app, SecureSettingsStore.OverlayMode.MINI, overrideTitle, overrideArtist);
                }

                @Override
                public void onClose() {
                    hide(app);
                }
            });
            rootView = fullView;
            lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.OPAQUE);
            lp.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        }
        try {
            wm.addView(rootView, lp);
            showing = true;
        } catch (RuntimeException ignored) {
            showing = false;
        }
    }

    private static void updateStatus() {
        String syncTag = activeTrack == null
                ? (fetching ? "Searching lyrics..." : "Lyrics unavailable")
                : (activeTrack.synced ? "Synced (LRCLIB)" : "Plain lyrics");
        String offTag = offsetMs == 0L ? "" : String.format(" · offset %+.1fs", offsetMs / 1000.0);
        if (fullView != null) {
            fullView.setHeader(displayTitle, syncTag + offTag);
        }
        if (miniView != null) {
            miniView.setHeader(displayTitle);
        }
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            if (!showing || appCtx == null) {
                return;
            }
            PlayerTarget target = SecureSettingsStore.getPlayerTarget(appCtx);
            ActiveTrackContext ctx = MediaSessionInspector.inspect(appCtx, target);
            String title = ctx == null ? "" : ctx.title;
            String artist = ctx == null ? "" : ctx.artist;
            long durationMs = ctx == null ? 0L : ctx.durationMs;
            long posMs = ctx == null ? 0L : ctx.positionMs;
            boolean playing = ctx != null && ctx.playing;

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
                    hide(appCtx);
                    return;
                }
            } else {
                pausedSinceMs = 0L;
            }

            String trackKey = title + "|" + artist;
            if (!title.isEmpty() && !trackKey.equals(activeTrackKey) && !fetching) {
                activeTrackKey = trackKey;
                activeTrack = null;
                offsetMs = 0L;
                String[] norm = LrclibLyrics.normalizeTrack(title, artist);
                displayTitle = norm[1].isEmpty() ? norm[0] : (norm[1] + " - " + norm[0]);
                fetching = true;
                updateStatus();
                if (fullView != null) {
                    fullView.setLyrics("", "♪ Loading lyrics...", "");
                }
                if (miniView != null) {
                    miniView.setLyric("♪ Loading lyrics...");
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
                        updateStatus();
                        if (fetched == null && fullView != null) {
                            fullView.setLyrics("", "♪ " + displayTitle, "Synced lyrics not found");
                        }
                    });
                });
            }

            if (activeTrack != null && !activeTrack.lines.isEmpty()) {
                LrclibLyrics.Window w = LrclibLyrics.windowAt(activeTrack.lines, posMs + offsetMs);
                if (fullView != null) {
                    fullView.setLyrics(w.prev, w.current, w.next);
                }
                if (miniView != null) {
                    miniView.setLyric(w.current);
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

package dev.opendrivedj.overlay;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import dev.opendrivedj.settings.SecureSettingsStore;

/**
 * Manages switching between {@link FullscreenKaraokeView} and {@link MiniFloatingLyricBar}.
 * Delegates tracking, fetching, chapter resolution, and AA subtitle mirroring to {@link LyricsTracker}
 * so AA mirroring continues even when the overlay is hidden/OFF.
 */
public final class LyricsOverlayManager {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static WindowManager wm;
    private static View rootView;
    private static FullscreenKaraokeView fullView;
    private static MiniFloatingLyricBar miniView;
    private static SecureSettingsStore.OverlayMode currentMode = SecureSettingsStore.OverlayMode.OFF;

    private static boolean showing = false;
    private static String overrideTitle = "";
    private static String overrideArtist = "";

    private LyricsOverlayManager() {
    }

    public static boolean isShowing() {
        return showing;
    }

    public static void show(Context ctx, String hintTitle, String hintArtist) {
        show(ctx, hintTitle, hintArtist, "");
    }

    public static void show(Context ctx, String hintTitle, String hintArtist, String videoId) {
        SecureSettingsStore.OverlayMode mode = SecureSettingsStore.getOverlayMode(ctx);
        if (mode == SecureSettingsStore.OverlayMode.OFF) {
            mode = SecureSettingsStore.OverlayMode.FULLSCREEN;
        }
        show(ctx, mode, hintTitle, hintArtist, videoId);
    }

    public static void show(
            Context ctx,
            SecureSettingsStore.OverlayMode mode,
            String hintTitle,
            String hintArtist) {
        show(ctx, mode, hintTitle, hintArtist, "");
    }

    public static void show(
            Context ctx,
            SecureSettingsStore.OverlayMode mode,
            String hintTitle,
            String hintArtist,
            String videoId) {
        final Context app = ctx.getApplicationContext();
        MAIN.post(() -> {
            overrideTitle = hintTitle == null ? "" : hintTitle.trim();
            overrideArtist = hintArtist == null ? "" : hintArtist.trim();
            // Always keep tracker running for AA mirroring even if overlay permission is missing.
            LyricsTracker.setUiListener(UI_LISTENER);
            LyricsTracker.start(app, overrideTitle, overrideArtist, videoId);

            if (!Settings.canDrawOverlays(app)) {
                return;
            }
            if (showing && currentMode != mode) {
                detachView();
            }
            currentMode = mode;
            if (!showing) {
                attachView(app, mode);
            }
        });
    }

    public static void hide(Context ctx) {
        MAIN.post(() -> {
            detachView();
            LyricsTracker.setUiListener(null);
            if (!SecureSettingsStore.isAaLyricMirrorEnabled(ctx.getApplicationContext())) {
                LyricsTracker.stop();
            }
        });
    }

    private static final LyricsTracker.UiListener UI_LISTENER = new LyricsTracker.UiListener() {
        @Override
        public void onStatus(String displayTitle, String statusText, String chapterBadge) {
            String header = (chapterBadge == null || chapterBadge.isEmpty())
                    ? displayTitle
                    : (chapterBadge + " " + displayTitle);
            if (fullView != null) {
                fullView.setHeader(header, statusText);
            }
            if (miniView != null) {
                miniView.setHeader(header);
            }
        }

        @Override
        public void onLyrics(String prev, String current, String next, String badge) {
            if (fullView != null) {
                fullView.setLyrics(prev, current, next);
            }
            if (miniView != null) {
                miniView.setLyric(current);
            }
        }

        @Override
        public void onAutoHideRequested() {
            detachView();
        }
    };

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
                    LyricsTracker.addOffset(deltaMs);
                }

                @Override
                public void onRefresh() {
                    LyricsTracker.refresh();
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
}

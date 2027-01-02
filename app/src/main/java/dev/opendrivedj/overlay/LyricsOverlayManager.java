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
import android.widget.Toast;

import dev.opendrivedj.R;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.settings.SecureSettingsStore;

/**
 * Manages switching between {@link FullscreenKaraokeView} and {@link MiniFloatingLyricBar}.
 * Persists Mini bar vertical drag Y offset (default 152dp) and delegates tracking/mirroring
 * to {@link LyricsTracker} so AA mirroring continues even when the overlay is hidden/OFF.
 */
public final class LyricsOverlayManager {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static WindowManager wm;
    private static WindowManager.LayoutParams currentLp;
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

    public static boolean isFullscreenShowing() {
        return showing && currentMode == SecureSettingsStore.OverlayMode.FULLSCREEN;
    }

    /**
     * Detaches the fullscreen overlay immediately (when called on the main thread) so an external
     * browser launch (e.g. Brave) and its accessibility unmute tap are not obscured by the opaque
     * overlay window.
     */
    public static void hideForLaunch(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Runnable task = () -> {
            detachView();
            LyricsTracker.setUiListener(null);
            if (!SecureSettingsStore.isAaLyricMirrorEnabled(app)) {
                LyricsTracker.stop();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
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
            if (!Settings.canDrawOverlays(app)) {
                Toast.makeText(app, app.getString(R.string.toast_grant_overlay_first), Toast.LENGTH_SHORT).show();
                return;
            }
            overrideTitle = hintTitle == null ? "" : hintTitle.trim();
            overrideArtist = hintArtist == null ? "" : hintArtist.trim();
            if (showing && currentMode != mode) {
                detachView();
            }
            currentMode = mode;
            if (!showing) {
                attachView(app, mode);
            }
            LyricsTracker.setUiListener(UI_LISTENER);
            LyricsTracker.start(app, overrideTitle, overrideArtist, videoId);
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
            if (fullView != null) {
                String header = (chapterBadge == null || chapterBadge.isEmpty())
                        ? displayTitle
                        : (chapterBadge + " " + displayTitle);
                fullView.setHeader(header, statusText);
            }
            if (miniView != null) {
                miniView.setHeader(displayTitle);
                miniView.setBadge(chapterBadge);
            }
        }

        @Override
        public void onLyrics(String prev, String current, String next, String badge) {
            if (fullView != null) {
                fullView.setLyrics(prev, current, next);
            }
            if (miniView != null) {
                miniView.setLyrics(current, next);
                miniView.setBadge(badge);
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
        currentLp = null;
        showing = false;
    }

    private static void attachView(Context app, SecureSettingsStore.OverlayMode mode) {
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;
        float dp = app.getResources().getDisplayMetrics().density;
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp;
        if (mode == SecureSettingsStore.OverlayMode.MINI) {
            miniView = new MiniFloatingLyricBar(app, new MiniFloatingLyricBar.Listener() {
                @Override
                public void onPrev() {
                    if (!PlaybackRouter.skipOrQueueFallback(app, false, null)) {
                        Toast.makeText(app, R.string.dj_reply_no_prev, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onPlayPause() {
                    PlaybackRouter.togglePlayPause(app);
                }

                @Override
                public void onNext() {
                    if (!PlaybackRouter.skipOrQueueFallback(app, true, null)) {
                        Toast.makeText(app, R.string.dj_reply_no_next, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onExpand() {
                    show(app, SecureSettingsStore.OverlayMode.FULLSCREEN, overrideTitle, overrideArtist);
                }

                @Override
                public void onClose() {
                    hide(app);
                }

                @Override
                public void onDragDeltaY(int deltaPx) {
                    if (currentLp != null && wm != null && rootView != null) {
                        // Gravity.BOTTOM: dragging up (negative dy) increases bottom y offset.
                        int minPx = (int) (24 * dp);
                        int screenHeightPx = app.getResources().getDisplayMetrics().heightPixels;
                        int barHeightPx = rootView.getHeight() > 0 ? rootView.getHeight() : (int) (110 * dp);
                        int maxPx = Math.max(minPx, screenHeightPx - barHeightPx - (int) (48 * dp));
                        currentLp.y = Math.max(minPx, Math.min(maxPx, currentLp.y - deltaPx));
                        try {
                            wm.updateViewLayout(rootView, currentLp);
                        } catch (RuntimeException ignored) {
                            // ignore
                        }
                    }
                }

                @Override
                public void onDragEnd() {
                    if (currentLp != null) {
                        int yDp = Math.round(currentLp.y / dp);
                        SecureSettingsStore.setMiniBarOffsetYDp(app, yDp);
                    }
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
            lp.y = (int) (SecureSettingsStore.getMiniBarOffsetYDp(app) * dp);
        } else {
            fullView = new FullscreenKaraokeView(app, new FullscreenKaraokeView.Listener() {
                @Override
                public void onPrev() {
                    if (!PlaybackRouter.skipOrQueueFallback(app, false, null)) {
                        Toast.makeText(app, R.string.dj_reply_no_prev, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onPlayPause() {
                    PlaybackRouter.togglePlayPause(app);
                }

                @Override
                public void onNext() {
                    if (!PlaybackRouter.skipOrQueueFallback(app, true, null)) {
                        Toast.makeText(app, R.string.dj_reply_no_next, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onOffsetDelta(long deltaMs) {
                    LyricsTracker.addOffset(deltaMs);
                }

                @Override
                public void onLineTap(int relativeIndex) {
                    LyricsTracker.snapToRelativeLine(relativeIndex);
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
            currentLp = lp;
            wm.addView(rootView, lp);
            rootView.requestApplyInsets();
            showing = true;
        } catch (RuntimeException ignored) {
            currentLp = null;
            showing = false;
        }
    }
}

package dev.opendrivedj.playback;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import dev.opendrivedj.assist.BrowserUnmuteHook;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Routes DJ playback commands (play/pause/resume/next/prev) to the configured {@link PlayerTarget}.
 * Only HTTPS YouTube watch URLs with an 11-character video ID are ever launched.
 */
public final class PlaybackRouter {
    private static final Pattern WATCH_URL = Pattern.compile(
            "^https://www\\.youtube\\.com/watch\\?v=([A-Za-z0-9_-]{11})(?:&list=RD[A-Za-z0-9_-]{11})?(?:&autoplay=1)?$");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int generation;
    private static volatile String lastLaunchedVideoId = "";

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

    public static void playUrl(Context ctx, String url, String title, Callback cb) {
        if (!isAllowedWatchUrl(url)) {
            if (cb != null) cb.onLog("Skipped unsupported URL");
            return;
        }
        String videoId = extractVideoId(url);
        lastLaunchedVideoId = videoId;
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        ActiveTrackContext before = MediaSessionInspector.inspect(app, target);
        String beforeTitle = before == null ? "" : before.title;
        int gen = ++generation;

        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        if (target != PlayerTarget.ANY_ACTIVE && !target.packageName.isEmpty()) {
            i.setPackage(target.packageName);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(i);
            if (cb != null) cb.onLog("Launched " + (title == null ? url : title));
        } catch (ActivityNotFoundException e) {
            if (cb != null) cb.onLog("Target player not installed: " + target.displayName);
            return;
        } catch (RuntimeException e) {
            if (cb != null) cb.onLog("Launch failed: " + e.getClass().getSimpleName());
            return;
        }

        if (target == PlayerTarget.BRAVE && BrowserUnmuteHook.isAvailable()) {
            BrowserUnmuteHook.arm(12_000L);
        }
        pollPlayback(app, target, gen, beforeTitle, videoId, 0, false, cb);
    }

    public static void setPlaying(Context ctx, boolean play) {
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        int gen = ++generation;
        MAIN.postDelayed(() -> sendChecked(app, target, play, gen, 0), 800L);
    }

    public static boolean skipIfPlaying(Context ctx, boolean forward) {
        Context app = ctx.getApplicationContext();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        MediaController c = MediaSessionInspector.pickController(app, target);
        if (c == null) {
            return false;
        }
        PlaybackState st = c.getPlaybackState();
        if (st == null || st.getState() != PlaybackState.STATE_PLAYING) {
            return false;
        }
        long actions = st.getActions();
        try {
            if (forward && (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0) {
                c.getTransportControls().skipToNext();
                return true;
            }
            if (!forward && (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0) {
                c.getTransportControls().skipToPrevious();
                return true;
            }
            if (!forward) {
                c.getTransportControls().seekTo(0L);
                return true;
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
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
        MAIN.postDelayed(() -> sendChecked(app, target, play, gen, attempt + 1), 1000L);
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
        MAIN.postDelayed(() -> {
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

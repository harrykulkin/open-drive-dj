package dev.opendrivedj.playback;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.List;

/**
 * Reads active Android media sessions through {@link MediaSessionBridgeService}.
 */
public final class MediaSessionInspector {
    private MediaSessionInspector() {
    }

    public static List<MediaController> activeSessions(Context ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) {
                return null;
            }
            return msm.getActiveSessions(new ComponentName(ctx, MediaSessionBridgeService.class));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static MediaController pickController(Context ctx, PlayerTarget target) {
        List<MediaController> list = activeSessions(ctx);
        if (list == null || list.isEmpty()) {
            return null;
        }
        String selfPkg = ctx.getPackageName();
        if (target != null && target != PlayerTarget.ANY_ACTIVE) {
            for (MediaController c : list) {
                if (target.packageName.equals(c.getPackageName())) {
                    return c;
                }
            }
        }
        for (MediaController c : list) {
            PlaybackState st = c.getPlaybackState();
            if (!selfPkg.equals(c.getPackageName())
                    && st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                return c;
            }
        }
        return null;
    }

    public static ActiveTrackContext inspect(Context ctx, PlayerTarget target) {
        MediaController c = pickController(ctx, target);
        if (c == null) {
            return null;
        }
        return toContext(c);
    }

    public static ActiveTrackContext toContext(MediaController c) {
        if (c == null) {
            return null;
        }
        String title = "";
        String artist = "";
        long durationMs = 0L;
        MediaMetadata md = c.getMetadata();
        if (md != null) {
            CharSequence t = md.getText(MediaMetadata.METADATA_KEY_TITLE);
            CharSequence a = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            title = t == null ? "" : t.toString();
            artist = a == null ? "" : a.toString();
            durationMs = Math.max(0L, md.getLong(MediaMetadata.METADATA_KEY_DURATION));
        }
        long posMs = 0L;
        boolean playing = false;
        long actions = 0L;
        PlaybackState st = c.getPlaybackState();
        if (st != null) {
            playing = st.getState() == PlaybackState.STATE_PLAYING;
            actions = st.getActions();
            posMs = Math.max(0L, st.getPosition());
            if (playing && st.getLastPositionUpdateTime() > 0L) {
                long delta = SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime();
                float speed = st.getPlaybackSpeed() > 0f ? st.getPlaybackSpeed() : 1.0f;
                posMs += Math.round(delta * speed);
            }
        }
        return new ActiveTrackContext(c.getPackageName(), title, artist, durationMs, posMs, playing, actions);
    }
}

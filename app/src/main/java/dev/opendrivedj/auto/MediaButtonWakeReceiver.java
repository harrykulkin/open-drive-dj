package dev.opendrivedj.auto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.KeyEvent;

/**
 * Wakes {@link AutoDjMediaService} when a play/pause steering-wheel button is pressed while idle.
 */
public class MediaButtonWakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            return;
        }
        KeyEvent ev = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class)
                : intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (ev == null || ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() != 0) {
            return;
        }
        int k = ev.getKeyCode();
        if (k != KeyEvent.KEYCODE_MEDIA_PLAY && k != KeyEvent.KEYCODE_MEDIA_PAUSE
                && k != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && k != KeyEvent.KEYCODE_HEADSETHOOK) {
            return;
        }
        Intent i = new Intent(ctx, AutoDjMediaService.class);
        i.setAction(AutoDjMediaService.ACTION_START_VOICE);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (RuntimeException ignored) {
            // system background restriction
        }
    }
}

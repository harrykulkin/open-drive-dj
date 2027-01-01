package dev.opendrivedj.auto;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import dev.opendrivedj.R;
import dev.opendrivedj.settings.SettingsActivity;

/**
 * Lightweight translucent launcher trampoline invoked by the home-screen
 * {@code AskDjAlias} launcher icon and static {@code shortcuts.xml} shortcut.
 * Starts {@link AutoDjMediaService#ACTION_START_VOICE} while this activity is
 * in the foreground (satisfying Android 14+ microphone FGS launch rules), then finishes.
 */
public class VoiceDjLaunchActivity extends Activity {
    private static final long FINISH_DELAY_MS = 350L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable finishTask = this::finish;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.toast_mic_required_for_voice, Toast.LENGTH_SHORT).show();
            Intent settings = new Intent(this, SettingsActivity.class);
            settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(settings);
            finish();
            return;
        }

        Intent voice = new Intent(this, AutoDjMediaService.class);
        voice.setAction(AutoDjMediaService.ACTION_START_VOICE);
        try {
            startForegroundService(voice);
            Toast.makeText(this, R.string.aa_listening, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            Toast.makeText(this, R.string.aa_mic_required, Toast.LENGTH_SHORT).show();
        }
        main.postDelayed(finishTask, FINISH_DELAY_MS);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(finishTask);
        super.onDestroy();
    }
}

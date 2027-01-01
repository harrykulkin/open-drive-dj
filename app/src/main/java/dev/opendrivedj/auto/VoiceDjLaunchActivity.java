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
import dev.opendrivedj.dj.DjRemoteActionPlanner;
import dev.opendrivedj.dj.DjRemoteActivity;
import dev.opendrivedj.settings.SettingsActivity;

/**
 * Lightweight translucent launcher trampoline invoked by the home-screen
 * {@code AskDjAlias} launcher icon, static {@code shortcuts.xml} shortcut, or
 * {@code dev.opendrivedj.action.ASK_DJ}.
 * <p>
 * When a non-empty query is passed via {@code EXTRA_QUERY} or
 * {@code android.intent.extra.TEXT}, forwards directly to {@link DjRemoteActivity}.
 * Otherwise starts {@link AutoDjMediaService#ACTION_START_VOICE} while this activity is
 * in the foreground (satisfying Android 14+ microphone FGS launch rules), then finishes.
 */
public class VoiceDjLaunchActivity extends Activity {
    private static final long FINISH_DELAY_MS = 350L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable finishTask = this::finish;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent incoming = getIntent();
        String query = incoming == null
                ? ""
                : DjRemoteActionPlanner.extractQuery(
                        incoming.getStringExtra(DjRemoteActionPlanner.EXTRA_QUERY),
                        incoming.getStringExtra(Intent.EXTRA_TEXT));
        if (query.isEmpty() && incoming != null && incoming.getData() != null) {
            query = DjRemoteActionPlanner.extractQueryFromUri(incoming.getDataString());
        }
        if (!query.isEmpty()) {
            Intent remote = new Intent(this, DjRemoteActivity.class);
            remote.setAction(DjRemoteActionPlanner.ACTION_ASK_DJ);
            remote.putExtra(DjRemoteActionPlanner.EXTRA_QUERY, query);
            remote.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(remote);
            finish();
            return;
        }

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

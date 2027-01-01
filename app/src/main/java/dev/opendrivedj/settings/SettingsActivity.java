package dev.opendrivedj.settings;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import dev.opendrivedj.assist.BrowserUnmuteHook;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.playback.PlayerTarget;

/**
 * Zero-dependency native Android settings UI for OpenDriveDJ.
 * Allows configuring BYOK API keys (stored encrypted via AndroidKeyStore AES-256-GCM),
 * player target, overlay mode (Mini/Fullscreen), and Android Auto options.
 */
public class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(11, 15, 25));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = label("OpenDriveDJ Settings", 22, Color.WHITE);
        root.addView(title);
        root.addView(label("BYOK keys are encrypted locally with AndroidKeyStore AES-256-GCM.", 12, Color.rgb(148, 163, 184)));

        // Player target
        root.addView(section("Player Target"));
        Spinner playerSpinner = new Spinner(this);
        PlayerTarget[] targets = PlayerTarget.values();
        String[] targetNames = new String[targets.length];
        int selectedTarget = 0;
        PlayerTarget currentTarget = SecureSettingsStore.getPlayerTarget(this);
        for (int i = 0; i < targets.length; i++) {
            targetNames[i] = targets[i].displayName;
            if (targets[i] == currentTarget) selectedTarget = i;
        }
        playerSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, targetNames));
        playerSpinner.setSelection(selectedTarget);
        root.addView(playerSpinner);

        // Overlay mode
        root.addView(section("Lyrics Overlay Mode"));
        Spinner overlaySpinner = new Spinner(this);
        SecureSettingsStore.OverlayMode[] modes = SecureSettingsStore.OverlayMode.values();
        String[] modeNames = new String[modes.length];
        int selectedMode = 0;
        SecureSettingsStore.OverlayMode currentMode = SecureSettingsStore.getOverlayMode(this);
        for (int i = 0; i < modes.length; i++) {
            modeNames[i] = modes[i].name();
            if (modes[i] == currentMode) selectedMode = i;
        }
        overlaySpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, modeNames));
        overlaySpinner.setSelection(selectedMode);
        root.addView(overlaySpinner);

        // Android Auto options
        root.addView(section("Android Auto Options"));
        CheckBox cbMirror = checkbox("Mirror active lyric line to AA subtitle", SecureSettingsStore.isAaLyricMirrorEnabled(this));
        CheckBox cbAutoOverlay = checkbox("Auto-open lyrics overlay on playback", SecureSettingsStore.isAaAutoOverlayEnabled(this));
        CheckBox cbAnnounce = checkbox("Speak DJ reply via TTS", SecureSettingsStore.isAaAnnounceTrackEnabled(this));
        root.addView(cbMirror);
        root.addView(cbAutoOverlay);
        root.addView(cbAnnounce);

        // BYOK Keys
        root.addView(section("YouTube Data API v3 Key (BYOK)"));
        EditText ytKeyInput = secretInput("Optional YouTube API key", SecureSettingsStore.getYouTubeApiKey(this));
        root.addView(ytKeyInput);

        root.addView(section("LLM Provider (BYOK)"));
        Spinner llmSpinner = new Spinner(this);
        SecureSettingsStore.LlmProvider[] providers = SecureSettingsStore.LlmProvider.values();
        String[] providerNames = new String[providers.length];
        int selectedProvider = 0;
        SecureSettingsStore.LlmProvider currentProvider = SecureSettingsStore.getLlmProvider(this);
        for (int i = 0; i < providers.length; i++) {
            providerNames[i] = providers[i].name();
            if (providers[i] == currentProvider) selectedProvider = i;
        }
        llmSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, providerNames));
        llmSpinner.setSelection(selectedProvider);
        root.addView(llmSpinner);

        EditText llmKeyInput = secretInput("Optional LLM API key", SecureSettingsStore.getLlmApiKey(this));
        EditText llmBaseInput = plainInput("Base URL (OpenAI-compatible)", SecureSettingsStore.getLlmBaseUrl(this));
        EditText llmModelInput = plainInput("Model name", SecureSettingsStore.getLlmModel(this));
        root.addView(llmKeyInput);
        root.addView(llmBaseInput);
        root.addView(llmModelInput);

        // Actions
        Button saveBtn = button("Save Settings", v -> {
            SecureSettingsStore.setPlayerTarget(this, targets[playerSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setOverlayMode(this, modes[overlaySpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setAaLyricMirrorEnabled(this, cbMirror.isChecked());
            SecureSettingsStore.setAaAutoOverlayEnabled(this, cbAutoOverlay.isChecked());
            SecureSettingsStore.setAaAnnounceTrackEnabled(this, cbAnnounce.isChecked());
            SecureSettingsStore.setYouTubeApiKey(this, ytKeyInput.getText().toString());
            SecureSettingsStore.setLlmProvider(this, providers[llmSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setLlmApiKey(this, llmKeyInput.getText().toString());
            SecureSettingsStore.setLlmBaseUrl(this, llmBaseInput.getText().toString());
            SecureSettingsStore.setLlmModel(this, llmModelInput.getText().toString());
            Toast.makeText(this, "Saved (keys encrypted)", Toast.LENGTH_SHORT).show();
        });
        root.addView(saveBtn);

        root.addView(button("Grant Notification Access (Media Sessions)", v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));

        root.addView(button("Grant Overlay Permission", v ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())))));

        root.addView(button("Preview Lyrics Overlay", v ->
                LyricsOverlayManager.show(this, "Through the Night", "IU")));

        if (BrowserUnmuteHook.isFlavorSupported()) {
            root.addView(button("Configure Browser Unmute Assist", v ->
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        }

        setContentView(scroll);
    }

    private TextView label(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return tv;
    }

    private TextView section(String text) {
        TextView tv = label(text, 14, Color.rgb(124, 231, 255));
        tv.setPadding(0, (int) (14 * getResources().getDisplayMetrics().density), 0, 4);
        return tv;
    }

    private CheckBox checkbox(String text, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(Color.WHITE);
        cb.setChecked(checked);
        return cb;
    }

    private EditText secretInput(String hint, String value) {
        EditText et = plainInput(hint, value);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return et;
    }

    private EditText plainInput(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.rgb(100, 116, 139));
        et.setTextColor(Color.WHITE);
        et.setText(value == null ? "" : value);
        et.setSingleLine(true);
        return et;
    }

    private Button button(String text, android.view.View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(click);
        return b;
    }
}

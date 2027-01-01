package dev.opendrivedj.settings;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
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
import dev.opendrivedj.dj.DjRemoteActivity;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.playback.PlayerTarget;

/**
 * Zero-dependency native Android settings UI for OpenDriveDJ.
 * Includes an onboarding permissions checklist (Notification Access, Overlay,
 * RECORD_AUDIO, POST_NOTIFICATIONS, and optional assist accessibility status)
 * plus BYOK API keys encrypted with AndroidKeyStore AES-256-GCM.
 */
public class SettingsActivity extends Activity {
    private static final int REQ_RECORD_AUDIO = 101;
    private static final int REQ_POST_NOTIFICATIONS = 102;

    private TextView badgeNotifAccess;
    private TextView badgeOverlay;
    private TextView badgeMic;
    private TextView badgePostNotif;
    private TextView badgeAssist;
    private TextView commentTracklistHint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(11, 15, 25));
        scroll.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        } else {
            scroll.setFitsSystemWindows(true);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad + (int) (16 * dp));
        scroll.addView(root);

        root.addView(label("OpenDriveDJ Settings", 22, Color.WHITE));
        root.addView(label("BYOK keys are encrypted locally with AndroidKeyStore AES-256-GCM.", 12, Color.rgb(148, 163, 184)));

        Button remoteBtn = button("Open DJ Remote", v ->
                startActivity(new Intent(this, DjRemoteActivity.class)));
        remoteBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(14, 116, 144)));
        LinearLayout.LayoutParams remoteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        remoteLp.topMargin = (int) (12 * dp);
        root.addView(remoteBtn, remoteLp);

        // Onboarding Permissions Checklist Card
        root.addView(section("Permissions Checklist"));
        LinearLayout permCard = new LinearLayout(this);
        permCard.setOrientation(LinearLayout.VERTICAL);
        permCard.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.rgb(18, 25, 42));
        cardBg.setCornerRadius(14 * dp);
        cardBg.setStroke((int) Math.max(1, dp), Color.rgb(45, 62, 95));
        permCard.setBackground(cardBg);

        badgeNotifAccess = addPermissionRow(permCard, "Notification Access (Media Sessions)", "Grant",
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        badgeOverlay = addPermissionRow(permCard, "Overlay Permission (Lyrics)", "Grant",
                v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        badgeMic = addPermissionRow(permCard, "Microphone (RECORD_AUDIO)", "Allow",
                v -> requestMicPermission());
        badgePostNotif = addPermissionRow(permCard, "Notifications (POST_NOTIFICATIONS)", "Allow",
                v -> requestPostNotifPermission());
        if (BrowserUnmuteHook.isFlavorSupported()) {
            badgeAssist = addPermissionRow(permCard, "Browser Unmute Assist", "Open",
                    v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        root.addView(permCard);

        // Player target
        root.addView(section("Player Target"));
        PlayerTarget[] targets = PlayerTarget.values();
        String[] targetNames = new String[targets.length];
        int selectedTarget = 0;
        PlayerTarget currentTarget = SecureSettingsStore.getPlayerTarget(this);
        for (int i = 0; i < targets.length; i++) {
            targetNames[i] = targets[i].displayName;
            if (targets[i] == currentTarget) selectedTarget = i;
        }
        Spinner playerSpinner = darkSpinner(targetNames, selectedTarget);
        root.addView(playerSpinner);

        // Overlay mode
        root.addView(section("Lyrics Overlay Mode"));
        SecureSettingsStore.OverlayMode[] modes = SecureSettingsStore.OverlayMode.values();
        String[] modeNames = new String[modes.length];
        int selectedMode = 0;
        SecureSettingsStore.OverlayMode currentMode = SecureSettingsStore.getOverlayMode(this);
        for (int i = 0; i < modes.length; i++) {
            modeNames[i] = modes[i].name();
            if (modes[i] == currentMode) selectedMode = i;
        }
        Spinner overlaySpinner = darkSpinner(modeNames, selectedMode);
        root.addView(overlaySpinner);

        // Android Auto options
        root.addView(section("Android Auto Options"));
        CheckBox cbMirror = checkbox("Mirror active lyric line to AA subtitle", SecureSettingsStore.isAaLyricMirrorEnabled(this));
        CheckBox cbAutoOverlay = checkbox("Auto-open lyrics overlay on playback", SecureSettingsStore.isAaAutoOverlayEnabled(this));
        CheckBox cbAnnounce = checkbox("Speak DJ reply via TTS", SecureSettingsStore.isAaAnnounceTrackEnabled(this));
        root.addView(cbMirror);
        root.addView(cbAutoOverlay);
        root.addView(cbAnnounce);

        // Opt-in Lyrics Providers (default OFF)
        root.addView(section("Lyrics Providers (Opt-in, Default OFF)"));
        CheckBox cbFallbackLyrics = checkbox("Fallback providers (NetEase / QQ)",
                SecureSettingsStore.isFallbackLyricsProvidersEnabled(this));
        CheckBox cbCommentTracklist = checkbox("Parse comment tracklists for compilations",
                SecureSettingsStore.isCommentTracklistEnabled(this));
        commentTracklistHint = label("", 11, Color.rgb(251, 191, 36));
        root.addView(cbFallbackLyrics);
        root.addView(cbCommentTracklist);
        root.addView(commentTracklistHint);

        // TTS Voice Tuning (BYOK streaming TTS deferred to Phase 4)
        root.addView(section("TTS Voice Settings"));
        root.addView(label("Speech rate (0.5 - 2.0, default 1.0)", 12, Color.rgb(203, 213, 225)));
        EditText ttsRateInput = plainInput("Speech rate (0.5 - 2.0, default 1.0)",
                String.valueOf(SecureSettingsStore.getTtsSpeechRate(this)));
        root.addView(ttsRateInput);
        root.addView(label("Pitch (0.5 - 2.0, default 1.0)", 12, Color.rgb(203, 213, 225)));
        EditText ttsPitchInput = plainInput("Pitch (0.5 - 2.0, default 1.0)",
                String.valueOf(SecureSettingsStore.getTtsPitch(this)));
        root.addView(ttsPitchInput);
        root.addView(label("BYOK streaming TTS (/audio/speech) is planned for Phase 4.", 11, Color.rgb(148, 163, 184)));

        // BYOK Keys
        root.addView(section("YouTube Data API v3 Key (BYOK)"));
        EditText ytKeyInput = secretInput("Optional YouTube API key", SecureSettingsStore.getYouTubeApiKey(this));
        root.addView(ytKeyInput);

        root.addView(section("LLM Provider (BYOK)"));
        SecureSettingsStore.LlmProvider[] providers = SecureSettingsStore.LlmProvider.values();
        String[] providerNames = new String[providers.length];
        int selectedProvider = 0;
        SecureSettingsStore.LlmProvider currentProvider = SecureSettingsStore.getLlmProvider(this);
        for (int i = 0; i < providers.length; i++) {
            providerNames[i] = providers[i].name();
            if (providers[i] == currentProvider) selectedProvider = i;
        }
        Spinner llmSpinner = darkSpinner(providerNames, selectedProvider);
        root.addView(llmSpinner);

        root.addView(label("API key (optional)", 12, Color.rgb(203, 213, 225)));
        EditText llmKeyInput = secretInput("Optional LLM API key", SecureSettingsStore.getLlmApiKey(this));
        root.addView(llmKeyInput);
        root.addView(label("Base URL", 12, Color.rgb(203, 213, 225)));
        EditText llmBaseInput = plainInput("Base URL (OpenAI-compatible)", SecureSettingsStore.getLlmBaseUrl(this));
        root.addView(llmBaseInput);
        root.addView(label("Model", 12, Color.rgb(203, 213, 225)));
        EditText llmModelInput = plainInput("Model name", SecureSettingsStore.getLlmModel(this));
        root.addView(llmModelInput);

        // Actions
        Button saveBtn = button("Save Settings", v -> {
            SecureSettingsStore.setPlayerTarget(this, targets[playerSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setOverlayMode(this, modes[overlaySpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setAaLyricMirrorEnabled(this, cbMirror.isChecked());
            SecureSettingsStore.setAaAutoOverlayEnabled(this, cbAutoOverlay.isChecked());
            SecureSettingsStore.setAaAnnounceTrackEnabled(this, cbAnnounce.isChecked());
            SecureSettingsStore.setFallbackLyricsProvidersEnabled(this, cbFallbackLyrics.isChecked());
            SecureSettingsStore.setCommentTracklistEnabled(this, cbCommentTracklist.isChecked());
            SecureSettingsStore.setTtsSpeechRate(this, parseFloatOrDefault(ttsRateInput.getText().toString(), 1.0f));
            SecureSettingsStore.setTtsPitch(this, parseFloatOrDefault(ttsPitchInput.getText().toString(), 1.0f));
            SecureSettingsStore.setYouTubeApiKey(this, ytKeyInput.getText().toString());
            SecureSettingsStore.setLlmProvider(this, providers[llmSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setLlmApiKey(this, llmKeyInput.getText().toString());
            SecureSettingsStore.setLlmBaseUrl(this, llmBaseInput.getText().toString());
            SecureSettingsStore.setLlmModel(this, llmModelInput.getText().toString());
            refreshCommentTracklistHint();
            Toast.makeText(this, "Saved (keys encrypted)", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = (int) (10 * dp);
        root.addView(saveBtn, btnLp);

        Button previewBtn = button("Preview Lyrics Overlay", v ->
                LyricsOverlayManager.show(this, "Through the Night", "IU"));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        previewLp.topMargin = (int) (8 * dp);
        root.addView(previewBtn, previewLp);

        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
            scroll.requestApplyInsets();
        }
        refreshPermissionBadges();
        refreshCommentTracklistHint();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionBadges();
        refreshCommentTracklistHint();
    }

    private void refreshCommentTracklistHint() {
        if (commentTracklistHint == null) return;
        boolean hasKey = !SecureSettingsStore.getYouTubeApiKey(this).isEmpty();
        if (hasKey) {
            commentTracklistHint.setText("Uses YouTube commentThreads.list (1 quota unit/video, cached).");
            commentTracklistHint.setTextColor(Color.rgb(148, 163, 184));
        } else {
            commentTracklistHint.setText("Requires a YouTube Data API v3 key (BYOK) below to fetch comment tracklists.");
            commentTracklistHint.setTextColor(Color.rgb(251, 191, 36));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshPermissionBadges();
        if (requestCode == REQ_RECORD_AUDIO || requestCode == REQ_POST_NOTIFICATIONS) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, granted ? "Permission granted" : "Permission denied", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Microphone already granted", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
    }

    private void requestPostNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "Not required on Android < 13", Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Notifications already granted", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
    }

    private boolean isNotificationAccessEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null || flat.isEmpty()) {
            return false;
        }
        String myPkg = getPackageName();
        for (String entry : flat.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(entry.trim());
            if (cn != null && myPkg.equals(cn.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    private void refreshPermissionBadges() {
        setBadge(badgeNotifAccess, isNotificationAccessEnabled());
        setBadge(badgeOverlay, Settings.canDrawOverlays(this));
        setBadge(badgeMic, checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        boolean postGranted = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        setBadge(badgePostNotif, postGranted);
        if (badgeAssist != null) {
            setBadge(badgeAssist, BrowserUnmuteHook.isAvailable());
        }
    }

    private void setBadge(TextView tv, boolean granted) {
        if (tv == null) return;
        float dp = getResources().getDisplayMetrics().density;
        tv.setText(granted ? "ON" : "OFF");
        tv.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(granted ? Color.rgb(22, 163, 74) : Color.rgb(220, 38, 38));
        bg.setCornerRadius(8 * dp);
        tv.setBackground(bg);
    }

    private TextView addPermissionRow(
            LinearLayout parent,
            String title,
            String actionLabel,
            android.view.View.OnClickListener click) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (4 * dp), 0, (int) (4 * dp));

        TextView badge = new TextView(this);
        badge.setText("OFF");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding((int) (8 * dp), (int) (3 * dp), (int) (8 * dp), (int) (3 * dp));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                (int) (44 * dp), LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.rightMargin = (int) (8 * dp);
        row.addView(badge, badgeLp);

        TextView tv = label(title, 13, Color.WHITE);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button b = new Button(this);
        b.setText(actionLabel);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setMinHeight(0);
        b.setMinimumHeight((int) (32 * dp));
        b.setPadding((int) (10 * dp), (int) (2 * dp), (int) (10 * dp), (int) (2 * dp));
        b.setOnClickListener(click);
        row.addView(b);

        parent.addView(row);
        return badge;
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

    private Spinner darkSpinner(String[] items, int selectedIndex) {
        float dp = getResources().getDisplayMetrics().density;
        Spinner spinner = new Spinner(this);
        spinner.setPopupBackgroundDrawable(new ColorDrawable(Color.rgb(18, 25, 42)));
        spinner.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(226, 232, 240)));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                if (view instanceof TextView tv) {
                    tv.setTextColor(Color.rgb(241, 245, 249));
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    tv.setPadding((int) (8 * dp), (int) (10 * dp), (int) (28 * dp), (int) (10 * dp));
                }
                return view;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View view = super.getDropDownView(position, convertView, parent);
                if (view instanceof TextView tv) {
                    tv.setTextColor(Color.rgb(241, 245, 249));
                    tv.setBackgroundColor(Color.rgb(18, 25, 42));
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    tv.setPadding((int) (14 * dp), (int) (12 * dp), (int) (14 * dp), (int) (12 * dp));
                }
                return view;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        if (selectedIndex >= 0 && selectedIndex < items.length) {
            spinner.setSelection(selectedIndex);
        }
        return spinner;
    }

    private CheckBox checkbox(String text, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(Color.rgb(241, 245, 249));
        cb.setButtonTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{-android.R.attr.state_checked}
                },
                new int[]{
                        Color.rgb(56, 189, 248),
                        Color.rgb(148, 163, 184)
                }));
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
        et.setTextColor(Color.rgb(241, 245, 249));
        et.setBackgroundTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_focused},
                        new int[]{}
                },
                new int[]{
                        Color.rgb(56, 189, 248),
                        Color.rgb(100, 116, 139)
                }));
        et.setText(value == null ? "" : value);
        et.setSingleLine(true);
        return et;
    }

    private Button button(String text, android.view.View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
        b.setOnClickListener(click);
        return b;
    }

    private static float parseFloatOrDefault(String raw, float fallback) {
        try {
            return Float.parseFloat(raw.trim());
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}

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
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import dev.opendrivedj.R;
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
    private static final float MIN_VOICE_VALUE = 0.5f;
    private static final float MAX_VOICE_VALUE = 2.0f;
    private static final float VOICE_STEP = 0.1f;
    private static final int VOICE_SEEK_MAX = 15;

    private TextView badgeNotifAccess;
    private TextView badgeOverlay;
    private TextView badgeMic;
    private TextView badgePostNotif;
    private TextView badgeAssist;
    private TextView commentTracklistHint;
    private boolean advancedExpanded = false;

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

        root.addView(label(getString(R.string.settings_title), 22, Color.WHITE));
        TextView subtitle = label(getString(R.string.settings_subtitle), 13, Color.rgb(52, 211, 153));
        subtitle.setPadding(0, (int) (4 * dp), 0, (int) (4 * dp));
        root.addView(subtitle);

        // 1. Onboarding Permissions Checklist Card
        root.addView(section(getString(R.string.section_permissions)));
        LinearLayout permCard = new LinearLayout(this);
        permCard.setOrientation(LinearLayout.VERTICAL);
        permCard.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.rgb(18, 25, 42));
        cardBg.setCornerRadius(14 * dp);
        cardBg.setStroke((int) Math.max(1, dp), Color.rgb(45, 62, 95));
        permCard.setBackground(cardBg);

        badgeNotifAccess = addPermissionRow(permCard, getString(R.string.perm_notif_access), getString(R.string.action_grant),
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        badgeOverlay = addPermissionRow(permCard, getString(R.string.perm_overlay), getString(R.string.action_grant),
                v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        badgeMic = addPermissionRow(permCard, getString(R.string.perm_mic), getString(R.string.action_allow),
                v -> requestMicPermission());
        badgePostNotif = addPermissionRow(permCard, getString(R.string.perm_post_notif), getString(R.string.action_allow),
                v -> requestPostNotifPermission());
        if (BrowserUnmuteHook.isFlavorSupported()) {
            badgeAssist = addPermissionRow(permCard, getString(R.string.perm_assist), getString(R.string.action_open),
                    v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        root.addView(permCard);

        // 2. Player target
        root.addView(section(getString(R.string.section_player_target)));
        PlayerTarget[] targets = PlayerTarget.values();
        String[] targetNames = new String[targets.length];
        int selectedTarget = 0;
        PlayerTarget currentTarget = SecureSettingsStore.getPlayerTarget(this);
        for (int i = 0; i < targets.length; i++) {
            targetNames[i] = targets[i] == PlayerTarget.ANY_ACTIVE
                    ? getString(R.string.player_any_active)
                    : targets[i].displayName;
            if (targets[i] == currentTarget) selectedTarget = i;
        }
        Spinner playerSpinner = darkSpinner(targetNames, selectedTarget);
        root.addView(playerSpinner);

        // 3. Overlay mode
        root.addView(section(getString(R.string.section_overlay_mode)));
        SecureSettingsStore.OverlayMode[] modes = SecureSettingsStore.OverlayMode.values();
        String[] modeNames = new String[modes.length];
        int selectedMode = 0;
        SecureSettingsStore.OverlayMode currentMode = SecureSettingsStore.getOverlayMode(this);
        for (int i = 0; i < modes.length; i++) {
            modeNames[i] = switch (modes[i]) {
                case OFF -> getString(R.string.overlay_mode_off);
                case MINI -> getString(R.string.overlay_mode_mini);
                case FULLSCREEN -> getString(R.string.overlay_mode_fullscreen);
            };
            if (modes[i] == currentMode) selectedMode = i;
        }
        Spinner overlaySpinner = darkSpinner(modeNames, selectedMode);
        root.addView(overlaySpinner);

        // 4. Android Auto & extra lyrics / comment options
        root.addView(section(getString(R.string.section_aa_options)));
        CheckBox cbMirror = checkbox(getString(R.string.opt_aa_mirror), SecureSettingsStore.isAaLyricMirrorEnabled(this));
        CheckBox cbAutoOverlay = checkbox(getString(R.string.opt_aa_auto_overlay), SecureSettingsStore.isAaAutoOverlayEnabled(this));
        CheckBox cbAnnounce = checkbox(getString(R.string.opt_aa_announce_track), SecureSettingsStore.isAaAnnounceTrackEnabled(this));
        root.addView(cbMirror);
        root.addView(cbAutoOverlay);
        root.addView(cbAnnounce);

        root.addView(section(getString(R.string.section_lyrics_providers)));
        CheckBox cbFallbackLyrics = checkbox(getString(R.string.opt_fallback_lyrics),
                SecureSettingsStore.isFallbackLyricsProvidersEnabled(this));
        CheckBox cbCommentTracklist = checkbox(getString(R.string.opt_comment_tracklist),
                SecureSettingsStore.isCommentTracklistEnabled(this));
        commentTracklistHint = label("", 11, Color.rgb(251, 191, 36));
        commentTracklistHint.setPadding((int) (4 * dp), (int) (2 * dp), 0, 0);
        root.addView(cbFallbackLyrics);
        root.addView(cbCommentTracklist);
        root.addView(commentTracklistHint);

        // 5. Voice Speed & Pitch SeekBar Sliders
        root.addView(section(getString(R.string.section_tts_settings)));
        float initialRate = SecureSettingsStore.getTtsSpeechRate(this);
        TextView speedLabel = label(formatSpeedLabel(initialRate), 13, Color.rgb(226, 232, 240));
        speedLabel.setPadding(0, (int) (4 * dp), 0, (int) (2 * dp));
        SeekBar speedSeek = voiceSeekBar(valueToProgress(initialRate));
        speedSeek.setOnSeekBarChangeListener(new SimpleSeekListener(progress ->
                speedLabel.setText(formatSpeedLabel(progressToValue(progress)))));
        root.addView(speedLabel);
        root.addView(speedSeek);
        root.addView(scaleHintRow(
                getString(R.string.voice_speed_slow),
                getString(R.string.voice_speed_normal),
                getString(R.string.voice_speed_fast)));

        float initialPitch = SecureSettingsStore.getTtsPitch(this);
        TextView pitchLabel = label(formatPitchLabel(initialPitch), 13, Color.rgb(226, 232, 240));
        pitchLabel.setPadding(0, (int) (10 * dp), 0, (int) (2 * dp));
        SeekBar pitchSeek = voiceSeekBar(valueToProgress(initialPitch));
        pitchSeek.setOnSeekBarChangeListener(new SimpleSeekListener(progress ->
                pitchLabel.setText(formatPitchLabel(progressToValue(progress)))));
        root.addView(pitchLabel);
        root.addView(pitchSeek);
        root.addView(scaleHintRow(
                getString(R.string.voice_pitch_low),
                getString(R.string.voice_pitch_normal),
                getString(R.string.voice_pitch_high)));

        // Collapsible Advanced Settings (Optional · Developer), default GONE
        Button advancedToggle = button(getString(R.string.section_advanced_collapsed), null);
        advancedToggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        advancedToggle.setTextColor(Color.rgb(148, 163, 184));
        advancedToggle.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(18, 25, 42)));
        LinearLayout.LayoutParams advToggleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        advToggleLp.topMargin = (int) (16 * dp);
        root.addView(advancedToggle, advToggleLp);

        LinearLayout advancedCard = new LinearLayout(this);
        advancedCard.setOrientation(LinearLayout.VERTICAL);
        advancedCard.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (12 * dp));
        GradientDrawable advBg = new GradientDrawable();
        advBg.setColor(Color.rgb(15, 22, 36));
        advBg.setCornerRadius(12 * dp);
        advBg.setStroke((int) Math.max(1, dp), Color.rgb(45, 62, 95));
        advancedCard.setBackground(advBg);
        advancedCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams advCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        advCardLp.topMargin = (int) (6 * dp);

        advancedCard.addView(label(getString(R.string.hint_advanced_keys_encrypted), 11, Color.rgb(148, 163, 184)));

        advancedCard.addView(section(getString(R.string.section_youtube_key)));
        EditText ytKeyInput = secretInput(getString(R.string.hint_youtube_key), SecureSettingsStore.getYouTubeApiKey(this));
        advancedCard.addView(ytKeyInput);

        advancedCard.addView(section(getString(R.string.section_llm_provider)));
        SecureSettingsStore.LlmProvider[] providers = SecureSettingsStore.LlmProvider.values();
        String[] providerNames = new String[providers.length];
        int selectedProvider = 0;
        SecureSettingsStore.LlmProvider currentProvider = SecureSettingsStore.getLlmProvider(this);
        for (int i = 0; i < providers.length; i++) {
            providerNames[i] = providerDisplayName(providers[i]);
            if (providers[i] == currentProvider) selectedProvider = i;
        }
        Spinner llmSpinner = darkSpinner(providerNames, selectedProvider);
        advancedCard.addView(llmSpinner);

        LinearLayout llmDetails = new LinearLayout(this);
        llmDetails.setOrientation(LinearLayout.VERTICAL);
        llmDetails.setPadding(0, (int) (6 * dp), 0, 0);

        llmDetails.addView(label(getString(R.string.label_llm_key), 12, Color.rgb(203, 213, 225)));
        EditText llmKeyInput = secretInput(getString(R.string.hint_llm_key), SecureSettingsStore.getLlmApiKey(this));
        llmDetails.addView(llmKeyInput);
        llmDetails.addView(label(getString(R.string.label_llm_base_url), 12, Color.rgb(203, 213, 225)));
        EditText llmBaseInput = plainInput(getString(R.string.hint_llm_base_url), SecureSettingsStore.getLlmBaseUrl(this));
        llmDetails.addView(llmBaseInput);
        llmDetails.addView(label(getString(R.string.label_llm_model), 12, Color.rgb(203, 213, 225)));
        EditText llmModelInput = plainInput(getString(R.string.hint_llm_model), SecureSettingsStore.getLlmModel(this));
        llmDetails.addView(llmModelInput);
        llmDetails.setVisibility(currentProvider == SecureSettingsStore.LlmProvider.NONE ? View.GONE : View.VISIBLE);
        advancedCard.addView(llmDetails);

        llmSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                boolean isNone = position >= 0 && position < providers.length
                        && providers[position] == SecureSettingsStore.LlmProvider.NONE;
                llmDetails.setVisibility(isNone ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                llmDetails.setVisibility(View.GONE);
            }
        });

        advancedToggle.setOnClickListener(v -> {
            advancedExpanded = !advancedExpanded;
            advancedCard.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
            advancedToggle.setText(getString(advancedExpanded
                    ? R.string.section_advanced_expanded
                    : R.string.section_advanced_collapsed));
        });
        root.addView(advancedCard, advCardLp);

        // 6. Action Bar: [DJ Remote] [Preview] [Save]
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionRowLp.topMargin = (int) (18 * dp);

        Button remoteBtn = button(getString(R.string.btn_open_dj_remote), v ->
                startActivity(new Intent(this, DjRemoteActivity.class)));
        remoteBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(14, 116, 144)));
        LinearLayout.LayoutParams actionBtnLp1 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        actionBtnLp1.rightMargin = (int) (6 * dp);
        actionRow.addView(remoteBtn, actionBtnLp1);

        Button previewBtn = button(getString(R.string.btn_preview_overlay), v ->
                LyricsOverlayManager.show(this,
                        getString(R.string.preview_sample_title),
                        getString(R.string.preview_sample_artist)));
        LinearLayout.LayoutParams actionBtnLp2 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        actionBtnLp2.rightMargin = (int) (6 * dp);
        actionRow.addView(previewBtn, actionBtnLp2);

        Button saveBtn = button(getString(R.string.btn_save_settings), v -> {
            SecureSettingsStore.setPlayerTarget(this, targets[playerSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setOverlayMode(this, modes[overlaySpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setAaLyricMirrorEnabled(this, cbMirror.isChecked());
            SecureSettingsStore.setAaAutoOverlayEnabled(this, cbAutoOverlay.isChecked());
            SecureSettingsStore.setAaAnnounceTrackEnabled(this, cbAnnounce.isChecked());
            SecureSettingsStore.setFallbackLyricsProvidersEnabled(this, cbFallbackLyrics.isChecked());
            SecureSettingsStore.setCommentTracklistEnabled(this, cbCommentTracklist.isChecked());
            SecureSettingsStore.setTtsSpeechRate(this, progressToValue(speedSeek.getProgress()));
            SecureSettingsStore.setTtsPitch(this, progressToValue(pitchSeek.getProgress()));
            SecureSettingsStore.setYouTubeApiKey(this, ytKeyInput.getText().toString());
            SecureSettingsStore.setLlmProvider(this, providers[llmSpinner.getSelectedItemPosition()]);
            SecureSettingsStore.setLlmApiKey(this, llmKeyInput.getText().toString());
            SecureSettingsStore.setLlmBaseUrl(this, llmBaseInput.getText().toString());
            SecureSettingsStore.setLlmModel(this, llmModelInput.getText().toString());
            refreshCommentTracklistHint();
            Toast.makeText(this, getString(R.string.toast_saved_encrypted), Toast.LENGTH_SHORT).show();
        });
        saveBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(37, 99, 235)));
        LinearLayout.LayoutParams actionBtnLp3 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        actionRow.addView(saveBtn, actionBtnLp3);

        root.addView(actionRow, actionRowLp);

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
            commentTracklistHint.setText(getString(R.string.hint_comment_tracklist_enabled));
            commentTracklistHint.setTextColor(Color.rgb(148, 163, 184));
        } else {
            commentTracklistHint.setText(getString(R.string.hint_comment_tracklist_no_key));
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
            Toast.makeText(this,
                    getString(granted ? R.string.toast_perm_granted : R.string.toast_perm_denied),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void requestMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, getString(R.string.toast_mic_already_granted), Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
    }

    private void requestPostNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, getString(R.string.toast_notif_not_required), Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, getString(R.string.toast_notif_already_granted), Toast.LENGTH_SHORT).show();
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
        tv.setText(getString(granted ? R.string.badge_on : R.string.badge_off));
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
        badge.setText(getString(R.string.badge_off));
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

    private String providerDisplayName(SecureSettingsStore.LlmProvider provider) {
        return switch (provider) {
            case NONE -> getString(R.string.llm_provider_none);
            case OPENAI_COMPAT -> getString(R.string.llm_provider_openai_compat);
            case GEMINI_REST -> getString(R.string.llm_provider_gemini_rest);
        };
    }

    private String formatSpeedLabel(float rate) {
        String level = rate < 0.9f
                ? getString(R.string.voice_speed_slow)
                : (rate > 1.1f ? getString(R.string.voice_speed_fast) : getString(R.string.voice_speed_normal));
        return getString(R.string.label_voice_speed_fmt, level, rate);
    }

    private String formatPitchLabel(float pitch) {
        String level = pitch < 0.9f
                ? getString(R.string.voice_pitch_low)
                : (pitch > 1.1f ? getString(R.string.voice_pitch_high) : getString(R.string.voice_pitch_normal));
        return getString(R.string.label_voice_pitch_fmt, level, pitch);
    }

    private SeekBar voiceSeekBar(int initialProgress) {
        SeekBar sb = new SeekBar(this);
        sb.setMax(VOICE_SEEK_MAX);
        sb.setProgress(initialProgress);
        sb.setProgressTintList(ColorStateList.valueOf(Color.rgb(56, 189, 248)));
        sb.setThumbTintList(ColorStateList.valueOf(Color.rgb(125, 211, 252)));
        return sb;
    }

    private LinearLayout scaleHintRow(String left, String center, String right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvLeft = label(left, 11, Color.rgb(148, 163, 184));
        tvLeft.setGravity(Gravity.START);
        TextView tvCenter = label(center, 11, Color.rgb(148, 163, 184));
        tvCenter.setGravity(Gravity.CENTER);
        TextView tvRight = label(right, 11, Color.rgb(148, 163, 184));
        tvRight.setGravity(Gravity.END);
        row.addView(tvLeft, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tvCenter, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tvRight, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private static int valueToProgress(float value) {
        float clamped = Math.max(MIN_VOICE_VALUE, Math.min(MAX_VOICE_VALUE, value));
        int progress = Math.round((clamped - MIN_VOICE_VALUE) / VOICE_STEP);
        return Math.max(0, Math.min(VOICE_SEEK_MAX, progress));
    }

    private static float progressToValue(int progress) {
        int clamped = Math.max(0, Math.min(VOICE_SEEK_MAX, progress));
        return Math.round((MIN_VOICE_VALUE + clamped * VOICE_STEP) * 10f) / 10f;
    }

    private static final class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        interface OnChange {
            void onChanged(int progress);
        }

        private final OnChange onChange;

        SimpleSeekListener(OnChange onChange) {
            this.onChange = onChange;
        }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            onChange.onChanged(progress);
        }

        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}

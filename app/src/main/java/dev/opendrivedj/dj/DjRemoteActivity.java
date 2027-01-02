package dev.opendrivedj.dj;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.opendrivedj.R;
import dev.opendrivedj.auto.VoiceInputController;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;
import dev.opendrivedj.settings.SettingsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Conversational chat launcher & DJ remote screen for OpenDriveDJ.
 * Opens straight into a minimal DJ chat ("What would you like to listen to?" /
 * "무슨 노래를 듣고 싶어?") with quick suggestion chips, inline candidate cards,
 * compact playback controls, voice mic input, and a gear icon to open Settings.
 */
public class DjRemoteActivity extends Activity {
    public static final String ACTION_ASK_DJ = DjRemoteActionPlanner.ACTION_ASK_DJ;
    public static final String EXTRA_QUERY = DjRemoteActionPlanner.EXTRA_QUERY;
    private static final long REFRESH_INTERVAL_MS = 2000L;
    private static final long ZERO_KEY_RESOLVE_WATCHDOG_MS = 4500L;
    private static final int REQ_RECORD_AUDIO = 201;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger searchSeq = new AtomicInteger(0);

    private VoiceInputController voiceInput;
    private boolean voiceListening = false;

    private TextView trackStatusView;
    private ScrollView chatScroll;
    private LinearLayout chatContainer;
    private EditText queryInput;
    private Button micBtn;
    private Button sendBtn;
    private Button playPauseBtn;
    private Button lyricsBtn;

    private List<DjQueue.Item> currentCandidates = Collections.emptyList();
    private boolean resumed = false;

    private final Runnable refreshTick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            refreshNowPlaying();
            mainHandler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    private final PlaybackRouter.Callback playbackCallback = new PlaybackRouter.Callback() {
        @Override
        public void onLog(String message) {
            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing() || message == null || message.isEmpty()) return;
                appendDjBubble(message, Color.rgb(148, 163, 184));
            });
        }

        @Override
        public void onPlaybackConfirmed(ActiveTrackContext track) {
            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                appendDjBubble(
                        getString(R.string.fb_confirmed_fmt, formatTrackStatus(track)),
                        Color.rgb(74, 222, 128));
                refreshNowPlaying();
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        voiceInput = new VoiceInputController(this);
        float dp = getResources().getDisplayMetrics().density;
        int padH = (int) (14 * dp);
        int padV = (int) (10 * dp);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(11, 15, 25));
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        } else {
            root.setFitsSystemWindows(true);
        }

        // 1. Minimal header (title + live track status + settings gear)
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(padH, padV, padH, (int) (6 * dp));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(getString(R.string.app_name), 20, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        trackStatusView = label(getString(R.string.status_no_active_track), 12, Color.rgb(148, 163, 184));
        trackStatusView.setSingleLine(true);
        trackStatusView.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(trackStatusView);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button settingsBtn = compactButton("⚙", Color.rgb(30, 41, 59), v -> openSettings());
        settingsBtn.setContentDescription(getString(R.string.btn_settings));
        settingsBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.addView(settingsBtn);
        root.addView(header);

        // 2. Compact 1-row playback strip
        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setPadding(padH, 0, padH, (int) (8 * dp));

        Button prevBtn = stripButton(getString(R.string.btn_prev), v -> {
            boolean ok = PlaybackRouter.skipOrQueueFallback(this, false, playbackCallback);
            appendDjBubble(
                    getString(ok ? R.string.fb_skipped_prev : R.string.fb_no_prev),
                    ok ? Color.rgb(203, 213, 225) : Color.rgb(251, 191, 36));
            scheduleQuickRefresh();
        });
        playPauseBtn = stripButton(getString(R.string.btn_play), v -> {
            PlaybackRouter.togglePlayPause(this);
            scheduleQuickRefresh();
        });
        Button nextBtn = stripButton(getString(R.string.btn_next), v -> {
            boolean ok = PlaybackRouter.skipOrQueueFallback(this, true, playbackCallback);
            appendDjBubble(
                    getString(ok ? R.string.fb_skipped_next : R.string.fb_queue_empty_pick),
                    ok ? Color.rgb(203, 213, 225) : Color.rgb(251, 191, 36));
            scheduleQuickRefresh();
        });
        lyricsBtn = stripButton(getString(R.string.btn_lyrics_off), v -> toggleLyricsOverlay());

        LinearLayout.LayoutParams cLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp1.rightMargin = (int) (5 * dp);
        LinearLayout.LayoutParams cLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp2.rightMargin = (int) (5 * dp);
        LinearLayout.LayoutParams cLp3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp3.rightMargin = (int) (5 * dp);
        LinearLayout.LayoutParams cLp4 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.15f);

        controlsRow.addView(prevBtn, cLp1);
        controlsRow.addView(playPauseBtn, cLp2);
        controlsRow.addView(nextBtn, cLp3);
        controlsRow.addView(lyricsBtn, cLp4);
        root.addView(controlsRow);

        // Subtle divider
        View dividerTop = new View(this);
        dividerTop.setBackgroundColor(Color.rgb(30, 41, 59));
        root.addView(dividerTop, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) Math.max(1, dp)));

        // 3. Scrollable conversational chat area
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(false);
        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(padH, (int) (14 * dp), padH, (int) (14 * dp));
        chatScroll.addView(chatContainer);
        root.addView(chatScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Seed welcome DJ bubble + quick suggestion chips
        appendDjBubble(getString(R.string.chat_welcome), Color.rgb(241, 245, 249));
        chatContainer.addView(buildQuickChipsRow(dp));

        // Subtle bottom divider
        View dividerBottom = new View(this);
        dividerBottom.setBackgroundColor(Color.rgb(30, 41, 59));
        root.addView(dividerBottom, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) Math.max(1, dp)));

        // 4. Bottom composer bar (input + mic + send)
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setBackgroundColor(Color.rgb(15, 23, 42));
        composer.setPadding(padH, (int) (8 * dp), padH, (int) (10 * dp));

        queryInput = new EditText(this);
        queryInput.setHint(getString(R.string.hint_dj_input));
        queryInput.setHintTextColor(Color.rgb(100, 116, 139));
        queryInput.setTextColor(Color.rgb(241, 245, 249));
        queryInput.setSingleLine(true);
        queryInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        queryInput.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.rgb(30, 41, 59));
        inputBg.setCornerRadius(20 * dp);
        queryInput.setBackground(inputBg);
        queryInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                submitFromInput();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.rightMargin = (int) (6 * dp);
        composer.addView(queryInput, inputLp);

        micBtn = compactButton("🎤", Color.rgb(30, 41, 59), v -> onMicClicked());
        micBtn.setContentDescription(getString(R.string.chat_mic_desc));
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        micLp.rightMargin = (int) (6 * dp);
        composer.addView(micBtn, micLp);

        sendBtn = compactButton(getString(R.string.chat_send), Color.rgb(14, 116, 144), v -> submitFromInput());
        composer.addView(sendBtn);
        root.addView(composer);

        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
            root.requestApplyInsets();
        }
        refreshNowPlaying();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String query = DjRemoteActionPlanner.extractQuery(
                intent.getStringExtra(EXTRA_QUERY),
                intent.getStringExtra(Intent.EXTRA_TEXT));
        if (query.isEmpty() && intent.getData() != null) {
            query = DjRemoteActionPlanner.extractQueryFromUri(intent.getDataString());
        }
        if (!query.isEmpty()) {
            intent.removeExtra(EXTRA_QUERY);
            intent.removeExtra(Intent.EXTRA_TEXT);
            intent.setData(null);
            submitQuery(query);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        refreshNowPlaying();
        mainHandler.removeCallbacks(refreshTick);
        mainHandler.postDelayed(refreshTick, REFRESH_INTERVAL_MS);
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopVoiceListening();
        mainHandler.removeCallbacks(refreshTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopVoiceListening();
        mainHandler.removeCallbacksAndMessages(null);
        searchExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoiceListening();
            } else {
                appendDjBubble(getString(R.string.toast_mic_required_for_voice), Color.rgb(251, 191, 36));
            }
        }
    }

    private View buildQuickChipsRow(float dp) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0, (int) (6 * dp), 0, (int) (8 * dp));

        int[][] rows = new int[][]{
                new int[]{R.string.chat_chip_chill, R.string.chat_chip_upbeat},
                new int[]{R.string.chat_chip_recommend, R.string.chat_chip_lyrics}
        };
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < rows[r].length; c++) {
                String text = getString(rows[r][c]);
                Button chip = new Button(this);
                chip.setText(text);
                chip.setAllCaps(false);
                chip.setSingleLine(true);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                chip.setTextColor(Color.rgb(124, 231, 255));
                chip.setMinHeight(0);
                chip.setMinimumHeight((int) (36 * dp));
                chip.setPadding((int) (10 * dp), (int) (6 * dp), (int) (10 * dp), (int) (6 * dp));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.rgb(18, 25, 42));
                bg.setCornerRadius(18 * dp);
                bg.setStroke((int) Math.max(1, dp), Color.rgb(56, 189, 248));
                chip.setBackground(bg);
                chip.setOnClickListener(v -> submitQuery(text));

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (c == 0) {
                    lp.rightMargin = (int) (8 * dp);
                }
                row.addView(chip, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (r > 0) {
                rowLp.topMargin = (int) (8 * dp);
            }
            grid.addView(row, rowLp);
        }
        return grid;
    }

    private void appendUserBubble(String text) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.END);
        TextView tv = label(text, 14, Color.WHITE);
        tv.setPadding((int) (14 * dp), (int) (10 * dp), (int) (14 * dp), (int) (10 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(14, 116, 144));
        bg.setCornerRadius(16 * dp);
        tv.setBackground(bg);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tvLp.leftMargin = (int) (48 * dp);
        wrap.addView(tv, tvLp);

        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapLp.topMargin = (int) (8 * dp);
        chatContainer.addView(wrap, wrapLp);
        scrollChatToBottom();
    }

    private void appendDjBubble(String text, int textColor) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.START);
        TextView tv = label(text, 14, textColor);
        tv.setPadding((int) (14 * dp), (int) (10 * dp), (int) (14 * dp), (int) (10 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(18, 25, 42));
        bg.setCornerRadius(16 * dp);
        bg.setStroke((int) Math.max(1, dp), Color.rgb(45, 62, 95));
        tv.setBackground(bg);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tvLp.rightMargin = (int) (40 * dp);
        wrap.addView(tv, tvLp);

        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wrapLp.topMargin = (int) (8 * dp);
        chatContainer.addView(wrap, wrapLp);
        scrollChatToBottom();
    }

    private void scrollChatToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void onMicClicked() {
        if (voiceListening) {
            stopVoiceListening();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
            return;
        }
        startVoiceListening();
    }

    private void startVoiceListening() {
        voiceListening = true;
        micBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(220, 38, 38)));
        appendDjBubble(getString(R.string.chat_listening), Color.rgb(124, 231, 255));
        voiceInput.startListening(new VoiceInputController.Callback() {
            @Override
            public void onFinalText(String text) {
                mainHandler.post(() -> {
                    voiceListening = false;
                    micBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
                    if (isDestroyed() || isFinishing()) return;
                    if (text != null && !text.trim().isEmpty()) {
                        submitQuery(text.trim());
                    }
                });
            }

            @Override
            public void onError(int errorCode) {
                mainHandler.post(() -> {
                    voiceListening = false;
                    micBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
                });
            }
        });
    }

    private void stopVoiceListening() {
        if (voiceListening) {
            voiceListening = false;
            if (micBtn != null) {
                micBtn.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
            }
        }
        if (voiceInput != null) {
            voiceInput.stop();
        }
    }

    private void openSettings() {
        Intent intent = new Intent(this, SettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void submitFromInput() {
        String raw = queryInput.getText() == null ? "" : queryInput.getText().toString().trim();
        if (raw.isEmpty()) {
            appendDjBubble(getString(R.string.fb_enter_query), Color.rgb(251, 191, 36));
            return;
        }
        queryInput.setText("");
        submitQuery(raw);
    }

    private void submitQuery(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        appendUserBubble(trimmed);

        String apiKey = SecureSettingsStore.getYouTubeApiKey(this);
        boolean hasKey = !apiKey.trim().isEmpty();
        DjRemoteActionPlanner.Action action = DjRemoteActionPlanner.plan(trimmed, hasKey);

        switch (action.type) {
            case EMPTY:
                appendDjBubble(getString(R.string.fb_enter_query), Color.rgb(251, 191, 36));
                break;
            case PAUSE:
                PlaybackRouter.setPlaying(this, false);
                appendDjBubble(getString(R.string.fb_paused), Color.rgb(203, 213, 225));
                scheduleQuickRefresh();
                break;
            case RESUME:
                PlaybackRouter.setPlaying(this, true);
                appendDjBubble(getString(R.string.fb_resumed), Color.rgb(203, 213, 225));
                scheduleQuickRefresh();
                break;
            case NEXT: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(this, true, playbackCallback);
                appendDjBubble(
                        getString(ok ? R.string.fb_skipped_next : R.string.fb_queue_empty_pick),
                        ok ? Color.rgb(203, 213, 225) : Color.rgb(251, 191, 36));
                scheduleQuickRefresh();
                break;
            }
            case PREV: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(this, false, playbackCallback);
                appendDjBubble(
                        getString(ok ? R.string.fb_skipped_prev : R.string.fb_no_prev),
                        ok ? Color.rgb(203, 213, 225) : Color.rgb(251, 191, 36));
                scheduleQuickRefresh();
                break;
            }
            case NOW_PLAYING:
                refreshNowPlaying();
                appendDjBubble(trackStatusView.getText().toString(), Color.rgb(124, 231, 255));
                break;
            case KARAOKE_OPEN:
                showLyricsForCurrentTrack();
                break;
            case KARAOKE_CLOSE:
                LyricsOverlayManager.hide(this);
                appendDjBubble(getString(R.string.fb_lyrics_hidden), Color.rgb(203, 213, 225));
                refreshLyricsButton();
                break;
            case STOP_VOICE:
                stopVoiceListening();
                appendDjBubble(getString(R.string.fb_ready), Color.rgb(203, 213, 225));
                break;
            case ZERO_KEY_SEARCH: {
                if (shouldUseLlm(action)) {
                    planWithLlmThenExecute(trimmed, action, apiKey, false);
                } else {
                    launchZeroKeyDirectOrFallback(action.query);
                }
                break;
            }
            case SEARCH_CANDIDATES:
                if (shouldUseLlm(action)) {
                    planWithLlmThenExecute(trimmed, action, apiKey, true);
                } else {
                    searchYouTubeCandidates(apiKey, action.query);
                }
                break;
        }
    }

    private boolean shouldUseLlm(DjRemoteActionPlanner.Action action) {
        SecureSettingsStore.LlmProvider provider = SecureSettingsStore.getLlmProvider(this);
        String llmKey = SecureSettingsStore.getLlmApiKey(this);
        boolean hasLlm = provider != null
                && provider != SecureSettingsStore.LlmProvider.NONE
                && llmKey != null
                && !llmKey.trim().isEmpty();
        return DjRemoteActionPlanner.shouldInvokeLlm(action, hasLlm);
    }

    private void planWithLlmThenExecute(
            String rawUtterance,
            DjRemoteActionPlanner.Action action,
            String youtubeApiKey,
            boolean useCandidateSearch) {
        int seq = searchSeq.incrementAndGet();
        sendBtn.setEnabled(false);
        SecureSettingsStore.LlmProvider provider = SecureSettingsStore.getLlmProvider(this);
        String llmKey = SecureSettingsStore.getLlmApiKey(this);
        String baseUrl = SecureSettingsStore.getLlmBaseUrl(this);
        String model = SecureSettingsStore.getLlmModel(this);
        List<String> favorites = LocalTasteStore.topFavorites(this, 5);
        appendDjBubble(getString(R.string.aa_thinking), Color.rgb(124, 231, 255));

        searchExecutor.execute(() -> {
            DjLlmClient.DjPlan plan = null;
            try {
                plan = DjLlmClient.planFromUtterance(provider, llmKey, baseUrl, model, rawUtterance, favorites);
            } catch (Throwable ignored) {
                plan = null;
            }
            final DjLlmClient.DjPlan finalPlan = plan;
            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing() || seq != searchSeq.get()) {
                    return;
                }
                sendBtn.setEnabled(true);
                if (finalPlan != null && !finalPlan.spokenIntro.isEmpty()) {
                    appendDjBubble(finalPlan.spokenIntro, Color.rgb(241, 245, 249));
                }
                String resolvedQuery = DjRemoteActionPlanner.resolvePlannedQuery(finalPlan, action.query);
                if (useCandidateSearch) {
                    searchYouTubeCandidates(youtubeApiKey, resolvedQuery);
                } else {
                    launchZeroKeyDirectOrFallback(resolvedQuery);
                }
            });
        });
    }

    private void launchZeroKeyDirectOrFallback(String query) {
        int seq = searchSeq.incrementAndGet();
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(this);
        if (target == PlayerTarget.YOUTUBE_MUSIC || target == PlayerTarget.SPOTIFY) {
            boolean launched = PlaybackRouter.playSearchIntent(this, query);
            if (launched) {
                LocalTasteStore.recordPlay(this, query);
                appendDjBubble(getString(R.string.fb_zero_key_opened_fmt, query), Color.rgb(124, 231, 255));
            } else {
                appendDjBubble(getString(R.string.fb_launch_search_failed), Color.rgb(248, 113, 113));
            }
            return;
        }
        sendBtn.setEnabled(false);
        appendDjBubble(getString(R.string.fb_searching_fmt, query), Color.rgb(124, 231, 255));
        final Runnable watchdog = () -> {
            if (isDestroyed() || isFinishing() || seq != searchSeq.get()) {
                return;
            }
            searchSeq.incrementAndGet();
            sendBtn.setEnabled(true);
            openZeroKeySearchFallback(query);
        };
        mainHandler.postDelayed(watchdog, ZERO_KEY_RESOLVE_WATCHDOG_MS);
        searchExecutor.execute(() -> {
            List<DjQueue.Item> candidates = Collections.emptyList();
            try {
                candidates = YouTubeZeroKeyResolver.resolveVideoItems(
                        query, YouTubeApiClient.DEFAULT_MAX_RESULTS);
            } catch (Throwable ignored) {
                candidates = Collections.emptyList();
            }
            final List<DjQueue.Item> resolvedCandidates = candidates;
            mainHandler.post(() -> {
                mainHandler.removeCallbacks(watchdog);
                if (isDestroyed() || isFinishing() || seq != searchSeq.get()) {
                    return;
                }
                sendBtn.setEnabled(true);
                if (!resolvedCandidates.isEmpty()) {
                    DjQueue.shared().replaceWithFiltered(resolvedCandidates, query);
                    DjQueue.Item first = DjQueue.shared().next();
                    if (first == null) {
                        first = resolvedCandidates.get(0);
                        DjQueue.shared().markPlayed(first);
                    }
                    if (PlaybackRouter.isAllowedWatchUrl(first.watchUrl)) {
                        String playTitle = first.title.isEmpty() ? query : first.title;
                        LocalTasteStore.recordPlay(this, query);
                        PlaybackRouter.playUrl(this, first.watchUrl, playTitle, playbackCallback);
                        appendDjBubble(getString(R.string.fb_launching_fmt, playTitle), Color.rgb(74, 222, 128));
                        scheduleQuickRefresh();
                        return;
                    }
                }
                openZeroKeySearchFallback(query);
            });
        });
    }

    private void openZeroKeySearchFallback(String query) {
        boolean launched = PlaybackRouter.playSearchIntent(this, query);
        if (launched) {
            LocalTasteStore.recordPlay(this, query);
            appendDjBubble(getString(R.string.fb_zero_key_opened_fmt, query), Color.rgb(124, 231, 255));
        } else {
            appendDjBubble(getString(R.string.fb_launch_search_failed), Color.rgb(248, 113, 113));
        }
    }

    private void searchYouTubeCandidates(String apiKey, String query) {
        int seq = searchSeq.incrementAndGet();
        sendBtn.setEnabled(false);
        appendDjBubble(getString(R.string.fb_searching_fmt, query), Color.rgb(124, 231, 255));

        searchExecutor.execute(() -> {
            List<DjQueue.Item> filtered = Collections.emptyList();
            try {
                List<YouTubeApiClient.SearchResult> rawResults = YouTubeApiClient.searchMusicVideos(
                        apiKey, query, null, YouTubeApiClient.DEFAULT_MAX_RESULTS);
                List<DjQueue.Item> items = new ArrayList<>();
                for (YouTubeApiClient.SearchResult r : rawResults) {
                    items.add(r.toQueueItem());
                }
                filtered = DjRemoteActionPlanner.filterCandidates(
                        items, YouTubeApiClient.DEFAULT_MAX_RESULTS, query);
            } catch (Throwable ignored) {
                filtered = Collections.emptyList();
            }
            final List<DjQueue.Item> finalFiltered = filtered;

            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing() || seq != searchSeq.get()) {
                    return;
                }
                sendBtn.setEnabled(true);
                if (finalFiltered.isEmpty()) {
                    appendDjBubble(getString(R.string.fb_no_candidates), Color.rgb(251, 191, 36));
                    return;
                }
                appendDjBubble(getString(R.string.fb_select_candidate_fmt, finalFiltered.size()),
                        Color.rgb(74, 222, 128));
                appendCandidateCards(finalFiltered);
            });
        });
    }

    private void appendCandidateCards(List<DjQueue.Item> items) {
        currentCandidates = new ArrayList<>(items);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            final DjQueue.Item item = items.get(i);
            LinearLayout card = darkCard(dp);
            card.setClickable(true);
            card.setFocusable(true);

            TextView titleView = label(item.title, 14, Color.WHITE);
            titleView.setMaxLines(2);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(titleView);

            if (!item.channelTitle.isEmpty()) {
                TextView chView = label(item.channelTitle, 11, Color.rgb(148, 163, 184));
                chView.setSingleLine(true);
                chView.setEllipsize(TextUtils.TruncateAt.END);
                chView.setPadding(0, (int) (2 * dp), 0, 0);
                card.addView(chView);
            }

            card.setOnClickListener(v -> playCandidateAt(index));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (6 * dp);
            listBox.addView(card, lp);
        }
        chatContainer.addView(listBox);
        scrollChatToBottom();
    }

    private void playCandidateAt(int index) {
        if (index < 0 || index >= currentCandidates.size()) {
            return;
        }
        DjQueue.Item selected = currentCandidates.get(index);
        List<DjQueue.Item> remaining = DjRemoteActionPlanner.remainingAfterSelection(currentCandidates, index);
        DjQueue.shared().markPlayed(selected);
        DjQueue.shared().replaceWithFiltered(remaining);

        PlaybackRouter.playUrl(this, selected.watchUrl, selected.title, playbackCallback);
        appendDjBubble(getString(R.string.fb_launching_fmt, selected.title), Color.rgb(124, 231, 255));
        scheduleQuickRefresh();
    }

    private void toggleLyricsOverlay() {
        if (LyricsOverlayManager.isShowing()) {
            LyricsOverlayManager.hide(this);
            appendDjBubble(getString(R.string.fb_lyrics_hidden), Color.rgb(203, 213, 225));
        } else {
            showLyricsForCurrentTrack();
        }
        refreshLyricsButton();
    }

    private void showLyricsForCurrentTrack() {
        ActiveTrackContext cur = inspectActiveTrack();
        String title = cur == null ? "" : cur.title;
        String artist = cur == null ? "" : cur.artist;
        String videoId = (cur != null && !cur.videoId.isEmpty())
                ? cur.videoId
                : PlaybackRouter.getLastLaunchedVideoId();
        LyricsOverlayManager.show(this, title, artist, videoId);
        appendDjBubble(getString(R.string.fb_lyrics_requested), Color.rgb(124, 231, 255));
        refreshLyricsButton();
    }

    private ActiveTrackContext inspectActiveTrack() {
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(this);
        return MediaSessionInspector.inspect(this, target);
    }

    private String formatTrackStatus(ActiveTrackContext track) {
        if (track == null || !track.hasTitle()) {
            return getString(R.string.status_no_active_track);
        }
        String label = track.toSpokenLabel();
        if (label.isEmpty()) {
            label = track.title;
        }
        return getString(track.playing ? R.string.status_playing_fmt : R.string.status_paused_fmt, label);
    }

    private void refreshNowPlaying() {
        ActiveTrackContext cur = inspectActiveTrack();
        trackStatusView.setText(formatTrackStatus(cur));
        playPauseBtn.setText(getString((cur != null && cur.playing) ? R.string.btn_pause : R.string.btn_play));
        refreshLyricsButton();
    }

    private void refreshLyricsButton() {
        boolean showing = LyricsOverlayManager.isShowing();
        lyricsBtn.setText(getString(showing ? R.string.btn_lyrics_on : R.string.btn_lyrics_off));
        lyricsBtn.setBackgroundTintList(ColorStateList.valueOf(
                showing ? Color.rgb(14, 116, 144) : Color.rgb(30, 41, 59)));
    }

    private void scheduleQuickRefresh() {
        mainHandler.postDelayed(() -> {
            if (!isDestroyed() && !isFinishing()) {
                refreshNowPlaying();
            }
        }, 900L);
    }

    private LinearLayout darkCard(float dp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(18, 25, 42));
        bg.setCornerRadius(14 * dp);
        bg.setStroke((int) Math.max(1, dp), Color.rgb(45, 62, 95));
        card.setBackground(bg);
        return card;
    }

    private TextView label(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return tv;
    }

    private Button stripButton(String text, View.OnClickListener click) {
        float dp = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
        b.setMinHeight(0);
        b.setMinimumHeight((int) (36 * dp));
        b.setPadding((int) (6 * dp), (int) (4 * dp), (int) (6 * dp), (int) (4 * dp));
        b.setOnClickListener(click);
        return b;
    }

    private Button compactButton(String text, int bgColor, View.OnClickListener click) {
        float dp = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(bgColor));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setMinWidth(0);
        b.setMinimumWidth((int) (40 * dp));
        b.setMinHeight(0);
        b.setMinimumHeight((int) (38 * dp));
        b.setPadding((int) (12 * dp), (int) (4 * dp), (int) (12 * dp), (int) (4 * dp));
        b.setOnClickListener(click);
        return b;
    }
}

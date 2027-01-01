package dev.opendrivedj.dj;

import android.app.Activity;
import android.content.Intent;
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
 * Zero-dependency native DJ & playback remote screen for OpenDriveDJ.
 * Uses existing {@link DjIntentParser}, {@link YouTubeApiClient} (when BYOK key is set),
 * {@link PlaybackRouter} (including Zero-Key search fallback), and {@link LyricsOverlayManager}.
 * Adds zero permissions, ports, or external dependencies.
 */
public class DjRemoteActivity extends Activity {
    private static final long REFRESH_INTERVAL_MS = 2000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger searchSeq = new AtomicInteger(0);

    private TextView trackStatusView;
    private TextView feedbackView;
    private EditText queryInput;
    private Button pickBtn;
    private Button playPauseBtn;
    private Button lyricsBtn;
    private LinearLayout candidatesContainer;
    private TextView candidatesHeader;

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
                if (isDestroyed() || isFinishing()) return;
                setFeedback(message, Color.rgb(148, 163, 184));
            });
        }

        @Override
        public void onPlaybackConfirmed(ActiveTrackContext track) {
            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                setFeedback(getString(R.string.fb_confirmed_fmt, formatTrackStatus(track)),
                        Color.rgb(74, 222, 128));
                refreshNowPlaying();
            });
        }
    };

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
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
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

        // Header row with Settings navigation
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = label(getString(R.string.remote_title), 22, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button settingsBtn = smallButton(getString(R.string.btn_settings), Color.rgb(30, 41, 59), v -> openSettings());
        header.addView(settingsBtn);
        root.addView(header);

        root.addView(label(getString(R.string.remote_subtitle),
                12, Color.rgb(148, 163, 184)));

        // Current track 1-line status card
        LinearLayout statusCard = darkCard(dp);
        LinearLayout.LayoutParams statusCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusCardLp.topMargin = (int) (14 * dp);

        trackStatusView = label(getString(R.string.status_no_active_track), 14, Color.rgb(241, 245, 249));
        trackStatusView.setSingleLine(true);
        trackStatusView.setEllipsize(TextUtils.TruncateAt.END);
        trackStatusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusCard.addView(trackStatusView);
        root.addView(statusCard, statusCardLp);

        // Text DJ input + Pick button
        root.addView(section(getString(R.string.section_dj_pick)));
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        queryInput = new EditText(this);
        queryInput.setHint(getString(R.string.hint_dj_input));
        queryInput.setHintTextColor(Color.rgb(100, 116, 139));
        queryInput.setTextColor(Color.rgb(241, 245, 249));
        queryInput.setSingleLine(true);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryInput.setBackgroundTintList(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_focused},
                        new int[]{}
                },
                new int[]{
                        Color.rgb(56, 189, 248),
                        Color.rgb(100, 116, 139)
                }));
        queryInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                onPickSubmitted();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.rightMargin = (int) (8 * dp);
        inputRow.addView(queryInput, inputLp);

        pickBtn = smallButton(getString(R.string.btn_pick), Color.rgb(14, 116, 144), v -> onPickSubmitted());
        inputRow.addView(pickBtn);
        root.addView(inputRow);

        feedbackView = label("", 12, Color.rgb(148, 163, 184));
        feedbackView.setPadding(0, (int) (6 * dp), 0, 0);
        root.addView(feedbackView);

        // Playback remote controls (4 buttons)
        root.addView(section(getString(R.string.section_playback_controls)));
        LinearLayout controlsRow1 = new LinearLayout(this);
        controlsRow1.setOrientation(LinearLayout.HORIZONTAL);

        Button prevBtn = controlButton(getString(R.string.btn_prev), v -> {
            boolean ok = PlaybackRouter.skipOrQueueFallback(this, false, playbackCallback);
            setFeedback(getString(ok ? R.string.fb_skipped_prev : R.string.fb_no_prev),
                    ok ? Color.rgb(148, 163, 184) : Color.rgb(251, 191, 36));
            scheduleQuickRefresh();
        });
        playPauseBtn = controlButton(getString(R.string.btn_play), v -> {
            PlaybackRouter.togglePlayPause(this);
            setFeedback(getString(R.string.fb_toggled_play_pause), Color.rgb(148, 163, 184));
            scheduleQuickRefresh();
        });
        Button nextBtn = controlButton(getString(R.string.btn_next), v -> {
            boolean ok = PlaybackRouter.skipOrQueueFallback(this, true, playbackCallback);
            setFeedback(getString(ok ? R.string.fb_skipped_next : R.string.fb_queue_empty_pick),
                    ok ? Color.rgb(148, 163, 184) : Color.rgb(251, 191, 36));
            scheduleQuickRefresh();
        });

        LinearLayout.LayoutParams ctrlLp1 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ctrlLp1.rightMargin = (int) (6 * dp);
        LinearLayout.LayoutParams ctrlLp2 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ctrlLp2.rightMargin = (int) (6 * dp);
        LinearLayout.LayoutParams ctrlLp3 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

        controlsRow1.addView(prevBtn, ctrlLp1);
        controlsRow1.addView(playPauseBtn, ctrlLp2);
        controlsRow1.addView(nextBtn, ctrlLp3);
        root.addView(controlsRow1);

        lyricsBtn = controlButton(getString(R.string.btn_lyrics_off), v -> toggleLyricsOverlay());
        LinearLayout.LayoutParams lyricsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lyricsLp.topMargin = (int) (8 * dp);
        root.addView(lyricsBtn, lyricsLp);

        // Candidate list section
        candidatesHeader = section(getString(R.string.section_candidates));
        candidatesHeader.setVisibility(View.GONE);
        root.addView(candidatesHeader);

        candidatesContainer = new LinearLayout(this);
        candidatesContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(candidatesContainer);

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
        refreshNowPlaying();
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
        mainHandler.removeCallbacks(refreshTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        searchExecutor.shutdownNow();
        super.onDestroy();
    }

    private void openSettings() {
        Intent intent = new Intent(this, SettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void onPickSubmitted() {
        String raw = queryInput.getText() == null ? "" : queryInput.getText().toString();
        String apiKey = SecureSettingsStore.getYouTubeApiKey(this);
        boolean hasKey = !apiKey.trim().isEmpty();
        DjRemoteActionPlanner.Action action = DjRemoteActionPlanner.plan(raw, hasKey);

        switch (action.type) {
            case EMPTY:
                setFeedback(getString(R.string.fb_enter_query), Color.rgb(251, 191, 36));
                break;
            case PAUSE:
                PlaybackRouter.setPlaying(this, false);
                setFeedback(getString(R.string.fb_paused), Color.rgb(148, 163, 184));
                scheduleQuickRefresh();
                break;
            case RESUME:
                PlaybackRouter.setPlaying(this, true);
                setFeedback(getString(R.string.fb_resumed), Color.rgb(148, 163, 184));
                scheduleQuickRefresh();
                break;
            case NEXT: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(this, true, playbackCallback);
                setFeedback(getString(ok ? R.string.fb_skipped_next : R.string.fb_queue_empty), Color.rgb(148, 163, 184));
                scheduleQuickRefresh();
                break;
            }
            case PREV: {
                boolean ok = PlaybackRouter.skipOrQueueFallback(this, false, playbackCallback);
                setFeedback(getString(ok ? R.string.fb_skipped_prev : R.string.fb_no_prev), Color.rgb(148, 163, 184));
                scheduleQuickRefresh();
                break;
            }
            case NOW_PLAYING:
                refreshNowPlaying();
                setFeedback(trackStatusView.getText().toString(), Color.rgb(124, 231, 255));
                break;
            case KARAOKE_OPEN:
                showLyricsForCurrentTrack();
                break;
            case KARAOKE_CLOSE:
                LyricsOverlayManager.hide(this);
                setFeedback(getString(R.string.fb_lyrics_hidden), Color.rgb(148, 163, 184));
                refreshLyricsButton();
                break;
            case STOP_VOICE:
                setFeedback(getString(R.string.fb_ready), Color.rgb(148, 163, 184));
                break;
            case ZERO_KEY_SEARCH: {
                clearCandidates();
                boolean launched = PlaybackRouter.playSearchIntent(this, action.query);
                if (launched) {
                    setFeedback(getString(R.string.fb_zero_key_opened_fmt, action.query),
                            Color.rgb(124, 231, 255));
                } else {
                    setFeedback(getString(R.string.fb_launch_search_failed), Color.rgb(248, 113, 113));
                }
                break;
            }
            case SEARCH_CANDIDATES:
                searchYouTubeCandidates(apiKey, action.query);
                break;
        }
    }

    private void searchYouTubeCandidates(String apiKey, String query) {
        int seq = searchSeq.incrementAndGet();
        pickBtn.setEnabled(false);
        setFeedback(getString(R.string.fb_searching_fmt, query), Color.rgb(124, 231, 255));

        searchExecutor.execute(() -> {
            List<YouTubeApiClient.SearchResult> rawResults = YouTubeApiClient.searchMusicVideos(
                    apiKey, query, null, YouTubeApiClient.DEFAULT_MAX_RESULTS);
            List<DjQueue.Item> items = new ArrayList<>();
            for (YouTubeApiClient.SearchResult r : rawResults) {
                items.add(r.toQueueItem());
            }
            List<DjQueue.Item> filtered = DjRemoteActionPlanner.filterCandidates(
                    items, YouTubeApiClient.DEFAULT_MAX_RESULTS);

            mainHandler.post(() -> {
                if (isDestroyed() || isFinishing() || seq != searchSeq.get()) {
                    return;
                }
                pickBtn.setEnabled(true);
                if (filtered.isEmpty()) {
                    clearCandidates();
                    setFeedback(getString(R.string.fb_no_candidates),
                            Color.rgb(251, 191, 36));
                    return;
                }
                renderCandidates(filtered);
                setFeedback(getString(R.string.fb_select_candidate_fmt, filtered.size()),
                        Color.rgb(74, 222, 128));
            });
        });
    }

    private void renderCandidates(List<DjQueue.Item> items) {
        currentCandidates = new ArrayList<>(items);
        candidatesContainer.removeAllViews();
        candidatesHeader.setVisibility(View.VISIBLE);
        float dp = getResources().getDisplayMetrics().density;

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
            lp.topMargin = (int) (8 * dp);
            candidatesContainer.addView(card, lp);
        }
    }

    private void clearCandidates() {
        currentCandidates = Collections.emptyList();
        candidatesContainer.removeAllViews();
        candidatesHeader.setVisibility(View.GONE);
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
        setFeedback(getString(R.string.fb_launching_fmt, selected.title), Color.rgb(124, 231, 255));
        scheduleQuickRefresh();
    }

    private void toggleLyricsOverlay() {
        if (LyricsOverlayManager.isShowing()) {
            LyricsOverlayManager.hide(this);
            setFeedback(getString(R.string.fb_lyrics_hidden), Color.rgb(148, 163, 184));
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
        setFeedback(getString(R.string.fb_lyrics_requested), Color.rgb(124, 231, 255));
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

    private void setFeedback(String text, int color) {
        feedbackView.setText(text == null ? "" : text);
        feedbackView.setTextColor(color);
        if (text != null && !text.isEmpty() && color == Color.rgb(248, 113, 113)) {
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        }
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

    private TextView section(String text) {
        TextView tv = label(text, 14, Color.rgb(124, 231, 255));
        tv.setPadding(0, (int) (14 * getResources().getDisplayMetrics().density), 0, 6);
        return tv;
    }

    private Button controlButton(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(30, 41, 59)));
        b.setOnClickListener(click);
        return b;
    }

    private Button smallButton(String text, int bgColor, View.OnClickListener click) {
        float dp = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(241, 245, 249));
        b.setBackgroundTintList(ColorStateList.valueOf(bgColor));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setMinHeight(0);
        b.setMinimumHeight((int) (38 * dp));
        b.setPadding((int) (14 * dp), (int) (4 * dp), (int) (14 * dp), (int) (4 * dp));
        b.setOnClickListener(click);
        return b;
    }
}

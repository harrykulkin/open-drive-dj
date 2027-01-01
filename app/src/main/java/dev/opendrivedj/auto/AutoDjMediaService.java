package dev.opendrivedj.auto;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.media.MediaBrowserService;
import android.view.KeyEvent;

import dev.opendrivedj.R;
import dev.opendrivedj.dj.DjOrchestrator;
import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.overlay.LyricsTracker;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android Auto MediaBrowserService hosting the hands-free voice DJ MediaSession.
 * Enforces strict voice state machine (IDLE -> LISTENING -> THINKING -> SPEAKING -> IDLE),
 * separates exclusive recording focus from ducked speech focus, and handles Android 14+
 * foreground service types (MEDIA_PLAYBACK / MICROPHONE).
 */
public class AutoDjMediaService extends MediaBrowserService {
    public static final String ACTION_START_VOICE = "dev.opendrivedj.action.START_VOICE";
    public static final String ACTION_STOP = "dev.opendrivedj.action.STOP";

    private static final String ROOT_ID = "root";
    private static final String ITEM_VOICE = "voice_dj";
    private static final String ITEM_LYRICS = "lyrics_overlay";
    private static final String CHANNEL_ID = "opendrivedj_voice";
    private static final int NOTIF_ID = 1002;

    private static final Set<String> ALLOWED_CLIENTS = new HashSet<>(Arrays.asList(
            "com.google.android.projection.gearhead",
            "com.google.android.gms",
            "com.google.android.googlequicksearchbox",
            "com.android.systemui",
            "com.android.bluetooth"
    ));

    public enum VoiceState {
        IDLE,
        LISTENING,
        THINKING,
        SPEAKING
    }

    private static volatile AutoDjMediaService live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ButtonGuard buttonGuard = new ButtonGuard();
    private final CarConnectionState carConnection = new CarConnectionState();
    private final TtsSpeaker tts = new TtsSpeaker();
    private VoiceInputController voiceInput;
    private MediaSession session;
    private AudioManager audioManager;
    private AudioFocusRequest focusListening;
    private AudioFocusRequest focusSpeaking;
    private volatile VoiceState voiceState = VoiceState.IDLE;
    private boolean carModeReceiverRegistered = false;

    private final BroadcastReceiver carModeExitReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && UiModeManager.ACTION_EXIT_CAR_MODE.equals(intent.getAction())) {
                carConnection.onCarModeExited();
            }
        }
    };

    private final SkipPress skipPress = new SkipPress(new SkipPress.Out() {
        @Override
        public void shortPress(boolean next) {
            if (!PlaybackRouter.skipOrQueueFallback(AutoDjMediaService.this, next, null)) {
                startVoiceSession();
            }
        }

        @Override
        public void longPress(boolean next) {
            startVoiceSession();
        }

        @Override
        public void later(Runnable r, long ms) {
            main.postDelayed(r, ms);
        }

        @Override
        public void cancel(Runnable r) {
            main.removeCallbacks(r);
        }
    });

    /** Mirrors the current lyric line into Android Auto's media subtitle when idle. */
    public static void updateIdleLyricSubtitle(String trackTitle, String lyricLine) {
        AutoDjMediaService s = live;
        if (s == null || lyricLine == null || lyricLine.trim().isEmpty()) return;
        s.main.post(() -> {
            if (s.session != null && s.voiceState == VoiceState.IDLE && s.carConnection.isConnected()) {
                s.updateMetadata(
                        trackTitle == null || trackTitle.isEmpty() ? "OpenDriveDJ" : trackTitle,
                        lyricLine.trim(),
                        PlaybackState.STATE_PAUSED);
            }
        });
    }

    public static VoiceState getVoiceState() {
        AutoDjMediaService s = live;
        return s == null ? VoiceState.IDLE : s.voiceState;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        live = this;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        voiceInput = new VoiceInputController(this);
        createNotificationChannel();

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        focusListening = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .build();
        focusSpeaking = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build();
        tts.init(this, attrs);
        tts.setSpeechRate(SecureSettingsStore.getTtsSpeechRate(this));
        tts.setPitch(SecureSettingsStore.getTtsPitch(this));
        tts.setOnDoneListener(id -> main.post(this::releaseFocusAndIdle));

        session = new MediaSession(this, "OpenDriveDJ");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                startVoiceSession();
            }

            @Override
            public void onPause() {
                stopVoiceSession();
            }

            @Override
            public void onSkipToNext() {
                if (!PlaybackRouter.skipOrQueueFallback(AutoDjMediaService.this, true, null)) {
                    startVoiceSession();
                }
            }

            @Override
            public void onSkipToPrevious() {
                PlaybackRouter.skipOrQueueFallback(AutoDjMediaService.this, false, null);
            }

            @Override
            public void onPlayFromMediaId(String mediaId, Bundle extras) {
                if (ITEM_LYRICS.equals(mediaId)) {
                    LyricsOverlayManager.show(AutoDjMediaService.this, "", "");
                } else {
                    startVoiceSession();
                }
            }

            @Override
            public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                KeyEvent ev = Build.VERSION.SDK_INT >= 33
                        ? mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class)
                        : mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (ev != null) {
                    int code = ev.getKeyCode();
                    if (code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                        skipPress.onKey(
                                code == KeyEvent.KEYCODE_MEDIA_NEXT,
                                ev.getAction() == KeyEvent.ACTION_DOWN ? SkipPress.DOWN : SkipPress.UP,
                                ev.getRepeatCount(),
                                (ev.getFlags() & KeyEvent.FLAG_LONG_PRESS) != 0,
                                SystemClock.uptimeMillis());
                        return true;
                    }
                }
                return super.onMediaButtonEvent(mediaButtonIntent);
            }
        });
        session.setActive(true);
        setSessionToken(session.getSessionToken());
        updateMetadata("OpenDriveDJ", getString(R.string.aa_ready_subtitle), PlaybackState.STATE_PAUSED);

        if (SecureSettingsStore.isAaLyricMirrorEnabled(this)) {
            LyricsTracker.start(this, "", "");
        }
        try {
            IntentFilter filter = new IntentFilter(UiModeManager.ACTION_EXIT_CAR_MODE);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(carModeExitReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(carModeExitReceiver, filter);
            }
            carModeReceiverRegistered = true;
        } catch (RuntimeException ignored) {
            carModeReceiverRegistered = false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundSafe(voiceState == VoiceState.LISTENING);
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopVoiceSession();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_START_VOICE.equals(action)) {
            startVoiceSession();
        }
        return START_STICKY;
    }

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        if (clientPackageName != null && (ALLOWED_CLIENTS.contains(clientPackageName)
                || clientPackageName.equals(getPackageName()))) {
            boolean gearheadConnected = carConnection.onClientConnected(clientPackageName);
            if (gearheadConnected && SecureSettingsStore.isAaLyricMirrorEnabled(this)) {
                LyricsTracker.start(this, "", "");
            }
            return new BrowserRoot(ROOT_ID, null);
        }
        return null;
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        if (ROOT_ID.equals(parentId)) {
            items.add(new MediaBrowser.MediaItem(
                    new MediaDescription.Builder()
                            .setMediaId(ITEM_VOICE)
                            .setTitle(getString(R.string.aa_item_voice_title))
                            .setSubtitle(getString(R.string.aa_item_voice_subtitle))
                            .build(),
                    MediaBrowser.MediaItem.FLAG_PLAYABLE));
            items.add(new MediaBrowser.MediaItem(
                    new MediaDescription.Builder()
                            .setMediaId(ITEM_LYRICS)
                            .setTitle(getString(R.string.aa_item_lyrics_title))
                            .setSubtitle(getString(R.string.aa_item_lyrics_subtitle))
                            .build(),
                    MediaBrowser.MediaItem.FLAG_PLAYABLE));
        }
        result.sendResult(items);
    }

    private boolean hasRecordAudioPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void startVoiceSession() {
        if (voiceState != VoiceState.IDLE) {
            return;
        }
        if (!hasRecordAudioPermission()) {
            updateMetadata("OpenDriveDJ", getString(R.string.aa_mic_required), PlaybackState.STATE_PAUSED);
            return;
        }
        if (!buttonGuard.mayClaim(SystemClock.uptimeMillis(), false)) {
            return;
        }
        buttonGuard.claimed(SystemClock.uptimeMillis());
        voiceState = VoiceState.LISTENING;
        startForegroundSafe(true);
        if (audioManager != null) {
            audioManager.requestAudioFocus(focusListening);
        }
        updateMetadata("OpenDriveDJ", getString(R.string.aa_listening), PlaybackState.STATE_PLAYING);
        voiceInput.startListening(new VoiceInputController.Callback() {
            @Override
            public void onFinalText(String text) {
                // VoiceInputController has already called SpeechRecognizer.destroy().
                if (audioManager != null) {
                    audioManager.abandonAudioFocusRequest(focusListening);
                }
                startForegroundSafe(false);
                if (text == null || text.trim().isEmpty()) {
                    releaseFocusAndIdle();
                    return;
                }
                voiceState = VoiceState.THINKING;
                updateMetadata("OpenDriveDJ", getString(R.string.aa_thinking), PlaybackState.STATE_PLAYING);
                worker.execute(() -> {
                    DjOrchestrator.Outcome outcome = DjOrchestrator.handleUtterance(AutoDjMediaService.this, text);
                    main.post(() -> {
                        if (voiceState != VoiceState.THINKING) {
                            return;
                        }
                        if (SecureSettingsStore.isAaAnnounceTrackEnabled(AutoDjMediaService.this) && tts.isReady()) {
                            voiceState = VoiceState.SPEAKING;
                            if (audioManager != null) {
                                audioManager.requestAudioFocus(focusSpeaking);
                            }
                            tts.setSpeechRate(SecureSettingsStore.getTtsSpeechRate(AutoDjMediaService.this));
                            tts.setPitch(SecureSettingsStore.getTtsPitch(AutoDjMediaService.this));
                            updateMetadata("OpenDriveDJ", outcome.spokenReply, PlaybackState.STATE_PLAYING);
                            String id = tts.speak(outcome.spokenReply);
                            if (id == null) {
                                releaseFocusAndIdle();
                            }
                        } else {
                            updateMetadata("OpenDriveDJ", outcome.spokenReply, PlaybackState.STATE_PLAYING);
                            releaseFocusAndIdle();
                        }
                    });
                });
            }

            @Override
            public void onError(int errorCode) {
                releaseFocusAndIdle();
            }
        });
    }

    private void stopVoiceSession() {
        voiceInput.stop();
        tts.stop();
        releaseFocusAndIdle();
    }

    private void releaseFocusAndIdle() {
        voiceState = VoiceState.IDLE;
        startForegroundSafe(false);
        if (audioManager != null) {
            audioManager.abandonAudioFocusRequest(focusListening);
            audioManager.abandonAudioFocusRequest(focusSpeaking);
        }
        updateMetadata("OpenDriveDJ", getString(R.string.aa_ready_subtitle), PlaybackState.STATE_PAUSED);
    }

    private void updateMetadata(String title, String subtitle, int state) {
        if (session == null) return;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .build());
        long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, 0L, 1.0f)
                .build());
    }

    private void startForegroundSafe(boolean includeMicrophone) {
        String contentText = getString(includeMicrophone ? R.string.notif_text_listening : R.string.notif_text_ready);
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("OpenDriveDJ")
                .setContentText(contentText)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 30) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
            if (includeMicrophone && hasRecordAudioPermission()) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            try {
                startForeground(NOTIF_ID, n, fgsType);
            } catch (SecurityException ignored) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            }
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(getString(R.string.notif_channel_desc));
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public void onDestroy() {
        live = null;
        carConnection.onServiceDestroyed();
        if (carModeReceiverRegistered) {
            try {
                unregisterReceiver(carModeExitReceiver);
            } catch (RuntimeException ignored) {
                // already unregistered
            }
            carModeReceiverRegistered = false;
        }
        if (!LyricsOverlayManager.isShowing()) {
            LyricsTracker.stop();
        }
        voiceInput.stop();
        tts.shutdown();
        worker.shutdownNow();
        if (session != null) {
            session.release();
        }
        super.onDestroy();
    }
}

package dev.opendrivedj.auto;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Android SpeechRecognizer controller wired with {@link SttEndpointPolicy} smart endpointing.
 * Always destroys the underlying {@link SpeechRecognizer} before delivering final/error callbacks
 * so TTS never overlaps with an active recognition session.
 */
public final class VoiceInputController {
    public interface Callback {
        void onFinalText(String text);
        void onError(int errorCode);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private Callback callback;
    private boolean listening;
    private long speechStartMs;
    private long lastPartialChangeMs;
    private String lastPartial = "";
    private boolean committed;

    private final Runnable endpointTick = new Runnable() {
        @Override
        public void run() {
            if (!listening || committed) return;
            long now = SystemClock.elapsedRealtime();
            if (SttEndpointPolicy.shouldCommitPartial(lastPartial, speechStartMs, lastPartialChangeMs, now)) {
                commitText(lastPartial);
                return;
            }
            main.postDelayed(this, 250L);
        }
    };

    public VoiceInputController(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public void startListening(Callback cb) {
        stop();
        this.callback = cb;
        this.committed = false;
        this.lastPartial = "";
        this.speechStartMs = 0L;
        this.lastPartialChangeMs = 0L;

        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            if (cb != null) cb.onError(SpeechRecognizer.ERROR_AUDIO);
            return;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { }
            @Override public void onBeginningOfSpeech() {
                speechStartMs = SystemClock.elapsedRealtime();
            }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() {
                main.postDelayed(() -> {
                    if (!committed && !lastPartial.isEmpty()) {
                        commitText(lastPartial);
                    }
                }, SttEndpointPolicy.POST_EOS_FINALIZE_TIMEOUT_MS);
            }
            @Override public void onError(int error) {
                if (committed) return;
                committed = true;
                Callback cbRef = callback;
                callback = null;
                destroyRecognizer();
                if (cbRef != null) {
                    cbRef.onError(error);
                }
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String text = (list != null && !list.isEmpty()) ? list.get(0) : lastPartial;
                commitText(text);
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null && !list.isEmpty()) {
                    String p = list.get(0) == null ? "" : list.get(0).trim();
                    if (!p.isEmpty() && !p.equals(lastPartial)) {
                        long now = SystemClock.elapsedRealtime();
                        if (speechStartMs == 0L) speechStartMs = now;
                        lastPartial = p;
                        lastPartialChangeMs = now;
                    }
                }
            }
            @Override public void onEvent(int eventType, Bundle params) { }
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        String langTag = resolveLanguageTag(
                SecureSettingsStore.getSpeechLanguageTag(ctx),
                Locale.getDefault());
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        listening = true;
        recognizer.startListening(intent);
        main.postDelayed(endpointTick, 250L);
    }

    /**
     * Resolves the BCP-47 tag for SpeechRecognizer.
     * Uses an explicit configured override when present, otherwise follows device locale.
     */
    public static String resolveLanguageTag(String configuredTag, Locale deviceLocale) {
        if (configuredTag != null && !configuredTag.trim().isEmpty()) {
            return configuredTag.trim();
        }
        Locale loc = deviceLocale == null ? Locale.US : deviceLocale;
        String lang = loc.getLanguage();
        if ("ko".equalsIgnoreCase(lang) && loc.getCountry().isEmpty()) {
            return "ko-KR";
        }
        String tag = loc.toLanguageTag();
        if (tag == null || tag.isEmpty() || "und".equalsIgnoreCase(tag)) {
            return "en-US";
        }
        return tag;
    }

    private void commitText(String text) {
        if (committed) return;
        committed = true;
        Callback cbRef = callback;
        callback = null;
        // Destroy recognizer completely BEFORE delivering text to avoid TTS audio overlap.
        destroyRecognizer();
        if (cbRef != null) {
            cbRef.onFinalText(text == null ? "" : text.trim());
        }
    }

    private void destroyRecognizer() {
        listening = false;
        main.removeCallbacks(endpointTick);
        if (recognizer != null) {
            try {
                recognizer.stopListening();
            } catch (RuntimeException ignored) {
                // ignore
            }
            try {
                recognizer.cancel();
            } catch (RuntimeException ignored) {
                // ignore
            }
            try {
                recognizer.destroy();
            } catch (RuntimeException ignored) {
                // ignore
            }
            recognizer = null;
        }
    }

    public void stop() {
        committed = true;
        callback = null;
        destroyRecognizer();
    }
}

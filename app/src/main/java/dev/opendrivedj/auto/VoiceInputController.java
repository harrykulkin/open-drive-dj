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

import java.util.ArrayList;
import java.util.Locale;

/**
 * Android SpeechRecognizer controller wired with {@link SttEndpointPolicy} smart endpointing.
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
        this.callback = cb;
        this.committed = false;
        this.lastPartial = "";
        this.speechStartMs = 0L;
        this.lastPartialChangeMs = 0L;
        stop();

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
                listening = false;
                main.removeCallbacks(endpointTick);
                if (!committed && callback != null) {
                    callback.onError(error);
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
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        listening = true;
        recognizer.startListening(intent);
        main.postDelayed(endpointTick, 250L);
    }

    private void commitText(String text) {
        if (committed) return;
        committed = true;
        listening = false;
        main.removeCallbacks(endpointTick);
        if (recognizer != null) {
            try {
                recognizer.stopListening();
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
        if (callback != null) {
            callback.onFinalText(text == null ? "" : text.trim());
        }
    }

    public void stop() {
        listening = false;
        main.removeCallbacks(endpointTick);
        if (recognizer != null) {
            try {
                recognizer.destroy();
            } catch (RuntimeException ignored) {
                // ignore
            }
            recognizer = null;
        }
    }
}

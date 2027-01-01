package dev.opendrivedj.auto;

import android.content.Context;
import android.media.AudioAttributes;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;
import java.util.UUID;

/**
 * Lightweight Android TextToSpeech wrapper using assistant speech audio attributes.
 */
public final class TtsSpeaker {
    public interface OnDoneListener {
        void onDone(String utteranceId);
    }

    private TextToSpeech tts;
    private volatile boolean ready;
    private volatile OnDoneListener listener;

    public void init(Context ctx, AudioAttributes attrs) {
        if (tts != null) return;
        tts = new TextToSpeech(ctx.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                tts.setAudioAttributes(attrs);
                tts.setLanguage(Locale.getDefault());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        // no-op
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        OnDoneListener l = listener;
                        if (l != null) l.onDone(utteranceId);
                    }

                    @Override
                    public void onError(String utteranceId) {
                        OnDoneListener l = listener;
                        if (l != null) l.onDone(utteranceId);
                    }
                });
                ready = true;
            }
        });
    }

    public void setOnDoneListener(OnDoneListener l) {
        this.listener = l;
    }

    public boolean isReady() {
        return ready;
    }

    public String speak(String text) {
        if (!ready || tts == null || text == null || text.trim().isEmpty()) {
            return null;
        }
        String id = "dj-" + UUID.randomUUID();
        tts.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, id);
        return id;
    }

    public void stop() {
        if (tts != null) {
            tts.stop();
        }
    }

    public void shutdown() {
        ready = false;
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
    }
}

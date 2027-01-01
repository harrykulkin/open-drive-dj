package dev.opendrivedj.auto;

import android.content.Context;
import android.media.AudioAttributes;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Android TextToSpeech wrapper preferring high-quality Neural/Network voices for the active locale,
 * configurable speech rate & pitch, plus an optional BYOK TTS extension slot.
 */
public final class TtsSpeaker {
    public interface OnDoneListener {
        void onDone(String utteranceId);
    }

    /** Optional extension slot for BYOK cloud TTS (e.g. OpenAI-compatible /audio/speech). */
    public interface ByokTtsProvider {
        boolean speakAsync(String text, OnDoneListener onDone);
    }

    private TextToSpeech tts;
    private volatile boolean ready;
    private volatile OnDoneListener listener;
    private volatile float speechRate = 1.0f;
    private volatile float pitch = 1.0f;
    private volatile ByokTtsProvider byokProvider;

    public void init(Context ctx, AudioAttributes attrs) {
        if (tts != null) return;
        tts = new TextToSpeech(ctx.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                tts.setAudioAttributes(attrs);
                Locale loc = Locale.getDefault();
                tts.setLanguage(loc);
                selectBestVoice(tts, loc);
                tts.setSpeechRate(speechRate);
                tts.setPitch(pitch);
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

    private static void selectBestVoice(TextToSpeech engine, Locale locale) {
        try {
            Set<Voice> voices = engine.getVoices();
            if (voices == null || voices.isEmpty()) return;
            Voice best = null;
            int bestScore = Integer.MIN_VALUE;
            String lang = locale.getLanguage();
            for (Voice v : voices) {
                if (v == null || v.getLocale() == null) continue;
                if (!lang.equalsIgnoreCase(v.getLocale().getLanguage())) continue;
                int score = v.getQuality();
                String name = v.getName() == null ? "" : v.getName().toLowerCase(Locale.ROOT);
                if (v.isNetworkConnectionRequired()) score += 50;
                if (name.contains("neural") || name.contains("wavenet")
                        || name.contains("natural") || name.contains("network")) {
                    score += 100;
                }
                if (locale.getCountry().equalsIgnoreCase(v.getLocale().getCountry())) {
                    score += 40;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = v;
                }
            }
            if (best != null) {
                engine.setVoice(best);
            }
        } catch (RuntimeException ignored) {
            // Keep default engine voice
        }
    }

    public void setSpeechRate(float rate) {
        this.speechRate = Math.max(0.5f, Math.min(2.0f, rate));
        if (ready && tts != null) {
            tts.setSpeechRate(this.speechRate);
        }
    }

    public void setPitch(float newPitch) {
        this.pitch = Math.max(0.5f, Math.min(2.0f, newPitch));
        if (ready && tts != null) {
            tts.setPitch(this.pitch);
        }
    }

    public void setByokProvider(ByokTtsProvider provider) {
        this.byokProvider = provider;
    }

    public void setOnDoneListener(OnDoneListener l) {
        this.listener = l;
    }

    public boolean isReady() {
        return ready || byokProvider != null;
    }

    public String speak(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String clean = text.trim();
        ByokTtsProvider ext = byokProvider;
        if (ext != null && ext.speakAsync(clean, listener)) {
            return "byok-" + UUID.randomUUID();
        }
        if (!ready || tts == null) {
            return null;
        }
        tts.setSpeechRate(speechRate);
        tts.setPitch(pitch);
        String id = "dj-" + UUID.randomUUID();
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id);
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

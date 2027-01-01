package dev.opendrivedj.settings;

import android.content.Context;
import android.content.SharedPreferences;

import dev.opendrivedj.playback.PlayerTarget;

/**
 * Local settings store. All BYOK API keys are encrypted at rest via {@link KeyStoreCipher}
 * (AndroidKeyStore AES-256-GCM) and never written in plaintext or included in backups.
 */
public final class SecureSettingsStore {
    private static final String PREFS = "opendrivedj_settings";
    private static final String KEY_YOUTUBE_API = "enc_youtube_api_key";
    private static final String KEY_LLM_API = "enc_llm_api_key";
    private static final String KEY_LLM_PROVIDER = "llm_provider";
    private static final String KEY_LLM_BASE_URL = "llm_base_url";
    private static final String KEY_LLM_MODEL = "llm_model";
    private static final String KEY_PLAYER_TARGET = "player_target";
    private static final String KEY_OVERLAY_MODE = "overlay_mode";
    private static final String KEY_AA_LYRIC_MIRROR = "aa_lyric_mirror";
    private static final String KEY_AA_AUTO_OVERLAY = "aa_auto_overlay";
    private static final String KEY_AA_ANNOUNCE_TRACK = "aa_announce_track";
    private static final String KEY_FALLBACK_LYRICS = "optin_fallback_lyrics_providers";
    private static final String KEY_COMMENT_TRACKLIST = "optin_comment_tracklist";
    private static final String KEY_MINIBAR_Y_DP = "minibar_offset_y_dp";
    private static final String KEY_TTS_RATE = "tts_speech_rate";
    private static final String KEY_TTS_PITCH = "tts_pitch";
    private static final String KEY_TTS_BYOK_ENDPOINT = "tts_byok_endpoint";
    private static final String KEY_TTS_BYOK_API = "enc_tts_byok_api_key";
    private static final String KEY_SPEECH_LANG_TAG = "speech_language_tag";

    public static final int DEFAULT_MINIBAR_OFFSET_Y_DP = 152;

    public enum OverlayMode {
        OFF,
        MINI,
        FULLSCREEN;

        public static OverlayMode fromStorage(String value) {
            if (value == null) return FULLSCREEN;
            for (OverlayMode m : values()) {
                if (m.name().equalsIgnoreCase(value.trim())) {
                    return m;
                }
            }
            return FULLSCREEN;
        }
    }

    public enum LlmProvider {
        NONE,
        OPENAI_COMPAT,
        GEMINI_REST;

        public static LlmProvider fromStorage(String value) {
            if (value == null) return NONE;
            for (LlmProvider p : values()) {
                if (p.name().equalsIgnoreCase(value.trim())) {
                    return p;
                }
            }
            return NONE;
        }
    }

    private SecureSettingsStore() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getYouTubeApiKey(Context ctx) {
        return KeyStoreCipher.decrypt(prefs(ctx).getString(KEY_YOUTUBE_API, ""));
    }

    public static void setYouTubeApiKey(Context ctx, String key) {
        String enc = (key == null || key.trim().isEmpty()) ? "" : KeyStoreCipher.encrypt(key.trim());
        prefs(ctx).edit().putString(KEY_YOUTUBE_API, enc).apply();
    }

    public static String getLlmApiKey(Context ctx) {
        return KeyStoreCipher.decrypt(prefs(ctx).getString(KEY_LLM_API, ""));
    }

    public static void setLlmApiKey(Context ctx, String key) {
        String enc = (key == null || key.trim().isEmpty()) ? "" : KeyStoreCipher.encrypt(key.trim());
        prefs(ctx).edit().putString(KEY_LLM_API, enc).apply();
    }

    public static LlmProvider getLlmProvider(Context ctx) {
        return LlmProvider.fromStorage(prefs(ctx).getString(KEY_LLM_PROVIDER, LlmProvider.NONE.name()));
    }

    public static void setLlmProvider(Context ctx, LlmProvider provider) {
        prefs(ctx).edit().putString(KEY_LLM_PROVIDER, (provider == null ? LlmProvider.NONE : provider).name()).apply();
    }

    public static String getLlmBaseUrl(Context ctx) {
        return prefs(ctx).getString(KEY_LLM_BASE_URL, "https://api.openai.com/v1");
    }

    public static void setLlmBaseUrl(Context ctx, String url) {
        prefs(ctx).edit().putString(KEY_LLM_BASE_URL, url == null ? "" : url.trim()).apply();
    }

    public static String getLlmModel(Context ctx) {
        return prefs(ctx).getString(KEY_LLM_MODEL, "gpt-4o-mini");
    }

    public static void setLlmModel(Context ctx, String model) {
        prefs(ctx).edit().putString(KEY_LLM_MODEL, model == null ? "" : model.trim()).apply();
    }

    public static PlayerTarget getPlayerTarget(Context ctx) {
        return PlayerTarget.fromStorage(prefs(ctx).getString(KEY_PLAYER_TARGET, PlayerTarget.BRAVE.name()));
    }

    public static void setPlayerTarget(Context ctx, PlayerTarget target) {
        prefs(ctx).edit().putString(KEY_PLAYER_TARGET, (target == null ? PlayerTarget.BRAVE : target).name()).apply();
    }

    public static OverlayMode getOverlayMode(Context ctx) {
        return OverlayMode.fromStorage(prefs(ctx).getString(KEY_OVERLAY_MODE, OverlayMode.FULLSCREEN.name()));
    }

    public static void setOverlayMode(Context ctx, OverlayMode mode) {
        prefs(ctx).edit().putString(KEY_OVERLAY_MODE, (mode == null ? OverlayMode.FULLSCREEN : mode).name()).apply();
    }

    public static boolean isAaLyricMirrorEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AA_LYRIC_MIRROR, true);
    }

    public static void setAaLyricMirrorEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AA_LYRIC_MIRROR, enabled).apply();
    }

    public static boolean isAaAutoOverlayEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AA_AUTO_OVERLAY, true);
    }

    public static void setAaAutoOverlayEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AA_AUTO_OVERLAY, enabled).apply();
    }

    public static boolean isAaAnnounceTrackEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AA_ANNOUNCE_TRACK, true);
    }

    public static void setAaAnnounceTrackEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AA_ANNOUNCE_TRACK, enabled).apply();
    }

    /** Opt-in fallback lyrics providers (NetEase / QQ). Default OFF for privacy. */
    public static boolean isFallbackLyricsProvidersEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_FALLBACK_LYRICS, false);
    }

    public static void setFallbackLyricsProvidersEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_FALLBACK_LYRICS, enabled).apply();
    }

    /** Opt-in comment tracklist parser for compilation videos. Default OFF. */
    public static boolean isCommentTracklistEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_COMMENT_TRACKLIST, false);
    }

    public static void setCommentTracklistEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_COMMENT_TRACKLIST, enabled).apply();
    }

    public static int getMiniBarOffsetYDp(Context ctx) {
        return prefs(ctx).getInt(KEY_MINIBAR_Y_DP, DEFAULT_MINIBAR_OFFSET_Y_DP);
    }

    public static void setMiniBarOffsetYDp(Context ctx, int offsetYDp) {
        int clamped = Math.max(24, Math.min(600, offsetYDp));
        prefs(ctx).edit().putInt(KEY_MINIBAR_Y_DP, clamped).apply();
    }

    public static float getTtsSpeechRate(Context ctx) {
        return prefs(ctx).getFloat(KEY_TTS_RATE, 1.0f);
    }

    public static void setTtsSpeechRate(Context ctx, float rate) {
        float clamped = Math.max(0.5f, Math.min(2.0f, rate));
        prefs(ctx).edit().putFloat(KEY_TTS_RATE, clamped).apply();
    }

    public static float getTtsPitch(Context ctx) {
        return prefs(ctx).getFloat(KEY_TTS_PITCH, 1.0f);
    }

    public static void setTtsPitch(Context ctx, float pitch) {
        float clamped = Math.max(0.5f, Math.min(2.0f, pitch));
        prefs(ctx).edit().putFloat(KEY_TTS_PITCH, clamped).apply();
    }

    public static String getTtsByokEndpoint(Context ctx) {
        return prefs(ctx).getString(KEY_TTS_BYOK_ENDPOINT, "");
    }

    public static void setTtsByokEndpoint(Context ctx, String endpoint) {
        prefs(ctx).edit().putString(KEY_TTS_BYOK_ENDPOINT, endpoint == null ? "" : endpoint.trim()).apply();
    }

    public static String getTtsByokApiKey(Context ctx) {
        return KeyStoreCipher.decrypt(prefs(ctx).getString(KEY_TTS_BYOK_API, ""));
    }

    public static void setTtsByokApiKey(Context ctx, String key) {
        String enc = (key == null || key.trim().isEmpty()) ? "" : KeyStoreCipher.encrypt(key.trim());
        prefs(ctx).edit().putString(KEY_TTS_BYOK_API, enc).apply();
    }

    /** Optional BCP-47 speech recognition language override (empty = follow device locale). */
    public static String getSpeechLanguageTag(Context ctx) {
        return prefs(ctx).getString(KEY_SPEECH_LANG_TAG, "");
    }

    public static void setSpeechLanguageTag(Context ctx, String tag) {
        prefs(ctx).edit().putString(KEY_SPEECH_LANG_TAG, tag == null ? "" : tag.trim()).apply();
    }
}

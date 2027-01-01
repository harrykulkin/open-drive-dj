package dev.opendrivedj;

import android.speech.tts.TextToSpeech;
import dev.opendrivedj.auto.TtsSpeaker;
import dev.opendrivedj.auto.VoiceInputController;
import org.junit.Test;

import java.util.Locale;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class LocaleSupportTest {
    public static void runAll() {
        resolvesSttLanguageTag();
        resolvesTtsLocaleAndUnavailableCodes();
    }

    @Test
    public void testResolvesSttLanguageTag() {
        resolvesSttLanguageTag();
    }

    @Test
    public void testResolvesTtsLocaleAndUnavailableCodes() {
        resolvesTtsLocaleAndUnavailableCodes();
    }

    public static void resolvesSttLanguageTag() {
        assertEquals("ko-KR",
                VoiceInputController.resolveLanguageTag("", Locale.KOREA), "device ko-KR");
        assertEquals("ko-KR",
                VoiceInputController.resolveLanguageTag(null, Locale.KOREAN), "bare ko normalizes to ko-KR");
        assertEquals("en-US",
                VoiceInputController.resolveLanguageTag(" en-US ", Locale.KOREA), "explicit setting overrides device");
        assertEquals("ja-JP",
                VoiceInputController.resolveLanguageTag("", Locale.JAPAN), "device ja-JP");
        assertEquals("en-US",
                VoiceInputController.resolveLanguageTag("", null), "null locale falls back to en-US");
    }

    public static void resolvesTtsLocaleAndUnavailableCodes() {
        assertEquals(Locale.KOREA,
                TtsSpeaker.resolveTtsLocale(Locale.KOREAN), "bare Korean selects Korea");
        assertEquals(Locale.KOREA,
                TtsSpeaker.resolveTtsLocale(Locale.KOREA), "ko-KR selects Korea");
        assertEquals(Locale.US,
                TtsSpeaker.resolveTtsLocale(Locale.US), "en-US preserved");
        assertEquals(Locale.US,
                TtsSpeaker.resolveTtsLocale(null), "null locale defaults to US");
        assertTrue(TtsSpeaker.isLanguageUnavailable(TextToSpeech.LANG_MISSING_DATA), "missing data unavailable");
        assertTrue(TtsSpeaker.isLanguageUnavailable(TextToSpeech.LANG_NOT_SUPPORTED), "not supported unavailable");
        assertTrue(!TtsSpeaker.isLanguageUnavailable(TextToSpeech.LANG_AVAILABLE), "available is not unavailable");
    }
}

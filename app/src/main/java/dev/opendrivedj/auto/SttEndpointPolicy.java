package dev.opendrivedj.auto;

import java.util.regex.Pattern;

/**
 * Pure-JVM driving voice endpointing & DJ/karaoke intent policy.
 * News/briefing intents have been intentionally removed for OpenDriveDJ.
 */
public final class SttEndpointPolicy {
    public static final long NO_SPEECH_TIMEOUT_MS = 8_000L;
    public static final long CARRY_NO_SPEECH_TIMEOUT_MS = 2_800L;
    public static final long MIN_SPEECH_BEFORE_COMMIT_MS = 900L;
    public static final long COMPLETE_STABLE_SILENCE_MS = 1_500L;
    public static final long UNFINISHED_STABLE_SILENCE_MS = 2_400L;
    public static final long POST_EOS_FINALIZE_TIMEOUT_MS = 3_500L;
    public static final int MAX_CARRY_COUNT = 2;

    private static final String[] CONTROL_WORDS = {
            "종료", "그만", "멈춰", "대화종료", "대화그만", "끝", "대화끝",
            "다시", "다시말해줘", "다시읽어줘", "뭐라고", "다시한번",
            "새대화", "초기화", "처음부터",
            "가사켜", "가사꺼", "가사닫아", "가사보여줘",
            "stop", "pause", "resume", "next", "skip", "previous", "cancel"
    };

    private static final String[] UNFINISHED_ENDINGS = {
            "는데", "은데", "인데", "니까", "으니까", "지만", "하지만",
            "그리고", "그래서", "그러니까", "그런데", "근데", "그러면", "아니면",
            "있잖아", "저기", "그게", "and", "but", "so", "because"
    };

    private static final Pattern MUSIC_REQUEST_RE = Pattern.compile(
            "(?:노래|음악|곡|유튜브|브레이브|디제이|\\bdj\\b|선곡|추천곡|플레이리스트|신나는|잔잔한|발라드|팝송|재즈|클래식|힙합|music|song|track|playlist)"
                    + ".*(?:틀어|재생|들려|켜|찾아|추천|바꿔|넘겨|멈춰|꺼|중지|일시정지|스킵|다시|play|pause|resume|skip|next|prev)"
                    + "|^play\\s+.+"
                    + "|^(?:다음\\s*(?:곡|노래)|이전\\s*(?:곡|노래)|스킵|노래\\s*넘겨|곡\\s*넘겨|노래\\s*멈춰|음악\\s*멈춰|노래\\s*꺼|음악\\s*꺼|계속\\s*틀어|다시\\s*틀어|이어서\\s*재생|next|skip|pause|resume)$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern KARAOKE_OPEN_RE = Pattern.compile(
            "(?i)(?:가사|가라오케|lyrics?|karaoke).*(?:띄워|보여|켜|열어|창|화면|show|open|on)"
                    + "|(?:show|open)\\s+(?:lyrics?|karaoke)"
    );

    private static final Pattern KARAOKE_CLOSE_RE = Pattern.compile(
            "(?i)(?:가사|가라오케|lyrics?|karaoke).*(?:꺼|닫아|숨겨|내려|그만|종료|close|hide|off)"
                    + "|(?:close|hide|turn\\s+off)\\s+(?:lyrics?|karaoke)"
    );

    private SttEndpointPolicy() {
    }

    public static boolean isControlWord(String text) {
        if (text == null) return false;
        String norm = text.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s.?!~。？！]+", "");
        for (String c : CONTROL_WORDS) {
            if (norm.equals(c)) return true;
        }
        return false;
    }

    public static boolean looksUnfinished(String text) {
        if (text == null) return false;
        String t = text.trim().replaceAll("[\\s.,?!~。？！]+$", "").toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || isControlWord(t)) return false;
        if ("음".equals(t) || "어".equals(t) || t.endsWith(" 음") || t.endsWith(" 어")) {
            return true;
        }
        for (String e : UNFINISHED_ENDINGS) {
            if (t.endsWith(e)) {
                return true;
            }
        }
        return false;
    }

    public static boolean shouldCommitPartial(String partial, long speechStartMs, long lastPartialChangeMs, long nowMs) {
        if (partial == null || partial.trim().isEmpty()) {
            return false;
        }
        if (speechStartMs <= 0L || lastPartialChangeMs <= 0L) {
            return false;
        }
        if (nowMs - speechStartMs < MIN_SPEECH_BEFORE_COMMIT_MS) {
            return false;
        }
        long threshold = looksUnfinished(partial) ? UNFINISHED_STABLE_SILENCE_MS : COMPLETE_STABLE_SILENCE_MS;
        return (nowMs - lastPartialChangeMs) >= threshold;
    }

    public static boolean isMusicRequest(String text) {
        if (text == null) return false;
        String t = text.trim();
        return !t.isEmpty() && MUSIC_REQUEST_RE.matcher(t).find();
    }

    public static boolean isKaraokeOpenRequest(String text) {
        return text != null && KARAOKE_OPEN_RE.matcher(text.trim()).find();
    }

    public static boolean isKaraokeCloseRequest(String text) {
        return text != null && KARAOKE_CLOSE_RE.matcher(text.trim()).find();
    }
}

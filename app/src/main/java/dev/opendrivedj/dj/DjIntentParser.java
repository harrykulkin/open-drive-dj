package dev.opendrivedj.dj;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure-JVM deterministic parser for voice DJ commands (English & Korean).
 * News/briefing intents are intentionally excluded from OpenDriveDJ.
 */
public final class DjIntentParser {
    public enum Type {
        PLAY_QUERY,
        PAUSE,
        RESUME,
        NEXT,
        PREV,
        NOW_PLAYING,
        KARAOKE_OPEN,
        KARAOKE_CLOSE,
        STOP_VOICE,
        UNKNOWN
    }

    public static final class Intent {
        public final Type type;
        public final String query;

        public Intent(Type type, String query) {
            this.type = type;
            this.query = query == null ? "" : query.trim();
        }
    }

    private static final Pattern PAUSE_RE = Pattern.compile(
            "(?i)^(?:pause|stop music|노래\\s*멈춰|음악\\s*멈춰|노래\\s*꺼|음악\\s*꺼|일시\\s*정지|정지|멈춰\\s*줘|멈춰)$");
    private static final Pattern RESUME_RE = Pattern.compile(
            "(?i)^(?:resume|continue|계속\\s*틀어|다시\\s*틀어|이어서\\s*재생|재생)$");
    private static final Pattern NEXT_RE = Pattern.compile(
            "(?i)^(?:next|next song|skip|다음\\s*(?:곡|노래)|스킵|노래\\s*넘겨|곡\\s*넘겨)$");
    private static final Pattern PREV_RE = Pattern.compile(
            "(?i)^(?:prev|previous|previous song|이전\\s*(?:곡|노래))$");
    private static final Pattern STOP_VOICE_RE = Pattern.compile(
            "(?i)^(?:bye|exit|cancel|종료|그만|대화\\s*종료|대화\\s*그만|끝)$");
    private static final Pattern KARAOKE_OPEN_RE = Pattern.compile(
            "(?i)(?:lyrics?|karaoke|가사|가라오케).*(?:open|show|on|띄워|보여|켜|열어|창|화면)"
                    + "|(?:show|open)\\s+(?:lyrics?|karaoke)|^(?:가사\\s*켜|가사\\s*보여줘)$");
    private static final Pattern KARAOKE_CLOSE_RE = Pattern.compile(
            "(?i)(?:lyrics?|karaoke|가사|가라오케).*(?:close|hide|off|꺼|닫아|숨겨|내려|그만|종료)"
                    + "|(?:close|hide|turn\\s+off)\\s+(?:lyrics?|karaoke)");
    private static final Pattern NOW_PLAYING_RE = Pattern.compile(
            "(?i)(?:what song|what's playing|who sings|now playing)"
                    + "|(?<![가-힣])(?:지금|이|방금|나오는|흘러나오는)\\s*(?:노래|곡|음악|가수)[^\\n]*(?:뭐|뭔|무슨|누구|제목)"
                    + "|(?<![가-힣])무슨\\s*(?:노래|곡)|(?<![가-힣])(?:노래|곡)\\s*제목");
    private static final Pattern PLAY_VERB_RE = Pattern.compile(
            "(?i)(?:\\bplay\\b|틀어\\s*줘|틀어줄래|틀어|재생해\\s*줘|재생해|재생|들려\\s*줘|들려|추천해\\s*줘|추천)");

    private DjIntentParser() {
    }

    public static Intent parse(String raw) {
        if (raw == null) {
            return new Intent(Type.UNKNOWN, "");
        }
        String t = raw.trim().replaceAll("[.?!~。？！]+$", "").trim();
        if (t.isEmpty()) {
            return new Intent(Type.UNKNOWN, "");
        }
        if (PAUSE_RE.matcher(t).matches()) return new Intent(Type.PAUSE, "");
        if (RESUME_RE.matcher(t).matches()) return new Intent(Type.RESUME, "");
        if (NEXT_RE.matcher(t).matches()) return new Intent(Type.NEXT, "");
        if (PREV_RE.matcher(t).matches()) return new Intent(Type.PREV, "");
        if (STOP_VOICE_RE.matcher(t).matches()) return new Intent(Type.STOP_VOICE, "");
        if (KARAOKE_OPEN_RE.matcher(t).find()) return new Intent(Type.KARAOKE_OPEN, "");
        if (KARAOKE_CLOSE_RE.matcher(t).find()) return new Intent(Type.KARAOKE_CLOSE, "");
        if (NOW_PLAYING_RE.matcher(t).find() && !PLAY_VERB_RE.matcher(t).find()) {
            return new Intent(Type.NOW_PLAYING, "");
        }
        if (PLAY_VERB_RE.matcher(t).find()) {
            String query = extractQuery(t);
            return new Intent(Type.PLAY_QUERY, query);
        }
        return new Intent(Type.UNKNOWN, t);
    }

    private static String extractQuery(String text) {
        String q = text
                .replaceAll("(?i)^\\s*play\\s+", "")
                .replaceAll("(?i)(?:노래|음악|곡)?\\s*(?:좀\\s*)?(?:틀어\\s*줄래|틀어\\s*줘|틀어|재생해\\s*줘|재생해|재생|들려\\s*줘|들려|추천해\\s*줘|추천)\\s*$", "")
                .replaceAll("\\s+", " ")
                .trim();
        if (q.isEmpty()) {
            return "trending music";
        }
        String lower = q.toLowerCase(Locale.ROOT);
        if (lower.equals("music") || lower.equals("song") || lower.equals("노래") || lower.equals("음악")) {
            return "top music playlist";
        }
        return q;
    }
}

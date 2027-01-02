package dev.opendrivedj.lyrics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JVM LRCLIB synced lyrics parser, noisy YouTube title normalizer, fuzzy candidate ranker,
 * compilation/1-hour loop detectors, and effective modulo-sync timestamp helper.
 * Strictly ephemeral in-memory cache (never persists lyrics to disk, SQLite, or logs).
 */
public final class LrclibLyrics {
    public static final String API_SEARCH = "https://lrclib.net/api/search";
    public static final String USER_AGENT = "OpenDriveDJ/0.1 (https://lrclib.net)";
    private static final int CACHE_MAX = 32;
    private static final long HIT_TTL_MS = 5 * 60_000L;
    private static final long MISS_TTL_MS = 30_000L;

    public static final String BADGE_ORIGINAL = "(원곡)";
    public static final String BADGE_LOOP = "(반복)";

    private static final Pattern COMPILATION_RE = Pattern.compile(
            "(?i)(?:모음|킬링\\s*보이스|killing\\s*voice|플레이\\s*리스트|playlist|메들리|medley|"
                    + "전곡|연속\\s*듣기|명곡\\s*모음|노래\\s*모음|best\\s*songs|non\\s*stop|논스톱|all\\s*songs)");
    private static final Pattern MULTI_SONG_COUNT_RE = Pattern.compile(
            "(?:^|\\D)(?:[2-9]|[1-9]\\d+)\\s*곡(?![가-힣])");
    private static final Pattern LONG_MINUTES_RE = Pattern.compile(
            "(?:^|\\D)(?:2\\d|[3-9]\\d|[1-9]\\d{2,})\\s*분(?!(?:[가-힣]|\\s*(?:전|후|뒤|만|만에|안에|이내)))");
    private static final Pattern EXPLICIT_LOOP_RE = Pattern.compile(
            "(?i)(?:반복|한곡\\s*반복|무한\\s*반복|loop|repeat)");
    private static final Pattern HOUR_DURATION_RE = Pattern.compile(
            "(?i)(?:^|\\D)\\d+\\s*(?:시간|hours?|hrs?)(?![가-힣A-Za-z])");
    private static final Pattern LOOP_RE = Pattern.compile(
            "(?i)(?:\\d+\\s*시간|\\d+\\s*hours?|1\\s*hr|반복|loop|repeat|한곡\\s*반복|무한\\s*반복)");
    private static final Pattern PLUS_MEDLEY_SPLIT = Pattern.compile("\\s+[+＋]\\s+");
    private static final Pattern LOOP_NOISE_STRIP = Pattern.compile(
            "(?i)(?:【[^】]*】|\\[[^\\]]*(?:시간|hour|반복|loop|repeat|가사|lyric)[^\\]]*\\]|"
                    + "\\([^)]*(?:시간|hour|반복|loop|repeat)[^)]*\\)|"
                    + "\\d+\\s*시간|\\d+\\s*hours?|1\\s*hr|한곡\\s*반복|무한\\s*반복|반복|loop|repeat)");

    private static final Pattern LRC_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern YT_SUFFIX = Pattern.compile("(?i)\\s*[-|•·]\\s*YouTube(?:\\s+Music)?\\s*$");
    private static final Pattern ARTIST_SUFFIX = Pattern.compile(
            "(?i)\\s*(?:-\\s*Topic|VEVO|Official|TV|Channel|공식|채널)\\s*$");
    private static final Pattern CHANNEL_NOISE_EN = Pattern.compile(
            "(?i)(?:^|\\b)(?:youtube|m\\.youtube\\.com|www\\.youtube\\.com|youtube\\s*music|brave|chrome|"
                    + "1thek|dingo|it'?s\\s*live|stone\\s*music|genie\\s*music|bugs|melon|"
                    + "warner\\s*music|sony\\s*music|universal\\s*music|smtown|hybe|jyp|yg\\s*ent|"
                    + "starship|vlending|mostcontents|begin\\s*again|killing\\s*voice|"
                    + "playlist|lyrics?\\s*channel|music\\s*channel|entertainment|labels|records|studio)(?:$|\\b)");
    private static final Pattern CHANNEL_NOISE_KO = Pattern.compile(
            "(?:원더케이|딩고|잇츠라이브|모스트콘텐츠|비긴어게인|킬링보이스|스케치북|"
                    + "더\\s*시즌즈|리무진서비스|불후의\\s*명곡|복면가왕|플레이리스트|추억의|발라드|인디음악|저장소|모음|미디어|방송|워너뮤직)");
    private static final Pattern BRACKET_NOISE = Pattern.compile(
            "(?i)(?:official|m/?v|music\\s*video|lyric|가사|자막|번역|live|라이브|실황|클립|clip|"
                    + "4k|hd|uhd|1080p|60fps|audio|고음질|음원|ost|part\\.?\\s*\\d|ver\\.?|version|performance|"
                    + "stage|fancam|직캠|콘서트|공연|무대|앵콜|encore|cover|커버|acoustic|어쿠스틱|remix|"
                    + "teaser|티저|full|풀버전|sub|eng|han|rom|color\\s*coded|killing\\s*voice|킬링보이스|"
                    + "스케치북|시즌즈|잇츠라이브|it'?s\\s*live|리무진서비스|비긴어게인|begin\\s*again|"
                    + "불후의\\s*명곡|복면가왕|딩고|dingo|원더케이|1thek|"
                    + "mr|inst|노래방|1시간|반복|loop|feat\\.?|ft\\.?|prod\\.?|^\\d{4,8}$|^\\d{2,4}[.\\-/]\\d{1,2}[.\\-/]\\d{1,2}$|"
                    + "최우수(?:작품)?상|우수(?:작품)?상|작품상|대상|본상|신인상|인기상|특별상|공로상|베스트상|"
                    + "올해의\\s*(?:노래|가수|앨범|신인)(?:상)?|수상(?:작)?|시상식?|후보|노미네이트|"
                    + "축하\\s*(?:무대|공연)|특별\\s*무대|스페셜\\s*무대|엔딩\\s*무대|오프닝\\s*무대|콜라보\\s*무대|연말\\s*무대|"
                    + "가요대전|가요대축제|가요대제전|쇼케이스|팬미팅|팬콘서트|월드투어|더\\s*쇼|쇼\\s*챔피언|"
                    + "비하인드|메이킹|하이라이트|리액션|awards?(?:\\s*show)?|grand\\s*prize|special\\s*stage|showcase|fan\\s*meeting|world\\s*tour)");
    private static final Pattern INLINE_NOISE = Pattern.compile(
            "(?i)(?:"
                    + "\\s*@\\s*[^|\\-/]+|"
                    + "#\\S+|"
                    + "(?:^|\\s)(?:official\\s*(?:music\\s*|lyric\\s*|audio\\s*)?(?:video|mv|audio)?|music\\s*video|lyric\\s*video|m/v|mv|lyrics?|"
                    + "band\\s*live|live\\s*(?:clip|session|performance|video|ver\\.?)?|live|acoustic|unplugged|concert|encore|stage|fancam|"
                    + "performance|visualizer|clip|teaser|audio|4k|uhd|hd|1080p|60fps|topic|vevo|eng\\s*sub|sub|full\\s*ver\\.?|ver\\.?\\s*\\d*|version|"
                    + "killing\\s*voice|it'?s\\s*live|begin\\s*again|cover(?:ed)?\\s*by\\s*\\S+|cover|loop|repeat|"
                    + "공식\\s*뮤비|뮤직비디오|뮤비|오피셜|가사|자막|번역|해석|발음|고음질|풀버전|원곡|음원|"
                    + "밴드\\s*라이브|라이브\\s*클립|라이브\\s*실황|라이브|실황|콘서트|공연|무대|직캠|앵콜|커버|어쿠스틱|노래방|"
                    + "킬링보이스|스케치북|더\\s*시즌즈|잇츠라이브|리무진서비스|비긴어게인|불후의\\s*명곡|복면가왕|"
                    + "열린음악회|음악중심|인기가요|뮤직뱅크|엠카운트다운|딩고|원더케이|\\d+시간|반복|모음|영상|"
                    + "최우수(?:작품)?상|우수(?:작품)?상|작품상|본상|신인상|인기상|특별상|공로상|베스트상|"
                    + "올해의\\s*(?:노래|가수|앨범|신인)(?:상)?|수상작|시상식|"
                    + "축하\\s*(?:무대|공연)|특별\\s*무대|스페셜\\s*무대|엔딩\\s*무대|오프닝\\s*무대|콜라보\\s*무대|연말\\s*무대|"
                    + "가요대전|가요대축제|가요대제전|쇼케이스|팬미팅|팬콘서트|월드투어|더쇼|쇼챔피언|"
                    + "비하인드|메이킹|하이라이트|리액션|클립|"
                    + "awards?(?:\\s*show)?|grand\\s*prize|special\\s*stage|showcase|fan\\s*meeting|world\\s*tour|"
                    + "behind(?:\\s+the\\s+scenes)?|making(?:\\s+film)?|highlight|reaction)(?=$|\\s|[/|·,])|"
                    + "(?:^|\\s)(?:feat\\.?|ft\\.?|prod\\.?)\\s+.*$|"
                    + "(?:^|\\s)(?:19|20)\\d{2}(?:[.\\-/]?\\d{2}[.\\-/]?\\d{2})?(?=$|\\s)"
                    + ")");
    private static final Pattern TRAILING_AWARD_NOISE = Pattern.compile(
            "(?i)(?:\\s+(?:대상|수상|시상|후보|노미네이트|스페셜|레전드|winner|nominee|stage\\s*mix|full\\s*stage))+$");
    private static final String QUOTE_OPEN = "'\"‘“「『《";
    private static final String QUOTE_CLOSE = "'\"’”」』》";
    private static final Pattern BRACKET_PAIR = Pattern.compile("[\\[(【]([^\\])】]{1,80})[\\])】]");
    private static final Pattern SEP_OUTSIDE = Pattern.compile(
            "\\s+(?:[-–—_|｜ㅣ/]|::)\\s+|\\s+[-–—]|[-–—]\\s+|\\s*[:|｜ㅣ]\\s+");
    private static final Pattern INLINE_KO_EN = Pattern.compile(
            "^([가-힣][가-힣0-9\\s'’!?,.~]*?)\\s+([A-Za-z][A-Za-z0-9\\s'’!?,.&\\-]*)$");
    private static final Pattern INLINE_EN_KO = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9\\s'’!?,.&\\-]*?)\\s+([가-힣][가-힣0-9\\s'’!?,.~]*)$");
    private static final Pattern DECOR = Pattern.compile("[\\[\\]()【】《》『』「」\"“”★☆♪♫♬♡♥•·]+");
    private static final Pattern OUTER_APOS = Pattern.compile("(?<![\\p{L}\\p{N}])['‘’]|['‘’](?![\\p{L}\\p{N}])");
    private static final Pattern NORM_ALNUM = Pattern.compile("[^a-z0-9가-힣]");

    public static final class Line implements Comparable<Line> {
        public final long timeMs;
        public final String text;

        public Line(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }

        @Override
        public int compareTo(Line other) {
            return Long.compare(this.timeMs, other.timeMs);
        }
    }

    public static final class Track {
        public final String title;
        public final String artist;
        public final List<Line> lines;
        public final boolean synced;
        public final long durationMs;
        public final String badge;
        public final boolean loopMode;

        public Track(String title, String artist, List<Line> lines, boolean synced) {
            this(title, artist, lines, synced, 0L, "", false);
        }

        public Track(
                String title,
                String artist,
                List<Line> lines,
                boolean synced,
                long durationMs,
                String badge,
                boolean loopMode) {
            this.title = title;
            this.artist = artist;
            this.lines = lines;
            this.synced = synced;
            this.durationMs = Math.max(0L, durationMs);
            this.badge = badge == null ? "" : badge;
            this.loopMode = loopMode;
        }

        public Track withBadgeAndLoop(String newBadge, boolean newLoopMode) {
            return new Track(title, artist, lines, synced, durationMs, newBadge, newLoopMode);
        }
    }

    public static final class Window {
        public final String prev;
        public final String current;
        public final String next;

        public Window(String prev, String current, String next) {
            this.prev = prev == null ? "" : prev;
            this.current = current == null ? "" : current;
            this.next = next == null ? "" : next;
        }
    }

    public static final class Extracted {
        public final List<String> titles;
        public final List<String> artists;

        public Extracted(List<String> titles, List<String> artists) {
            this.titles = titles;
            this.artists = artists;
        }
    }

    private static final class SplitBilingual {
        final String primary;
        final List<String> alts;

        SplitBilingual(String primary, List<String> alts) {
            this.primary = primary;
            this.alts = alts;
        }
    }

    private static final class CacheEntry {
        final long expiresAt;
        final Track track;

        CacheEntry(long expiresAt, Track track) {
            this.expiresAt = expiresAt;
            this.track = track;
        }
    }

    private static final Map<String, CacheEntry> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_MAX;
                }
            });

    private LrclibLyrics() {
    }

    /** Returns true when the video title looks like a compilation, killing voice, playlist, or medley. */
    public static boolean isCompilationTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) return false;
        String t = nfkc(rawTitle);
        if (COMPILATION_RE.matcher(t).find()) return true;
        if (MULTI_SONG_COUNT_RE.matcher(t).find()) return true;
        return LONG_MINUTES_RE.matcher(t).find();
    }

    /**
     * Returns true when the track looks like a multi-song mashup/medley (e.g. {@code "Magnetic + Cherish"})
     * or a compilation/playlist upload (e.g. {@code "7곡 ... 26분"}, {@code "모음"}, {@code "playlist"},
     * or {@code "1시간"} without explicit single-song loop markers).
     * Avoids matching artist collabs ({@code "IU + Suga - Eight"}), bracketed tags ({@code "[Eng + Kor]"}),
     * {@code feat.}/{@code &}, short tokens like {@code "A+"} / {@code "1 + 1"},
     * short single-song durations ({@code "1분"}, {@code "3분"}, {@code "10분"}),
     * or explicit single-song loops ({@code "【1시간】 ... 반복"}).
     */
    public static boolean isMultiSongTitle(String rawTitle) {
        return isMultiSongTitle(rawTitle, "");
    }

    public static boolean isMultiSongTitle(String rawTitle, String rawArtist) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) {
            return false;
        }
        String t = nfkc(rawTitle);
        if (isCompilationTitle(t)) {
            return true;
        }
        if (HOUR_DURATION_RE.matcher(t).find() && !EXPLICIT_LOOP_RE.matcher(t).find()) {
            return true;
        }
        String[] norm = normalizeTrack(rawTitle, rawArtist);
        String primaryTitle = norm[0];
        if (primaryTitle == null || primaryTitle.isEmpty()) {
            return false;
        }
        if (primaryTitle.indexOf('+') < 0 && primaryTitle.indexOf('＋') < 0) {
            return false;
        }
        String[] parts = PLUS_MEDLEY_SPLIT.split(primaryTitle);
        if (parts.length < 2) {
            return false;
        }
        int validParts = 0;
        for (String p : parts) {
            String clean = stripSongNoise(p);
            if (!clean.isEmpty() && !isChannelNoise(clean) && normKey(clean).length() >= 2) {
                validParts++;
            }
        }
        return validParts >= 2;
    }

    /** Returns true when the video title looks like a 1-hour loop/repeat upload. */
    public static boolean isLoopTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) return false;
        String t = nfkc(rawTitle);
        return LOOP_RE.matcher(t).find();
    }

    /** Strips loop markers such as 【...】, 1시간, 반복, loop so the base song can be matched. */
    public static String stripLoopNoise(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) return "";
        String t = LOOP_NOISE_STRIP.matcher(nfkc(rawTitle)).replaceAll(" ");
        t = t.replaceAll("\\s+", " ").trim();
        return trimEdges(t);
    }

    /** Applies modulo sync for 1-hour loop uploads when a matched single-song duration is known. */
    public static long effectivePositionMs(long posMs, long matchedDurationMs, boolean loopMode) {
        long p = Math.max(0L, posMs);
        if (loopMode && matchedDurationMs > 0L) {
            return p % matchedDurationMs;
        }
        return p;
    }

    /** Merges multiple non-empty badge strings cleanly separated by space. */
    public static String combineBadges(String... badges) {
        StringBuilder sb = new StringBuilder();
        if (badges != null) {
            for (String b : badges) {
                if (b == null || b.trim().isEmpty()) continue;
                String clean = b.trim();
                if (sb.indexOf(clean) >= 0) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(clean);
            }
        }
        return sb.toString();
    }

    public static boolean isChannelNoise(String s) {
        if (s == null || s.trim().isEmpty()) return true;
        return CHANNEL_NOISE_EN.matcher(s).find() || CHANNEL_NOISE_KO.matcher(s).find();
    }

    private static String nfkc(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFKC).trim();
    }

    private static String cleanArtistChannel(String rawArtist) {
        String a = YT_SUFFIX.matcher(nfkc(rawArtist)).replaceAll("").trim();
        if (a.isEmpty()) return "";
        String stripped = ARTIST_SUFFIX.matcher(a).replaceAll("").trim();
        if (!stripped.isEmpty() && !isChannelNoise(stripped)) {
            return stripped;
        }
        return isChannelNoise(a) ? "" : stripped;
    }

    private static SplitBilingual splitBilingual(String s) {
        List<String> alts = new ArrayList<>();
        Matcher m = BRACKET_PAIR.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String inner = m.group(1).trim();
            if (!inner.isEmpty() && inner.length() <= 45 && !BRACKET_NOISE.matcher(inner).find()) {
                alts.add(inner);
            }
            m.appendReplacement(sb, " ");
        }
        m.appendTail(sb);
        String primary = sb.toString().replaceAll("\\s+", " ").trim();
        return new SplitBilingual(primary, alts);
    }

    private static String stripSongNoise(String s) {
        String t = YT_SUFFIX.matcher(nfkc(s)).replaceAll("").trim();
        t = INLINE_NOISE.matcher(t).replaceAll(" ");
        t = OUTER_APOS.matcher(t).replaceAll(" ");
        t = DECOR.matcher(t).replaceAll(" ");
        t = t.replaceAll("\\s+", " ").trim();
        t = trimEdges(t);
        t = TRAILING_AWARD_NOISE.matcher(t).replaceAll("").trim();
        return trimEdges(t);
    }

    /**
     * Generates progressively shortened trailing-token fallback titles (e.g. for unknown
     * trailing award/event/stage text not matched by static noise patterns).
     * Never returns titles shorter than 2 normalized alphanumeric/Hangul characters.
     */
    public static List<String> trailingTokenDropCandidates(String title, int maxDrops) {
        List<String> out = new ArrayList<>();
        if (title == null || title.trim().isEmpty() || maxDrops <= 0) {
            return out;
        }
        String trimmed = title.trim();
        String[] words = trimmed.split("\\s+");
        if (words.length < 2) {
            return out;
        }
        int drops = Math.min(maxDrops, words.length - 1);
        for (int drop = 1; drop <= drops; drop++) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < words.length - drop; i++) {
                if (i > 0) sb.append(' ');
                sb.append(words[i]);
            }
            String cand = trimEdges(sb.toString());
            if (!cand.isEmpty() && normKey(cand).length() >= 2 && !cand.equals(trimmed) && !out.contains(cand)) {
                out.add(cand);
            }
        }
        return out;
    }

    /**
     * Safety check for duration proximity on loose fallbacks (trailing-token drop / title-only).
     * When either duration is unknown (<= 0), returns true so callers fall back to text similarity.
     */
    public static boolean isDurationCompatible(long trackDurationMs, double candDurationSec, double maxDiffSec) {
        if (trackDurationMs <= 0L || candDurationSec <= 0.0 || maxDiffSec <= 0.0) {
            return true;
        }
        double diff = Math.abs(candDurationSec - (trackDurationMs / 1000.0));
        return diff <= maxDiffSec;
    }

    private static String trimEdges(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && " -–—_|/:,.".indexOf(s.charAt(start)) >= 0) start++;
        while (end > start && " -–—_|/:,.".indexOf(s.charAt(end - 1)) >= 0) end--;
        return s.substring(start, end);
    }

    private static List<String> splitOutsideBrackets(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char ch = s.charAt(i);
            if (ch == '(' || ch == '[' || ch == '【') {
                depth++;
                buf.append(ch);
                i++;
                continue;
            }
            if ((ch == ')' || ch == ']' || ch == '】') && depth > 0) {
                depth--;
                buf.append(ch);
                i++;
                continue;
            }
            if (depth == 0) {
                Matcher m = SEP_OUTSIDE.matcher(s);
                m.region(i, n);
                if (m.lookingAt()) {
                    String part = buf.toString().trim();
                    if (!part.isEmpty()) out.add(part);
                    buf.setLength(0);
                    i = m.end();
                    continue;
                }
            }
            buf.append(ch);
            i++;
        }
        String tail = buf.toString().trim();
        if (!tail.isEmpty()) out.add(tail);
        return out;
    }

    private static void addUniqueClean(List<String> dest, List<String> items) {
        for (String item : items) {
            String c = stripSongNoise(item);
            if (!c.isEmpty() && !isChannelNoise(c) && !dest.contains(c)) {
                dest.add(c);
            }
        }
    }

    private static int[] findQuotedSongSpan(String s) {
        int n = s.length();
        for (int i = 0; i < n; i++) {
            int qIdx = QUOTE_OPEN.indexOf(s.charAt(i));
            if (qIdx < 0) continue;
            // Skip apostrophes inside contractions/possessives (e.g. You're, Don't).
            if ((s.charAt(i) == '\'' || s.charAt(i) == '’')
                    && i > 0 && i + 1 < n
                    && Character.isLetterOrDigit(s.charAt(i - 1))
                    && Character.isLetterOrDigit(s.charAt(i + 1))) {
                continue;
            }
            char close = QUOTE_CLOSE.charAt(qIdx);
            for (int j = i + 1; j < n && j - (i + 1) <= 60; j++) {
                char c = s.charAt(j);
                boolean matchesClose = c == close || (qIdx == 0 && (c == '\'' || c == '’'));
                if (!matchesClose) continue;
                if ((c == '\'' || c == '’')
                        && j > i + 1 && j + 1 < n
                        && Character.isLetterOrDigit(s.charAt(j - 1))
                        && Character.isLetterOrDigit(s.charAt(j + 1))) {
                    continue;
                }
                if (j > i + 1) {
                    return new int[]{i, j};
                }
                break;
            }
        }
        return null;
    }

    private static List<String> expandInlineBilingualTitle(String title) {
        List<String> out = new ArrayList<>();
        if (title == null || title.trim().isEmpty()) {
            return out;
        }
        String t = title.trim();
        Matcher mKoEn = INLINE_KO_EN.matcher(t);
        if (mKoEn.matches()) {
            String ko = trimEdges(mKoEn.group(1));
            String en = trimEdges(mKoEn.group(2));
            if (normKey(ko).length() >= 2 && normKey(en).length() >= 2) {
                out.add(ko);
                out.add(en);
                out.add(t);
                return out;
            }
        }
        Matcher mEnKo = INLINE_EN_KO.matcher(t);
        if (mEnKo.matches()) {
            String en = trimEdges(mEnKo.group(1));
            String ko = trimEdges(mEnKo.group(2));
            if (normKey(ko).length() >= 2 && normKey(en).length() >= 2) {
                // Prefer Korean title first so LRCLIB matches Korean synced lyrics over romanized ones.
                out.add(ko);
                out.add(en);
                out.add(t);
                return out;
            }
        }
        out.add(t);
        return out;
    }

    private static boolean hasInlineBilingual(String s) {
        if (s == null || s.trim().isEmpty()) return false;
        String t = s.trim();
        Matcher m1 = INLINE_KO_EN.matcher(t);
        if (m1.matches() && normKey(m1.group(1)).length() >= 2 && normKey(m1.group(2)).length() >= 2) {
            return true;
        }
        Matcher m2 = INLINE_EN_KO.matcher(t);
        return m2.matches() && normKey(m2.group(1)).length() >= 2 && normKey(m2.group(2)).length() >= 2;
    }

    public static Extracted extractCandidates(String rawTitle, String rawArtist) {
        String t0 = YT_SUFFIX.matcher(nfkc(rawTitle)).replaceAll("").trim();
        String cleanA = cleanArtistChannel(rawArtist);
        List<String> titleCands = new ArrayList<>();
        List<String> artistCands = new ArrayList<>();

        int[] qSpan = findQuotedSongSpan(t0);
        if (qSpan != null) {
            SplitBilingual qSplit = splitBilingual(t0.substring(qSpan[0] + 1, qSpan[1]));
            if (!qSplit.primary.isEmpty() && !BRACKET_NOISE.matcher(qSplit.primary).find()) {
                List<String> qItems = new ArrayList<>();
                qItems.add(qSplit.primary);
                qItems.addAll(qSplit.alts);
                addUniqueClean(titleCands, qItems);
                String beforeQ = t0.substring(0, qSpan[0]).trim();
                if (!beforeQ.isEmpty()) {
                    SplitBilingual bSplit = splitBilingual(beforeQ);
                    List<String> bItems = new ArrayList<>();
                    bItems.add(bSplit.primary);
                    bItems.addAll(bSplit.alts);
                    addUniqueClean(artistCands, bItems);
                }
            }
        }

        List<String> segs = splitOutsideBrackets(t0);
        List<String> segMains = new ArrayList<>();
        List<List<String>> segAlts = new ArrayList<>();
        for (String seg : segs) {
            SplitBilingual sp = splitBilingual(seg);
            String cp = stripSongNoise(sp.primary);
            if (!cp.isEmpty() && !isChannelNoise(cp)) {
                segMains.add(cp);
                List<String> ca = new ArrayList<>();
                for (String alt : sp.alts) {
                    String calt = stripSongNoise(alt);
                    if (!calt.isEmpty() && !isChannelNoise(calt)) ca.add(calt);
                }
                segAlts.add(ca);
            }
        }

        boolean firstSegIsChannelPrefix = false;
        if (segMains.size() >= 3) {
            String normFirst = normKey(segMains.get(0));
            firstSegIsChannelPrefix = !cleanA.isEmpty() && !normFirst.isEmpty() && normFirst.equals(normKey(cleanA));
            boolean preferTailPair = firstSegIsChannelPrefix || hasInlineBilingual(segMains.get(2));
            if (preferTailPair) {
                List<String> aList = new ArrayList<>();
                aList.add(segMains.get(1));
                aList.addAll(segAlts.get(1));
                addUniqueClean(artistCands, aList);

                List<String> tList = new ArrayList<>();
                tList.addAll(expandInlineBilingualTitle(segMains.get(2)));
                tList.addAll(segAlts.get(2));
                addUniqueClean(titleCands, tList);
            } else {
                List<String> aList = new ArrayList<>();
                aList.add(segMains.get(0));
                aList.addAll(segAlts.get(0));
                aList.add(segMains.get(1));
                aList.addAll(segAlts.get(1));
                addUniqueClean(artistCands, aList);

                List<String> tList = new ArrayList<>();
                tList.addAll(expandInlineBilingualTitle(segMains.get(1)));
                tList.addAll(segAlts.get(1));
                tList.addAll(expandInlineBilingualTitle(segMains.get(2)));
                tList.addAll(segAlts.get(2));
                addUniqueClean(titleCands, tList);
            }
        } else if (segMains.size() == 2) {
            String normCleanA = normKey(cleanA);
            String normS0 = normKey(segMains.get(0));
            String normS1 = normKey(segMains.get(1));
            boolean reversedPair = !normCleanA.isEmpty()
                    && !normS1.isEmpty()
                    && !normS0.equals(normCleanA)
                    && normS1.equals(normCleanA);
            int artistIdx = reversedPair ? 1 : 0;
            int titleIdx = reversedPair ? 0 : 1;

            List<String> aList = new ArrayList<>();
            aList.add(segMains.get(artistIdx));
            aList.addAll(segAlts.get(artistIdx));
            addUniqueClean(artistCands, aList);

            List<String> tList = new ArrayList<>();
            tList.addAll(expandInlineBilingualTitle(segMains.get(titleIdx)));
            tList.addAll(segAlts.get(titleIdx));
            addUniqueClean(titleCands, tList);
        } else if (segMains.size() == 1 && titleCands.isEmpty()) {
            List<String> tList = new ArrayList<>();
            tList.add(segMains.get(0));
            tList.addAll(segAlts.get(0));
            addUniqueClean(titleCands, tList);
        }

        if (!cleanA.isEmpty() && !firstSegIsChannelPrefix) {
            SplitBilingual aSplit = splitBilingual(cleanA);
            List<String> aItems = new ArrayList<>();
            aItems.add(aSplit.primary);
            aItems.addAll(aSplit.alts);
            addUniqueClean(artistCands, aItems);
        }

        if (titleCands.isEmpty() && !t0.isEmpty()) {
            String fb = stripSongNoise(t0);
            titleCands.add(fb.isEmpty() ? t0 : fb);
        }
        return new Extracted(titleCands, artistCands);
    }

    /** Split noisy YouTube title/artist into [cleanTitle, cleanArtist]. */
    public static String[] normalizeTrack(String rawTitle, String rawArtist) {
        Extracted ext = extractCandidates(rawTitle, rawArtist);
        String t = ext.titles.isEmpty() ? "" : ext.titles.get(0);
        String a = ext.artists.isEmpty() ? "" : ext.artists.get(0);
        return new String[]{t, a};
    }

    private static String normKey(String s) {
        if (s == null) return "";
        return NORM_ALNUM.matcher(nfkc(s).toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private static Set<String> bigrams(String s) {
        Set<String> out = new HashSet<>();
        if (s.isEmpty()) return out;
        if (s.length() < 2) {
            out.add(s);
            return out;
        }
        for (int i = 0; i < s.length() - 1; i++) {
            out.add(s.substring(i, i + 2));
        }
        return out;
    }

    public static double textSimilarity(String a, String b) {
        String na = normKey(a);
        String nb = normKey(b);
        if (na.isEmpty() || nb.isEmpty()) return 0.0;
        if (na.equals(nb)) return 1.0;
        if (na.contains(nb) || nb.contains(na)) {
            double ratio = (double) Math.min(na.length(), nb.length()) / Math.max(na.length(), nb.length());
            return 0.72 + 0.25 * ratio;
        }
        Set<String> ba = bigrams(na);
        Set<String> bb = bigrams(nb);
        int inter = 0;
        for (String g : ba) {
            if (bb.contains(g)) inter++;
        }
        double dice = (2.0 * inter) / (ba.size() + bb.size());

        Set<String> ta = new HashSet<>();
        for (String w : a.split("\\s+")) {
            String nw = normKey(w);
            if (!nw.isEmpty()) ta.add(nw);
        }
        Set<String> tb = new HashSet<>();
        for (String w : b.split("\\s+")) {
            String nw = normKey(w);
            if (!nw.isEmpty()) tb.add(nw);
        }
        double jacc = 0.0;
        if (!ta.isEmpty() && !tb.isEmpty()) {
            int ti = 0;
            for (String w : ta) if (tb.contains(w)) ti++;
            int tu = ta.size() + tb.size() - ti;
            jacc = tu > 0 ? (double) ti / tu : 0.0;
        }
        return Math.max(dice, 0.55 * dice + 0.45 * jacc);
    }

    private static double maxSim(List<String> left, List<String> right) {
        double best = 0.0;
        for (String l : left) {
            for (String r : right) {
                double s = textSimilarity(l, r);
                if (s > best) best = s;
            }
        }
        return best;
    }

    public static double[] scoreCandidateDetailed(
            String candTitle, String candArtist, boolean synced, double candDurationSec,
            Extracted ext, long durationMs) {
        SplitBilingual ct = splitBilingual(candTitle == null ? "" : candTitle);
        SplitBilingual ca = splitBilingual(candArtist == null ? "" : candArtist);
        List<String> ctVars = new ArrayList<>();
        if (candTitle != null && !candTitle.isEmpty()) ctVars.add(candTitle);
        if (!ct.primary.isEmpty()) ctVars.add(ct.primary);
        ctVars.addAll(ct.alts);
        List<String> caVars = new ArrayList<>();
        if (candArtist != null && !candArtist.isEmpty()) caVars.add(candArtist);
        if (!ca.primary.isEmpty()) caVars.add(ca.primary);
        caVars.addAll(ca.alts);

        double tSim = maxSim(ext.titles, ctVars);
        double aSim = ext.artists.isEmpty() ? 0.0 : maxSim(ext.artists, caVars);
        boolean swapped = false;

        if (!ext.artists.isEmpty() && !ext.titles.isEmpty()) {
            double tSwap = maxSim(ext.artists, ctVars);
            double aSwap = maxSim(ext.titles, caVars);
            if ((0.56 * tSwap + 0.34 * aSwap - 0.02) > (0.56 * tSim + 0.34 * aSim)) {
                tSim = tSwap;
                aSim = aSwap;
                swapped = true;
            }
        }

        if (ext.artists.isEmpty() && !ext.titles.isEmpty()) {
            List<String> combined = new ArrayList<>();
            for (String a : caVars) {
                for (String t : ctVars) {
                    combined.add(a + " " + t);
                    combined.add(t + " " + a);
                }
            }
            double combSim = maxSim(ext.titles, combined);
            if (combSim > tSim) tSim = combSim;
        }

        double durBonus = 0.0;
        if (durationMs > 0 && candDurationSec > 0) {
            double diff = Math.abs(candDurationSec - (durationMs / 1000.0));
            if (diff <= 5.0) durBonus = 0.06;
            else if (diff <= 20.0) durBonus = 0.03;
        }

        double score;
        if (!ext.artists.isEmpty()) {
            score = 0.56 * tSim + 0.34 * aSim + (synced ? 0.08 : 0.0) + durBonus;
            String matchedTitleRef = swapped ? ext.artists.get(0) : (ext.titles.isEmpty() ? "" : ext.titles.get(0));
            if (aSim < 0.25 && !matchedTitleRef.isEmpty() && normKey(matchedTitleRef).length() <= 4) {
                score -= 0.20;
            }
        } else {
            score = 0.88 * tSim + (synced ? 0.08 : 0.0) + durBonus;
        }
        return new double[]{score, tSim, aSim};
    }

    public static double scoreCandidate(
            String candTitle, String candArtist, boolean synced, double candDurationSec,
            Extracted ext, long durationMs) {
        return scoreCandidateDetailed(candTitle, candArtist, synced, candDurationSec, ext, durationMs)[0];
    }

    public static List<Line> parseLrc(String lrc) {
        List<Line> out = new ArrayList<>();
        if (lrc == null || lrc.trim().isEmpty()) {
            return out;
        }
        for (String rawLine : lrc.split("\\r?\\n")) {
            Matcher m = LRC_TAG.matcher(rawLine);
            List<Long> times = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long ms = 0;
                if (frac != null) {
                    if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                    else ms = Long.parseLong(frac.substring(0, 3));
                }
                times.add(min * 60_000L + sec * 1_000L + ms);
                lastEnd = m.end();
            }
            if (times.isEmpty()) continue;
            String lyric = rawLine.substring(lastEnd).trim();
            if (lyric.isEmpty()) lyric = "♪";
            for (long ts : times) {
                out.add(new Line(ts, lyric));
            }
        }
        Collections.sort(out);
        return out;
    }

    public static int windowIndexAt(List<Line> lines, long posMs) {
        if (lines == null || lines.isEmpty()) {
            return -1;
        }
        long target = Math.max(0L, posMs);
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs <= target) {
                idx = i;
            } else {
                break;
            }
        }
        return idx;
    }

    public static Window windowAt(List<Line> lines, long posMs) {
        if (lines == null || lines.isEmpty()) {
            return new Window("", "", "");
        }
        int idx = windowIndexAt(lines, posMs);
        if (idx < 0) {
            return new Window("", "♪ Intro...", lines.get(0).text);
        }
        String prev = idx > 0 ? lines.get(idx - 1).text : "";
        String cur = lines.get(idx).text;
        String next = idx + 1 < lines.size() ? lines.get(idx + 1).text : "";
        return new Window(prev, cur, next);
    }

    public static void clearCache() {
        CACHE.clear();
    }

    public static Track getCached(String cacheKey, long nowMs) {
        CacheEntry entry = CACHE.get(cacheKey);
        if (entry != null && nowMs < entry.expiresAt) {
            return entry.track;
        }
        return null;
    }

    public static boolean hasFreshEntry(String cacheKey, long nowMs) {
        CacheEntry entry = CACHE.get(cacheKey);
        return entry != null && nowMs < entry.expiresAt;
    }

    public static void putCache(String cacheKey, Track track, long nowMs) {
        CACHE.put(cacheKey, new CacheEntry(nowMs + (track != null ? HIT_TTL_MS : MISS_TTL_MS), track));
    }

    public static Track parsePlainLyrics(String title, String artist, String plainLyrics) {
        if (plainLyrics == null || plainLyrics.trim().isEmpty()) {
            return null;
        }
        List<Line> lines = new ArrayList<>();
        long ms = 0;
        for (String s : plainLyrics.split("\\r?\\n")) {
            String clean = s.trim();
            if (!clean.isEmpty()) {
                lines.add(new Line(ms, clean));
                ms += 4500L;
            }
        }
        return lines.isEmpty() ? null : new Track(title, artist, lines, false);
    }
}

package dev.opendrivedj.lyrics;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tier 1-③ YouTube CC (timedtext) → LRCLIB fuzzy anchor offset inference.
 * Never displays CC text directly; only extracts timestamps to infer a consensus
 * inlier-cluster median sync offset ({@code lrclibLine.timeMs - cue.startMs}).
 * Prefers YouTube Innertube ANDROID {@code /player} caption tracks (since web
 * {@code timedtext} URLs often return empty 200 responses with {@code exp=xpe}),
 * parses both legacy {@code <text start="...">} and format-3 {@code <p t="...">} XML
 * as well as {@code json3}, and fails silently to {@code 0L} on errors/timeouts.
 */
public final class YouTubeCaptionSync {
    private static final int TIMEOUT_MS = 2500;
    private static final int MAX_HTML_CHARS = 1_800_000;
    private static final int MIN_MATCH_COUNT = 2;
    private static final double MIN_MATCH_SCORE = 0.45;
    private static final long CLUSTER_WINDOW_MS = 3_000L;
    private static final int CACHE_MAX = 64;
    private static final long CACHE_TTL_MS = 6 * 60 * 60_000L;
    private static final String INNERTUBE_PLAYER_URL =
            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
    private static final String ANDROID_UA =
            "com.google.android.youtube/20.10.38 (Linux; U; Android 14)";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final Pattern CAPTION_TRACK_URL_RE = Pattern.compile(
            "\"captionTracks\"\\s*:\\s*\\[\\s*\\{[^\\]]*?\"baseUrl\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CAPTION_TRACKS_ARRAY_RE = Pattern.compile(
            "\"captionTracks\"\\s*:\\s*(\\[[^\\]]*\\])");
    private static final Pattern CAPTION_TRACK_OBJ_RE = Pattern.compile("\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}");
    private static final Pattern BASE_URL_FIELD_RE = Pattern.compile("\"baseUrl\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern LANG_CODE_FIELD_RE = Pattern.compile("\"languageCode\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern KIND_FIELD_RE = Pattern.compile("\"kind\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern XML_TEXT_CUE_RE = Pattern.compile(
            "<text[^>]*\\bstart=\"([0-9]+(?:\\.[0-9]+)?)\"[^>]*>(.*?)</text>", Pattern.DOTALL);
    private static final Pattern XML_P_CUE_RE = Pattern.compile(
            "<p[^>]*\\bt=\"(\\d+)\"[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern JSON3_EVENT_RE = Pattern.compile(
            "\"tStartMs\"\\s*:\\s*(\\d+).*?\"utf8\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.DOTALL);
    private static final Pattern HTML_TAG_RE = Pattern.compile("<[^>]+>");
    private static final Pattern BRACKET_TAG_RE = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern SPEAKER_ARROW_RE = Pattern.compile(">>+");
    private static final Pattern TOKEN_SPLIT_RE = Pattern.compile("[^a-z0-9가-힣]+");
    private static final Pattern NON_ALNUM_RE = Pattern.compile("[^a-z0-9가-힣]");

    public static final class CaptionCue {
        public final long startMs;
        public final String text;

        public CaptionCue(long startMs, String text) {
            this.startMs = Math.max(0L, startMs);
            this.text = text == null ? "" : text.trim();
        }
    }

    public static final class OffsetEstimate {
        public final boolean matched;
        public final long offsetMs;
        public final int anchorCount;

        public OffsetEstimate(boolean matched, long offsetMs, int anchorCount) {
            this.matched = matched;
            this.offsetMs = offsetMs;
            this.anchorCount = anchorCount;
        }

        public static OffsetEstimate none() {
            return new OffsetEstimate(false, 0L, 0);
        }
    }

    private static final class CacheEntry {
        final long expiresAtMs;
        final List<CaptionCue> cues;

        CacheEntry(long expiresAtMs, List<CaptionCue> cues) {
            this.expiresAtMs = expiresAtMs;
            this.cues = cues;
        }
    }

    private static final Map<String, CacheEntry> CUE_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_MAX;
                }
            });

    private YouTubeCaptionSync() {
    }

    /** Extracts the first {@code captionTracks[].baseUrl} from YouTube watch page HTML. */
    public static String extractCaptionBaseUrl(String watchHtml) {
        if (watchHtml == null || watchHtml.isEmpty()) {
            return "";
        }
        Matcher m = CAPTION_TRACK_URL_RE.matcher(watchHtml);
        if (!m.find()) {
            return "";
        }
        return unescapeJsonUrl(m.group(1));
    }

    /**
     * Selects the best {@code captionTracks[].baseUrl} from player JSON or watch HTML,
     * preferring exact {@code preferredLang} match and manual (non-ASR) tracks over ASR.
     */
    public static String extractCaptionBaseUrl(String jsonOrHtml, String preferredLang) {
        if (jsonOrHtml == null || jsonOrHtml.isEmpty()) {
            return "";
        }
        Matcher arrM = CAPTION_TRACKS_ARRAY_RE.matcher(jsonOrHtml);
        if (!arrM.find()) {
            return "";
        }
        String arrBody = arrM.group(1);
        String pref = preferredLang == null ? "" : preferredLang.trim().toLowerCase(Locale.ROOT);
        String bestUrl = "";
        int bestRank = -1;
        Matcher objM = CAPTION_TRACK_OBJ_RE.matcher(arrBody);
        while (objM.find()) {
            String obj = objM.group(0);
            Matcher urlM = BASE_URL_FIELD_RE.matcher(obj);
            if (!urlM.find()) {
                continue;
            }
            String url = unescapeJsonUrl(urlM.group(1));
            if (url.isEmpty()) {
                continue;
            }
            Matcher langM = LANG_CODE_FIELD_RE.matcher(obj);
            String lang = langM.find() ? langM.group(1).toLowerCase(Locale.ROOT) : "";
            Matcher kindM = KIND_FIELD_RE.matcher(obj);
            boolean isAsr = kindM.find() && "asr".equalsIgnoreCase(kindM.group(1));
            boolean langMatch = !pref.isEmpty() && (lang.equals(pref) || lang.startsWith(pref + "-"));
            int rank;
            if (langMatch && !isAsr) {
                rank = 4;
            } else if (langMatch) {
                rank = 3;
            } else if (!isAsr) {
                rank = 2;
            } else {
                rank = 1;
            }
            if (rank > bestRank) {
                bestRank = rank;
                bestUrl = url;
            }
        }
        if (!bestUrl.isEmpty()) {
            return bestUrl;
        }
        return extractCaptionBaseUrl(jsonOrHtml);
    }

    /** Parses YouTube timedtext XML (both legacy {@code <text start="...">} and format-3 {@code <p t="...">}). */
    public static List<CaptionCue> parseTimedTextXml(String xml) {
        if (xml == null || xml.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<CaptionCue> out = new ArrayList<>();
        Matcher m = XML_TEXT_CUE_RE.matcher(xml);
        while (m.find()) {
            try {
                long startMs = Math.round(Double.parseDouble(m.group(1)) * 1000.0);
                String text = unescapeHtml(HTML_TAG_RE.matcher(m.group(2)).replaceAll(" "))
                        .replaceAll("\\s+", " ").trim();
                if (!cleanCueText(text).isEmpty()) {
                    out.add(new CaptionCue(startMs, text));
                }
            } catch (NumberFormatException ignored) {
                // skip malformed cue
            }
        }
        if (!out.isEmpty()) {
            return out;
        }
        Matcher pm = XML_P_CUE_RE.matcher(xml);
        while (pm.find()) {
            try {
                long startMs = Long.parseLong(pm.group(1));
                String text = unescapeHtml(HTML_TAG_RE.matcher(pm.group(2)).replaceAll(""))
                        .replaceAll("\\s+", " ").trim();
                if (!cleanCueText(text).isEmpty()) {
                    out.add(new CaptionCue(startMs, text));
                }
            } catch (NumberFormatException ignored) {
                // skip malformed cue
            }
        }
        return out;
    }

    /** Parses YouTube timedtext {@code json3} payloads ({@code tStartMs} / {@code utf8}). */
    public static List<CaptionCue> parseTimedTextJson3(String json3) {
        if (json3 == null || json3.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<CaptionCue> out = new ArrayList<>();
        Matcher m = JSON3_EVENT_RE.matcher(json3);
        while (m.find()) {
            try {
                long startMs = Long.parseLong(m.group(1));
                String text = unescapeJsonString(m.group(2)).replaceAll("\\s+", " ").trim();
                if (!text.isEmpty() && !"[Music]".equalsIgnoreCase(text) && !"♪".equals(text)) {
                    out.add(new CaptionCue(startMs, text));
                }
            } catch (NumberFormatException ignored) {
                // skip malformed cue
            }
        }
        return out;
    }

    private static final class OffsetVote {
        final long cueStartMs;
        final long offsetMs;
        final double score;

        OffsetVote(long cueStartMs, long offsetMs, double score) {
            this.cueStartMs = cueStartMs;
            this.offsetMs = offsetMs;
            this.score = score;
        }
    }

    /**
     * Infers a sync offset ({@code lrclibLine.timeMs - cue.startMs}) by generating all-pairs
     * fuzzy votes (token overlap with >=2 shared tokens, or character-bigram containment to
     * tolerate ASR typos) and selecting the median of the highest-weight ±3s inlier cluster.
     * Clustering prevents repeated chorus-to-verse mismatches from corrupting the offset.
     */
    public static OffsetEstimate estimateMedianOffset(
            List<CaptionCue> cues,
            List<LrclibLyrics.Line> lyricLines) {
        if (cues == null || cues.isEmpty() || lyricLines == null || lyricLines.isEmpty()) {
            return OffsetEstimate.none();
        }
        List<Set<String>> lyricTokenSets = new ArrayList<>(lyricLines.size());
        List<Set<String>> lyricBigrams = new ArrayList<>(lyricLines.size());
        for (LrclibLyrics.Line line : lyricLines) {
            String cleaned = cleanCueText(line.text);
            lyricTokenSets.add(tokenize(cleaned));
            lyricBigrams.add(bigrams(cleaned));
        }

        List<OffsetVote> votes = new ArrayList<>();
        for (CaptionCue cue : cues) {
            String cleanedCue = cleanCueText(cue.text);
            if (compactKey(cleanedCue).length() < 3) {
                continue;
            }
            Set<String> cueTokens = tokenize(cleanedCue);
            Set<String> cueBigrams = bigrams(cleanedCue);
            for (int i = 0; i < lyricLines.size(); i++) {
                long rawOffset = lyricLines.get(i).timeMs - cue.startMs;
                if (Math.abs(rawOffset) > SyncTimeline.MAX_AUTO_OFFSET_MS) {
                    continue;
                }
                double tokOv = tokenOverlapMinTwo(cueTokens, lyricTokenSets.get(i));
                double bgOv = (cueBigrams.size() >= 4 && lyricBigrams.get(i).size() >= 4)
                        ? overlapCoefficient(cueBigrams, lyricBigrams.get(i)) * 0.90
                        : 0.0;
                double score = Math.max(tokOv, bgOv);
                if (score >= MIN_MATCH_SCORE) {
                    votes.add(new OffsetVote(cue.startMs, rawOffset, score));
                }
            }
        }
        if (votes.isEmpty()) {
            return OffsetEstimate.none();
        }

        List<OffsetVote> bestCluster = Collections.emptyList();
        double bestWeight = 0.0;
        long bestAbsMedian = Long.MAX_VALUE;
        for (OffsetVote center : votes) {
            Map<Long, OffsetVote> byCue = new HashMap<>();
            for (OffsetVote v : votes) {
                if (Math.abs(v.offsetMs - center.offsetMs) <= CLUSTER_WINDOW_MS) {
                    OffsetVote prev = byCue.get(v.cueStartMs);
                    if (prev == null || v.score > prev.score) {
                        byCue.put(v.cueStartMs, v);
                    }
                }
            }
            double totalWeight = 0.0;
            List<Long> offs = new ArrayList<>(byCue.size());
            for (OffsetVote v : byCue.values()) {
                totalWeight += v.score;
                offs.add(v.offsetMs);
            }
            long medAbs = Math.abs(SyncTimeline.median(offs));
            boolean better = totalWeight > bestWeight + 1e-6
                    || (Math.abs(totalWeight - bestWeight) <= 1e-6 && byCue.size() > bestCluster.size())
                    || (Math.abs(totalWeight - bestWeight) <= 1e-6 && byCue.size() == bestCluster.size() && medAbs < bestAbsMedian);
            if (better) {
                bestWeight = totalWeight;
                bestAbsMedian = medAbs;
                bestCluster = new ArrayList<>(byCue.values());
            }
        }

        if (bestCluster.size() < MIN_MATCH_COUNT) {
            return OffsetEstimate.none();
        }
        List<Long> samples = new ArrayList<>(bestCluster.size());
        for (OffsetVote v : bestCluster) {
            samples.add(v.offsetMs);
        }
        long median = SyncTimeline.clampAutoOffset(SyncTimeline.median(samples));
        return new OffsetEstimate(true, median, samples.size());
    }

    /**
     * Fetches CC timedtext for {@code videoId} (cached) and estimates consensus offset against LRCLIB.
     * Silently returns {@link OffsetEstimate#none()} on any error/timeout/missing captions.
     */
    public static OffsetEstimate fetchAndEstimateOffset(
            String videoId,
            List<LrclibLyrics.Line> lyricLines) {
        if (!SyncTimeline.isValidVideoId(videoId) || lyricLines == null || lyricLines.isEmpty()) {
            return OffsetEstimate.none();
        }
        String prefLang = detectPreferredLang(lyricLines);
        List<CaptionCue> cues = fetchCaptionCues(videoId.trim(), prefLang);
        return estimateMedianOffset(cues, lyricLines);
    }

    static String detectPreferredLang(List<LrclibLyrics.Line> lyricLines) {
        if (lyricLines == null || lyricLines.isEmpty()) {
            return "";
        }
        int hangul = 0;
        int latin = 0;
        int limit = Math.min(lyricLines.size(), 12);
        for (int i = 0; i < limit; i++) {
            String t = lyricLines.get(i).text;
            for (int j = 0; j < t.length(); j++) {
                char ch = t.charAt(j);
                if (ch >= 0xAC00 && ch <= 0xD7A3) {
                    hangul++;
                } else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                    latin++;
                }
            }
        }
        if (hangul >= 5 && hangul >= latin / 2) {
            return "ko";
        }
        if (latin >= 10 && latin > hangul * 2) {
            return "en";
        }
        return "";
    }

    private static List<CaptionCue> fetchCaptionCues(String videoId, String preferredLang) {
        String cacheKey = videoId + "|" + preferredLang;
        long now = System.currentTimeMillis();
        CacheEntry cached = CUE_CACHE.get(cacheKey);
        if (cached != null && now < cached.expiresAtMs) {
            return cached.cues;
        }
        try {
            // Primary: YouTube Innertube ANDROID /player (returns working timedtext URLs without web PO token).
            String playerJson = fetchInnertubePlayerJson(videoId, preferredLang);
            if (playerJson != null && !playerJson.isEmpty()) {
                String baseUrl = extractCaptionBaseUrl(playerJson, preferredLang);
                if (baseUrl.isEmpty()) {
                    // Explicitly confirmed no captionTracks for this video.
                    CUE_CACHE.put(cacheKey, new CacheEntry(now + CACHE_TTL_MS, Collections.emptyList()));
                    return Collections.emptyList();
                }
                List<CaptionCue> cues = parseCaptionBody(httpGet(baseUrl, 300_000, ANDROID_UA));
                if (!cues.isEmpty()) {
                    CUE_CACHE.put(cacheKey, new CacheEntry(now + CACHE_TTL_MS, cues));
                    return cues;
                }
            }

            // Fallback: desktop watch HTML scrape.
            String watchHtml = httpGet("https://www.youtube.com/watch?v=" + videoId, MAX_HTML_CHARS, DESKTOP_UA);
            if (watchHtml == null || watchHtml.isEmpty()) {
                return Collections.emptyList();
            }
            String baseUrl = extractCaptionBaseUrl(watchHtml, preferredLang);
            if (baseUrl.isEmpty()) {
                CUE_CACHE.put(cacheKey, new CacheEntry(now + CACHE_TTL_MS, Collections.emptyList()));
                return Collections.emptyList();
            }
            List<CaptionCue> cues = parseCaptionBody(httpGet(baseUrl, 300_000, DESKTOP_UA));
            if (!cues.isEmpty()) {
                CUE_CACHE.put(cacheKey, new CacheEntry(now + CACHE_TTL_MS, cues));
            }
            // Do not cache empty results when a captionTrack existed (transient/empty timedtext response).
            return cues;
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private static List<CaptionCue> parseCaptionBody(String body) {
        if (body == null || body.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return body.trim().startsWith("{")
                ? parseTimedTextJson3(body)
                : parseTimedTextXml(body);
    }

    private static String fetchInnertubePlayerJson(String videoId, String preferredLang) {
        HttpURLConnection conn = null;
        try {
            String hl = preferredLang.isEmpty() ? "ko" : preferredLang;
            String payload = "{\"context\":{\"client\":{\"clientName\":\"ANDROID\","
                    + "\"clientVersion\":\"20.10.38\",\"androidSdkVersion\":34,"
                    + "\"hl\":\"" + hl + "\",\"gl\":\"KR\"}},\"videoId\":\"" + videoId + "\"}";
            conn = (HttpURLConnection) new URL(INNERTUBE_PLAYER_URL).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", ANDROID_UA);
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            if (conn.getResponseCode() != 200) {
                return null;
            }
            return readBody(conn, 500_000);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String httpGet(String urlStr, int maxChars, String userAgent) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", userAgent);
            if (conn.getResponseCode() != 200) {
                return null;
            }
            return readBody(conn, maxChars);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readBody(HttpURLConnection conn, int maxChars) throws Exception {
        try (InputStream in = conn.getInputStream();
             BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            int total = 0;
            while ((n = br.read(buf)) != -1 && total < maxChars) {
                int take = Math.min(n, maxChars - total);
                sb.append(buf, 0, take);
                total += take;
            }
            return sb.toString();
        }
    }

    static String cleanCueText(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        String t = BRACKET_TAG_RE.matcher(s).replaceAll(" ");
        t = SPEAKER_ARROW_RE.matcher(t).replaceAll(" ");
        return t.replace('♪', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String compactKey(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        String norm = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return NON_ALNUM_RE.matcher(norm).replaceAll("");
    }

    private static Set<String> bigrams(String s) {
        Set<String> out = new HashSet<>();
        String k = compactKey(s);
        if (k.length() < 2) {
            return out;
        }
        for (int i = 0; i < k.length() - 1; i++) {
            out.add(k.substring(i, i + 2));
        }
        return out;
    }

    private static double tokenOverlapMinTwo(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        int inter = 0;
        for (String t : a) {
            if (b.contains(t)) {
                inter++;
            }
        }
        if (inter < 2) {
            return 0.0;
        }
        return (double) inter / Math.min(a.size(), b.size());
    }

    static double overlapCoefficient(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        int inter = 0;
        for (String t : a) {
            if (b.contains(t)) {
                inter++;
            }
        }
        return (double) inter / Math.min(a.size(), b.size());
    }

    static Set<String> tokenize(String s) {
        Set<String> out = new HashSet<>();
        if (s == null || s.trim().isEmpty()) {
            return out;
        }
        String norm = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        for (String p : TOKEN_SPLIT_RE.split(norm)) {
            if (p.length() >= 2) {
                out.add(p);
            }
        }
        return out;
    }

    private static String unescapeJsonUrl(String s) {
        if (s == null) return "";
        return s.replace("\\u0026", "&")
                .replace("\\u003d", "=")
                .replace("\\u003D", "=")
                .replace("\\/", "/")
                .replace("\\\\", "\\");
    }

    private static String unescapeJsonString(String s) {
        if (s == null) return "";
        return s.replace("\\n", " ")
                .replace("\\r", " ")
                .replace("\\t", " ")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private static String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
    }

    public static void clearMemoryCache() {
        CUE_CACHE.clear();
    }
}

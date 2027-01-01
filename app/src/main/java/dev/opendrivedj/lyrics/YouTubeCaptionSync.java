package dev.opendrivedj.lyrics;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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
 * Tier 1-③ YouTube CC (timedtext) → LRCLIB fuzzy anchor offset inference.
 * Never displays CC text directly; only extracts timestamps to infer a median sync offset
 * ({@code lrclibLine.timeMs - cue.startMs}). Fails silently to {@code 0L} on missing captions,
 * parse errors, or timeouts.
 */
public final class YouTubeCaptionSync {
    private static final int TIMEOUT_MS = 2500;
    private static final int MAX_HTML_CHARS = 1_800_000;
    private static final int MIN_MATCH_COUNT = 2;
    private static final double MIN_TOKEN_OVERLAP = 0.45;
    private static final int CACHE_MAX = 64;
    private static final long CACHE_TTL_MS = 6 * 60 * 60_000L;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final Pattern CAPTION_TRACK_URL_RE = Pattern.compile(
            "\"captionTracks\"\\s*:\\s*\\[\\s*\\{[^\\]]*?\"baseUrl\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern XML_TEXT_CUE_RE = Pattern.compile(
            "<text[^>]*\\bstart=\"([0-9]+(?:\\.[0-9]+)?)\"[^>]*>(.*?)</text>", Pattern.DOTALL);
    private static final Pattern JSON3_EVENT_RE = Pattern.compile(
            "\"tStartMs\"\\s*:\\s*(\\d+).*?\"utf8\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.DOTALL);
    private static final Pattern HTML_TAG_RE = Pattern.compile("<[^>]+>");
    private static final Pattern TOKEN_SPLIT_RE = Pattern.compile("[^a-z0-9가-힣]+");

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

    /** Parses YouTube timedtext XML ({@code <text start="12.3" dur="2.1">...</text>}). */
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
                if (!text.isEmpty()) {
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

    /**
     * Fuzzy-matches caption cues against LRCLIB lyric lines by normalized token overlap
     * and returns the median offset ({@code lrclibLine.timeMs - cue.startMs}).
     */
    public static OffsetEstimate estimateMedianOffset(
            List<CaptionCue> cues,
            List<LrclibLyrics.Line> lyricLines) {
        if (cues == null || cues.isEmpty() || lyricLines == null || lyricLines.isEmpty()) {
            return OffsetEstimate.none();
        }
        List<Long> samples = new ArrayList<>();
        List<Set<String>> lyricTokenSets = new ArrayList<>(lyricLines.size());
        for (LrclibLyrics.Line line : lyricLines) {
            lyricTokenSets.add(tokenize(line.text));
        }
        for (CaptionCue cue : cues) {
            Set<String> cueTokens = tokenize(cue.text);
            if (cueTokens.isEmpty()) {
                continue;
            }
            double bestScore = 0.0;
            int bestIdx = -1;
            for (int i = 0; i < lyricLines.size(); i++) {
                Set<String> lyrTokens = lyricTokenSets.get(i);
                if (lyrTokens.isEmpty()) {
                    continue;
                }
                double score = overlapCoefficient(cueTokens, lyrTokens);
                if (score > bestScore) {
                    bestScore = score;
                    bestIdx = i;
                }
            }
            if (bestIdx >= 0 && bestScore >= MIN_TOKEN_OVERLAP) {
                long rawOffset = lyricLines.get(bestIdx).timeMs - cue.startMs;
                if (Math.abs(rawOffset) <= SyncTimeline.MAX_AUTO_OFFSET_MS) {
                    samples.add(rawOffset);
                }
            }
        }
        if (samples.size() < MIN_MATCH_COUNT) {
            return OffsetEstimate.none();
        }
        long median = SyncTimeline.clampAutoOffset(SyncTimeline.median(samples));
        return new OffsetEstimate(true, median, samples.size());
    }

    /**
     * Fetches CC timedtext for {@code videoId} (cached) and estimates median offset against LRCLIB.
     * Silently returns {@link OffsetEstimate#none()} on any error/timeout/missing captions.
     */
    public static OffsetEstimate fetchAndEstimateOffset(
            String videoId,
            List<LrclibLyrics.Line> lyricLines) {
        if (!SyncTimeline.isValidVideoId(videoId) || lyricLines == null || lyricLines.isEmpty()) {
            return OffsetEstimate.none();
        }
        List<CaptionCue> cues = fetchCaptionCues(videoId.trim());
        return estimateMedianOffset(cues, lyricLines);
    }

    private static List<CaptionCue> fetchCaptionCues(String videoId) {
        long now = System.currentTimeMillis();
        CacheEntry cached = CUE_CACHE.get(videoId);
        if (cached != null && now < cached.expiresAtMs) {
            return cached.cues;
        }
        try {
            String watchHtml = httpGet("https://www.youtube.com/watch?v=" + videoId, MAX_HTML_CHARS);
            String baseUrl = extractCaptionBaseUrl(watchHtml);
            if (baseUrl.isEmpty()) {
                CUE_CACHE.put(videoId, new CacheEntry(now + CACHE_TTL_MS, Collections.emptyList()));
                return Collections.emptyList();
            }
            String body = httpGet(baseUrl, 300_000);
            List<CaptionCue> cues = (body != null && body.trim().startsWith("{"))
                    ? parseTimedTextJson3(body)
                    : parseTimedTextXml(body);
            CUE_CACHE.put(videoId, new CacheEntry(now + CACHE_TTL_MS, cues));
            return cues;
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private static String httpGet(String urlStr, int maxChars) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", DESKTOP_UA);
            if (conn.getResponseCode() != 200) {
                return null;
            }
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
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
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

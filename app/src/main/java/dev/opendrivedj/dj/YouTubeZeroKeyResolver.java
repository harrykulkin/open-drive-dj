package dev.opendrivedj.dj;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-Key YouTube first-result resolver.
 * Fetches YouTube search results HTML and extracts the first organic
 * {@code videoRenderer.videoId} so Brave/browser targets can open
 * {@code https://www.youtube.com/watch?v=<id>&autoplay=1} directly without an API key.
 * Returns empty string on any network or parse failure so callers fall back cleanly.
 */
public final class YouTubeZeroKeyResolver {
    private static final String SEARCH_PAGE_URL = "https://www.youtube.com/results?search_query=";
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 3000;
    private static final long MAX_WALL_TIMEOUT_NS = 3_500_000_000L;
    private static final int MAX_HTML_CHARS = 1_800_000;
    private static final int OVERLAP_CHARS = 128;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final Pattern VIDEO_RENDERER_ID_PATTERN = Pattern.compile(
            "\"videoRenderer\"\\s*:\\s*\\{\\s*\"videoId\"\\s*:\\s*\"([A-Za-z0-9_-]{11})\"");
    private static final Pattern FALLBACK_VIDEO_ID_PATTERN = Pattern.compile(
            "\"videoId\"\\s*:\\s*\"([A-Za-z0-9_-]{11})\"");
    private static final Pattern VALID_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final int ID_CACHE_MAX = 64;
    private static final long ID_HIT_TTL_MS = 24 * 60 * 60_000L;
    private static final long ID_MISS_TTL_MS = 5 * 60_000L;

    private static final class IdCacheEntry {
        final long expiresAtMs;
        final String videoId;

        IdCacheEntry(long expiresAtMs, String videoId) {
            this.expiresAtMs = expiresAtMs;
            this.videoId = videoId;
        }
    }

    private static final Map<String, IdCacheEntry> ID_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, IdCacheEntry>(ID_CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, IdCacheEntry> eldest) {
                    return size() > ID_CACHE_MAX;
                }
            });

    private YouTubeZeroKeyResolver() {
    }

    /** Extracts the first 11-character videoId from YouTube search HTML, preferring {@code videoRenderer}. */
    public static String extractFirstVideoId(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        Matcher primary = VIDEO_RENDERER_ID_PATTERN.matcher(html);
        if (primary.find()) {
            return primary.group(1);
        }
        Matcher fallback = FALLBACK_VIDEO_ID_PATTERN.matcher(html);
        if (fallback.find()) {
            return fallback.group(1);
        }
        return "";
    }

    /** Builds a validated autoplay watch URL for an 11-character YouTube videoId. */
    public static String buildWatchUrl(String videoId) {
        if (videoId == null) {
            return "";
        }
        String id = videoId.trim();
        if (!VALID_ID_PATTERN.matcher(id).matches()) {
            return "";
        }
        return "https://www.youtube.com/watch?v=" + id + "&autoplay=1";
    }

    /**
     * Resolves the first YouTube watch URL for {@code query} without an API key.
     * Blocking network call — must be called off the UI thread.
     */
    public static String resolveFirstWatchUrl(String query) {
        if (query == null || query.trim().isEmpty()) {
            return "";
        }
        String videoId = resolveFirstVideoId(query);
        return buildWatchUrl(videoId);
    }

    /**
     * Cached wrapper around {@link #resolveFirstVideoId(String)} for background enrichment
     * (e.g. resolving {@code videoId} for external Brave MediaSession tracks).
     */
    public static String resolveFirstVideoIdCached(String query) {
        if (query == null || query.trim().isEmpty()) {
            return "";
        }
        String key = query.trim().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        IdCacheEntry cached = ID_CACHE.get(key);
        if (cached != null && now < cached.expiresAtMs) {
            return cached.videoId;
        }
        String id = resolveFirstVideoId(query);
        long ttl = id.isEmpty() ? ID_MISS_TTL_MS : ID_HIT_TTL_MS;
        ID_CACHE.put(key, new IdCacheEntry(now + ttl, id));
        return id;
    }

    public static String resolveFirstVideoId(String query) {
        if (query == null || query.trim().isEmpty()) {
            return "";
        }
        HttpURLConnection conn = null;
        try {
            String url = SEARCH_PAGE_URL + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name());
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", DESKTOP_UA);
            conn.setRequestProperty("Accept", "text/html");
            if (conn.getResponseCode() != 200) {
                return "";
            }
            String html = readLimited(conn.getInputStream(), MAX_HTML_CHARS, System.nanoTime() + MAX_WALL_TIMEOUT_NS);
            return extractFirstVideoId(html);
        } catch (Exception ignored) {
            return "";
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Reads at most {@code maxChars} within {@code deadlineNanos}, scanning only each newly
     * appended window (+ small overlap) so extraction stays O(N) even when {@code videoRenderer}
     * appears near ~900 KB into YouTube's search HTML.
     */
    static String readLimited(InputStream in, int maxChars, long deadlineNanos) throws Exception {
        StringBuilder sb = new StringBuilder(Math.min(maxChars, 131_072));
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[16_384];
            int total = 0;
            int n;
            while ((n = br.read(buf)) != -1 && total < maxChars) {
                if (System.nanoTime() >= deadlineNanos) {
                    break;
                }
                int take = Math.min(n, maxChars - total);
                int prevLen = sb.length();
                sb.append(buf, 0, take);
                total += take;
                // Stop early once a real videoRenderer entry appears in the new window.
                int scanFrom = Math.max(0, prevLen - OVERLAP_CHARS);
                if (VIDEO_RENDERER_ID_PATTERN.matcher(sb).find(scanFrom)) {
                    break;
                }
            }
        }
        return sb.toString();
    }
}

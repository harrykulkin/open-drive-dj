package dev.opendrivedj.dj;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
    private static final Pattern RENDERER_RUNS_TITLE_PATTERN = Pattern.compile(
            "\"title\"\\s*:\\s*\\{\\s*\"runs\"\\s*:\\s*\\[\\s*\\{\\s*\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern RENDERER_PLAIN_TITLE_PATTERN = Pattern.compile(
            "\"title\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern FALLBACK_VIDEO_ID_PATTERN = Pattern.compile(
            "\"videoId\"\\s*:\\s*\"([A-Za-z0-9_-]{11})\"");
    private static final Pattern VALID_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final int TITLE_SCAN_WINDOW_CHARS = 800;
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
        return extractFirstVideoId(html, false);
    }

    /**
     * Extracts an 11-character videoId from YouTube search HTML.
     * When {@code preferSingles} is true, skips noise items (shorts/teasers) and defers
     * compilation/medley titles when a single-song {@code videoRenderer} exists later in the HTML.
     */
    public static String extractFirstVideoId(String html, boolean preferSingles) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        Matcher primary = VIDEO_RENDERER_ID_PATTERN.matcher(html);
        String firstClean = "";
        String firstAny = "";
        while (primary.find()) {
            String id = primary.group(1);
            if (!preferSingles) {
                return id;
            }
            if (firstAny.isEmpty()) {
                firstAny = id;
            }
            String title = extractRendererTitleNear(html, primary.end());
            if (!title.isEmpty() && DjQueue.isFilteredOut(title)) {
                continue;
            }
            if (firstClean.isEmpty()) {
                firstClean = id;
            }
            if (title.isEmpty() || !DjQueue.isCompilationItem(title)) {
                return id;
            }
        }
        if (!firstClean.isEmpty()) {
            return firstClean;
        }
        if (!firstAny.isEmpty()) {
            return firstAny;
        }
        Matcher fallback = FALLBACK_VIDEO_ID_PATTERN.matcher(html);
        if (fallback.find()) {
            return fallback.group(1);
        }
        return "";
    }

    /**
     * Extracts up to {@code maxItems} candidate tracks from YouTube search HTML.
     * Filters out shorts/teasers/invalid/untitled entries, deduplicates by videoId and
     * normalized title, and when {@code preferSingles} is true puts single tracks before
     * compilation/medley uploads (keeping compilations as fallback).
     */
    public static List<DjQueue.Item> extractVideoItems(String html, int maxItems, boolean preferSingles) {
        if (html == null || html.isEmpty() || maxItems <= 0) {
            return Collections.emptyList();
        }
        List<DjQueue.Item> singles = new ArrayList<>();
        List<DjQueue.Item> compilations = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        Set<String> seenTitles = new HashSet<>();
        Matcher primary = VIDEO_RENDERER_ID_PATTERN.matcher(html);
        while (primary.find()) {
            String id = primary.group(1);
            if (!VALID_ID_PATTERN.matcher(id).matches()) {
                continue;
            }
            String title = extractRendererTitleNear(html, primary.end());
            if (title.isEmpty() || DjQueue.isFilteredOut(title)) {
                continue;
            }
            if (!seenIds.add(id)) {
                continue;
            }
            String titleKey = normalizeTitleKey(title);
            if (!titleKey.isEmpty() && !seenTitles.add(titleKey)) {
                continue;
            }
            DjQueue.Item item = new DjQueue.Item(id, title, "");
            if (preferSingles && DjQueue.isCompilationItem(title)) {
                compilations.add(item);
            } else {
                singles.add(item);
                if (singles.size() >= maxItems) {
                    return singles;
                }
            }
        }
        if (singles.size() < maxItems && !compilations.isEmpty()) {
            int need = maxItems - singles.size();
            for (int i = 0; i < compilations.size() && i < need; i++) {
                singles.add(compilations.get(i));
            }
        }
        return singles;
    }

    private static String normalizeTitleKey(String title) {
        if (title == null) {
            return "";
        }
        return title.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9가-힣]+", " ")
                .trim();
    }

    private static String extractRendererTitleNear(String html, int afterIdPos) {
        int end = Math.min(html.length(), afterIdPos + TITLE_SCAN_WINDOW_CHARS);
        int nextRenderer = html.indexOf("\"videoRenderer\"", afterIdPos);
        if (nextRenderer > afterIdPos && nextRenderer < end) {
            end = nextRenderer;
        }
        String slice = html.substring(afterIdPos, end);
        Matcher runs = RENDERER_RUNS_TITLE_PATTERN.matcher(slice);
        if (runs.find()) {
            return unescapeJsonMinimal(runs.group(1));
        }
        Matcher plain = RENDERER_PLAIN_TITLE_PATTERN.matcher(slice);
        if (plain.find()) {
            return unescapeJsonMinimal(plain.group(1));
        }
        return "";
    }

    private static String unescapeJsonMinimal(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.replace("\\\"", "\"")
                .replace("\\/", "/")
                .replace("\\u0026", "&")
                .replace("\\u003d", "=")
                .replace("\\\\", "\\");
    }

    /** Builds a validated autoplay YouTube Radio/Mix watch URL for an 11-character videoId. */
    public static String buildWatchUrl(String videoId) {
        if (videoId == null) {
            return "";
        }
        String id = videoId.trim();
        if (!VALID_ID_PATTERN.matcher(id).matches()) {
            return "";
        }
        return "https://www.youtube.com/watch?v=" + id + "&list=RD" + id + "&autoplay=1";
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
        boolean preferSingles = !DjQueue.isCompilationRequested(query);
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
            String html = readLimited(
                    conn.getInputStream(), MAX_HTML_CHARS, System.nanoTime() + MAX_WALL_TIMEOUT_NS, preferSingles);
            return extractFirstVideoId(html, preferSingles);
        } catch (Exception ignored) {
            return "";
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Resolves up to {@code maxItems} YouTube queue candidates for {@code query} without an API key.
     * Blocking network call — must be called off the UI thread.
     */
    public static List<DjQueue.Item> resolveVideoItems(String query, int maxItems) {
        if (query == null || query.trim().isEmpty() || maxItems <= 0) {
            return Collections.emptyList();
        }
        String trimmedQuery = query.trim();
        boolean preferSingles = !DjQueue.isCompilationRequested(trimmedQuery);
        int limit = Math.max(1, Math.min(20, maxItems));
        HttpURLConnection conn = null;
        try {
            String url = SEARCH_PAGE_URL + URLEncoder.encode(trimmedQuery, StandardCharsets.UTF_8.name());
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", DESKTOP_UA);
            conn.setRequestProperty("Accept", "text/html");
            if (conn.getResponseCode() != 200) {
                return Collections.emptyList();
            }
            String html = readLimited(
                    conn.getInputStream(),
                    MAX_HTML_CHARS,
                    System.nanoTime() + MAX_WALL_TIMEOUT_NS,
                    preferSingles,
                    limit);
            List<DjQueue.Item> items = extractVideoItems(html, limit, preferSingles);
            if (!items.isEmpty()) {
                return items;
            }
            String fallbackId = extractFirstVideoId(html, preferSingles);
            if (!fallbackId.isEmpty() && VALID_ID_PATTERN.matcher(fallbackId).matches()) {
                return Collections.singletonList(new DjQueue.Item(fallbackId, trimmedQuery, ""));
            }
            return Collections.emptyList();
        } catch (Exception ignored) {
            return Collections.emptyList();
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
        return readLimited(in, maxChars, deadlineNanos, false, 1);
    }

    static String readLimited(InputStream in, int maxChars, long deadlineNanos, boolean preferSingles) throws Exception {
        return readLimited(in, maxChars, deadlineNanos, preferSingles, 1);
    }

    static String readLimited(
            InputStream in,
            int maxChars,
            long deadlineNanos,
            boolean preferSingles,
            int targetCount) throws Exception {
        int goal = Math.max(1, targetCount);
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
                int scanFrom = Math.max(0, prevLen - OVERLAP_CHARS);
                if (!VIDEO_RENDERER_ID_PATTERN.matcher(sb).find(scanFrom)) {
                    continue;
                }
                if (!preferSingles && goal <= 1) {
                    break;
                }
                // Wait briefly until enough clean non-compilation videoRenderers (or any clean
                // renderers when preferSingles is false) are captured before stopping early.
                String snapshot = sb.toString();
                Matcher m = VIDEO_RENDERER_ID_PATTERN.matcher(snapshot);
                Set<String> seenIds = new HashSet<>();
                Set<String> seenTitles = new HashSet<>();
                int matched = 0;
                while (m.find()) {
                    if (m.end() + TITLE_SCAN_WINDOW_CHARS > snapshot.length() && total < maxChars) {
                        continue;
                    }
                    String id = m.group(1);
                    String title = extractRendererTitleNear(snapshot, m.end());
                    if (title.isEmpty() || DjQueue.isFilteredOut(title)) {
                        continue;
                    }
                    if (preferSingles && DjQueue.isCompilationItem(title)) {
                        continue;
                    }
                    if (!seenIds.add(id)) {
                        continue;
                    }
                    String titleKey = normalizeTitleKey(title);
                    if (!titleKey.isEmpty() && !seenTitles.add(titleKey)) {
                        continue;
                    }
                    matched++;
                    if (matched >= goal) {
                        break;
                    }
                }
                if (matched >= goal) {
                    break;
                }
            }
        }
        return sb.toString();
    }
}

package dev.opendrivedj.lyrics;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SponsorBlock {@code music_offtopic} open API client with short timeout,
 * 404-as-empty handling, and memory + optional disk caching.
 */
public final class SponsorBlockClient {
    public static final String API_BASE = "https://sponsor.ajay.app/api/skipSegments";
    private static final String PREFS_NAME = "opendrivedj_sponsorblock_cache";
    private static final int TIMEOUT_MS = 2500;
    private static final int CACHE_MAX = 64;
    private static final long HIT_TTL_MS = 24 * 60 * 60_000L;
    private static final long MISS_TTL_MS = 6 * 60 * 60_000L;

    // Matches {"segment":[12.34,56.78],...} without requiring org.json on pure JVM tests.
    private static final Pattern SEGMENT_RE = Pattern.compile(
            "\"segment\"\\s*:\\s*\\[\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*\\]");

    private static final class CacheEntry {
        final long expiresAtMs;
        final List<SyncTimeline.OffTopicSegment> segments;

        CacheEntry(long expiresAtMs, List<SyncTimeline.OffTopicSegment> segments) {
            this.expiresAtMs = expiresAtMs;
            this.segments = segments;
        }
    }

    private static final Map<String, CacheEntry> MEM = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_MAX;
                }
            });

    private SponsorBlockClient() {
    }

    /** Pure-JVM parser for SponsorBlock {@code skipSegments} JSON responses. */
    public static List<SyncTimeline.OffTopicSegment> parseSkipSegmentsJson(String json) {
        if (json == null || json.trim().isEmpty() || !json.trim().startsWith("[")) {
            return Collections.emptyList();
        }
        List<SyncTimeline.OffTopicSegment> raw = new ArrayList<>();
        Matcher m = SEGMENT_RE.matcher(json);
        while (m.find()) {
            try {
                double startSec = Double.parseDouble(m.group(1));
                double endSec = Double.parseDouble(m.group(2));
                long startMs = Math.round(startSec * 1000.0);
                long endMs = Math.round(endSec * 1000.0);
                if (endMs > startMs) {
                    raw.add(new SyncTimeline.OffTopicSegment(startMs, endMs));
                }
            } catch (NumberFormatException ignored) {
                // skip malformed entry
            }
        }
        return SyncTimeline.mergeSegments(raw);
    }

    /** Fetches {@code music_offtopic} segments for {@code videoId} with memory/disk cache. */
    public static List<SyncTimeline.OffTopicSegment> fetchOffTopicSegments(Context ctx, String videoId) {
        if (!SyncTimeline.isValidVideoId(videoId)) {
            return Collections.emptyList();
        }
        String vid = videoId.trim();
        long now = System.currentTimeMillis();
        CacheEntry mem = MEM.get(vid);
        if (mem != null && now < mem.expiresAtMs) {
            return mem.segments;
        }
        if (ctx != null) {
            CacheEntry disk = loadFromDisk(ctx, vid, now);
            if (disk != null) {
                MEM.put(vid, disk);
                return disk.segments;
            }
        }

        List<SyncTimeline.OffTopicSegment> fetched = fetchRemote(vid);
        if (fetched == null) {
            // Network/timeout failure: do not cache permanently so a retry can succeed.
            return Collections.emptyList();
        }
        long ttl = fetched.isEmpty() ? MISS_TTL_MS : HIT_TTL_MS;
        CacheEntry entry = new CacheEntry(now + ttl, fetched);
        MEM.put(vid, entry);
        if (ctx != null) {
            saveToDisk(ctx, vid, entry);
        }
        return fetched;
    }

    private static List<SyncTimeline.OffTopicSegment> fetchRemote(String videoId) {
        HttpURLConnection conn = null;
        try {
            String url = API_BASE
                    + "?videoID=" + URLEncoder.encode(videoId, StandardCharsets.UTF_8.name())
                    + "&category=music_offtopic";
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", LrclibLyrics.USER_AGENT);
            int code = conn.getResponseCode();
            if (code == 404) {
                return Collections.emptyList();
            }
            if (code != 200) {
                return null;
            }
            try (InputStream in = conn.getInputStream();
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                return parseSkipSegmentsJson(sb.toString());
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static CacheEntry loadFromDisk(Context ctx, String vid, long nowMs) {
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = p.getString(vid, null);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            int sep = raw.indexOf('|');
            if (sep <= 0) return null;
            long exp = Long.parseLong(raw.substring(0, sep));
            if (nowMs >= exp) {
                return null;
            }
            String body = raw.substring(sep + 1);
            if (body.isEmpty()) {
                return new CacheEntry(exp, Collections.emptyList());
            }
            List<SyncTimeline.OffTopicSegment> segs = new ArrayList<>();
            for (String pair : body.split(",")) {
                int colon = pair.indexOf(':');
                if (colon <= 0 || colon >= pair.length() - 1) continue;
                long s = Long.parseLong(pair.substring(0, colon));
                long e = Long.parseLong(pair.substring(colon + 1));
                if (e > s) segs.add(new SyncTimeline.OffTopicSegment(s, e));
            }
            return new CacheEntry(exp, SyncTimeline.mergeSegments(segs));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static void saveToDisk(Context ctx, String vid, CacheEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(entry.expiresAtMs).append('|');
        for (int i = 0; i < entry.segments.size(); i++) {
            SyncTimeline.OffTopicSegment s = entry.segments.get(i);
            if (i > 0) sb.append(',');
            sb.append(s.startMs).append(':').append(s.endMs);
        }
        ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(vid, sb.toString())
                .apply();
    }

    public static void clearMemoryCache() {
        MEM.clear();
    }
}

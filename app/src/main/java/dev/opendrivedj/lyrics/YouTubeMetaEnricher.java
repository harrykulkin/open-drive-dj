package dev.opendrivedj.lyrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Enriches a YouTube video ID using YouTube Data API v3 {@code videos.list} (costs only 1 quota unit).
 * Returns title, channelTitle, description, parsed chapters, and optional duration hint.
 */
public final class YouTubeMetaEnricher {
    private static final String API_URL = "https://www.googleapis.com/youtube/v3/videos";
    private static final int TIMEOUT_MS = 5000;
    private static final int CACHE_MAX = 32;

    public static final class VideoMeta {
        public final String videoId;
        public final String title;
        public final String channelTitle;
        public final String description;
        public final List<DescriptionChapterParser.Chapter> chapters;

        public VideoMeta(String videoId, String title, String channelTitle, String description) {
            this.videoId = videoId == null ? "" : videoId;
            this.title = title == null ? "" : title;
            this.channelTitle = channelTitle == null ? "" : channelTitle;
            this.description = description == null ? "" : description;
            this.chapters = DescriptionChapterParser.parse(this.description);
        }
    }

    private static final Map<String, VideoMeta> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, VideoMeta>(CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, VideoMeta> eldest) {
                    return size() > CACHE_MAX;
                }
            });

    private YouTubeMetaEnricher() {
    }

    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Fetches {@code part=snippet} for a single video ID (1 quota unit).
     * Returns null when the API key is missing or the request fails.
     */
    public static VideoMeta enrich(String apiKey, String videoId) {
        if (apiKey == null || apiKey.trim().isEmpty() || videoId == null || videoId.trim().isEmpty()) {
            return null;
        }
        String id = videoId.trim();
        VideoMeta cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        HttpURLConnection conn = null;
        try {
            String url = API_URL + "?part=snippet&id=" + URLEncoder.encode(id, "UTF-8")
                    + "&key=" + URLEncoder.encode(apiKey.trim(), "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            String body;
            try (InputStream in = conn.getInputStream();
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                body = sb.toString();
            }
            JSONObject root = new JSONObject(body);
            JSONArray items = root.optJSONArray("items");
            if (items == null || items.length() == 0) {
                return null;
            }
            JSONObject snippet = items.getJSONObject(0).optJSONObject("snippet");
            if (snippet == null) {
                return null;
            }
            VideoMeta meta = new VideoMeta(
                    id,
                    snippet.optString("title", ""),
                    snippet.optString("channelTitle", ""),
                    snippet.optString("description", "")
            );
            CACHE.put(id, meta);
            return meta;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}

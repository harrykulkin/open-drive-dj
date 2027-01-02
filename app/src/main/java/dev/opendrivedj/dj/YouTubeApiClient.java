package dev.opendrivedj.dj;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Minimal BYOK YouTube Data API v3 client using Android built-in {@code org.json}.
 * Zero external dependencies. Requests up to 8 music results for {@link DjQueue} filtering.
 */
public final class YouTubeApiClient {
    private static final String SEARCH_URL = "https://www.googleapis.com/youtube/v3/search";
    private static final String CHANNELS_URL = "https://www.googleapis.com/youtube/v3/channels";
    private static final int TIMEOUT_MS = 6000;
    public static final int DEFAULT_MAX_RESULTS = 8;

    private static final ChannelIdCache CHANNEL_CACHE = new ChannelIdCache();

    public static final class SearchResult {
        public final String videoId;
        public final String title;
        public final String channelTitle;
        public final String watchUrl;

        public SearchResult(String videoId, String title, String channelTitle) {
            this.videoId = videoId;
            this.title = title;
            this.channelTitle = channelTitle;
            String built = YouTubeZeroKeyResolver.buildWatchUrl(videoId);
            this.watchUrl = built.isEmpty()
                    ? ("https://www.youtube.com/watch?v=" + videoId + "&autoplay=1")
                    : built;
        }

        public DjQueue.Item toQueueItem() {
            return new DjQueue.Item(videoId, title, channelTitle);
        }
    }

    private YouTubeApiClient() {
    }

    public static SearchResult searchTopMusicVideo(String apiKey, String query) {
        return searchTopMusicVideo(apiKey, query, null);
    }

    public static SearchResult searchTopMusicVideo(String apiKey, String query, String channelId) {
        List<SearchResult> results = searchMusicVideos(apiKey, query, channelId, DEFAULT_MAX_RESULTS);
        boolean preferSingles = !DjQueue.isCompilationRequested(query);
        SearchResult firstClean = null;
        for (SearchResult r : results) {
            if (DjQueue.isFilteredOut(r.title)) {
                continue;
            }
            if (firstClean == null) {
                firstClean = r;
            }
            if (!preferSingles || !DjQueue.isCompilationItem(r.title)) {
                return r;
            }
        }
        if (firstClean != null) {
            return firstClean;
        }
        return results.isEmpty() ? null : results.get(0);
    }

    public static List<SearchResult> searchMusicVideos(
            String apiKey,
            String query,
            String channelId,
            int maxResults) {
        if (apiKey == null || apiKey.trim().isEmpty() || query == null || query.trim().isEmpty()) {
            return Collections.emptyList();
        }
        int limit = Math.max(1, Math.min(25, maxResults));
        List<SearchResult> out = new ArrayList<>();
        try {
            String url = SEARCH_URL
                    + "?part=snippet&type=video&videoCategoryId=10&maxResults=" + limit
                    + "&q=" + URLEncoder.encode(query.trim(), "UTF-8")
                    + ((channelId != null && !channelId.trim().isEmpty())
                        ? "&channelId=" + URLEncoder.encode(channelId.trim(), "UTF-8")
                        : "")
                    + "&key=" + URLEncoder.encode(apiKey.trim(), "UTF-8");
            String body = httpGet(url);
            if (body == null) return out;
            JSONObject root = new JSONObject(body);
            JSONArray items = root.optJSONArray("items");
            if (items == null) return out;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                JSONObject idObj = item.optJSONObject("id");
                JSONObject snippet = item.optJSONObject("snippet");
                if (idObj == null || snippet == null) continue;
                String videoId = idObj.optString("videoId", "");
                if (videoId.length() != 11) continue;
                out.add(new SearchResult(
                        videoId,
                        snippet.optString("title", query),
                        snippet.optString("channelTitle", "")
                ));
            }
        } catch (Exception ignored) {
            return out;
        }
        return out;
    }

    public static String resolveChannelId(String apiKey, String handle) {
        if (apiKey == null || apiKey.trim().isEmpty() || handle == null || handle.trim().isEmpty()) {
            return null;
        }
        long now = System.currentTimeMillis();
        String cached = CHANNEL_CACHE.get(handle, now);
        if (cached != null) {
            return cached;
        }
        try {
            String url = CHANNELS_URL
                    + "?part=id&forHandle=" + URLEncoder.encode(handle.trim(), "UTF-8")
                    + "&key=" + URLEncoder.encode(apiKey.trim(), "UTF-8");
            String body = httpGet(url);
            if (body == null) return null;
            JSONObject root = new JSONObject(body);
            JSONArray items = root.optJSONArray("items");
            if (items == null || items.length() == 0) return null;
            String channelId = items.getJSONObject(0).optString("id", "");
            if (!channelId.isEmpty()) {
                CHANNEL_CACHE.put(handle, channelId, now);
                return channelId;
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream();
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Opt-in parser and BYOK YouTube {@code commentThreads.list} fetcher (1 quota unit)
 * for timestamped tracklists posted inside YouTube comments.
 * Only used when the user explicitly enables the comment tracklist option in Settings
 * and provides a YouTube Data API v3 key.
 */
public final class CommentTracklistParser {
    private static final String API_URL = "https://www.googleapis.com/youtube/v3/commentThreads";
    private static final int TIMEOUT_MS = 5_000;
    private static final int CACHE_MAX = 32;

    private static final Map<String, List<DescriptionChapterParser.Chapter>> CACHE =
            Collections.synchronizedMap(
                    new LinkedHashMap<String, List<DescriptionChapterParser.Chapter>>(CACHE_MAX + 2, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(
                                Map.Entry<String, List<DescriptionChapterParser.Chapter>> eldest) {
                            return size() > CACHE_MAX;
                        }
                    });

    private CommentTracklistParser() {
    }

    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Fetches top-level comments via {@code commentThreads.list} (1 quota unit) and parses
     * the best timestamped tracklist. Returns an empty list if no API key is configured,
     * the request fails, or no valid tracklist comment is found.
     */
    public static List<DescriptionChapterParser.Chapter> fetchAndParse(String apiKey, String videoId) {
        if (apiKey == null || apiKey.trim().isEmpty() || videoId == null || videoId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String id = videoId.trim();
        List<DescriptionChapterParser.Chapter> cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        HttpURLConnection conn = null;
        try {
            String url = API_URL
                    + "?part=snippet&order=relevance&maxResults=20&textFormat=plainText"
                    + "&videoId=" + URLEncoder.encode(id, "UTF-8")
                    + "&key=" + URLEncoder.encode(apiKey.trim(), "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) {
                return Collections.emptyList();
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
            List<String> comments = extractCommentTextsFromJson(body);
            List<DescriptionChapterParser.Chapter> parsed = parseBestFromComments(comments);
            CACHE.put(id, parsed);
            return parsed;
        } catch (Exception ignored) {
            return Collections.emptyList();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static List<String> extractCommentTextsFromJson(String jsonBody) {
        if (jsonBody == null || jsonBody.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(jsonBody);
            JSONArray items = root.optJSONArray("items");
            if (items == null) {
                return out;
            }
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                JSONObject snippet = item.optJSONObject("snippet");
                if (snippet == null) continue;
                JSONObject top = snippet.optJSONObject("topLevelComment");
                if (top == null) continue;
                JSONObject topSnippet = top.optJSONObject("snippet");
                if (topSnippet == null) continue;
                String text = topSnippet.optString("textOriginal", "");
                if (text.isEmpty()) {
                    text = topSnippet.optString("textDisplay", "");
                }
                if (!text.isEmpty()) {
                    out.add(text);
                }
            }
        } catch (Exception ignored) {
            return out;
        }
        return out;
    }

    /**
     * Parses the best tracklist (>= 2 timestamped entries) from a list of comment bodies.
     */
    public static List<DescriptionChapterParser.Chapter> parseBestFromComments(List<String> comments) {
        if (comments == null || comments.isEmpty()) {
            return Collections.emptyList();
        }
        List<DescriptionChapterParser.Chapter> best = Collections.emptyList();
        for (String comment : comments) {
            if (comment == null || comment.trim().isEmpty()) continue;
            List<DescriptionChapterParser.Chapter> parsed = DescriptionChapterParser.parse(comment);
            if (parsed.size() >= 2 && parsed.size() > best.size()) {
                best = parsed;
            }
        }
        return best;
    }

    /**
     * Convenience wrapper for a single raw comment text block.
     */
    public static List<DescriptionChapterParser.Chapter> parse(String commentText) {
        if (commentText == null || commentText.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<DescriptionChapterParser.Chapter> parsed = DescriptionChapterParser.parse(commentText);
        return parsed.size() >= 2 ? parsed : Collections.emptyList();
    }
}

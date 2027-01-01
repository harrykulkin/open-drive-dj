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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Android-side LRCLIB HTTP fetcher backed by {@link LrclibLyrics}.
 * Uses Android's built-in {@code org.json} so runtime dependencies remain zero.
 */
public final class LrclibFetcher {
    private static final int TIMEOUT_MS = 5000;

    private LrclibFetcher() {
    }

    public static LrclibLyrics.Track fetch(String rawTitle, String rawArtist, long durationMs) {
        LrclibLyrics.Extracted ext = LrclibLyrics.extractCandidates(rawTitle, rawArtist);
        if (ext.titles.isEmpty()) {
            return null;
        }
        String primaryTitle = ext.titles.get(0);
        String primaryArtist = ext.artists.isEmpty() ? "" : ext.artists.get(0);
        String cacheKey = (primaryTitle + "|" + primaryArtist).toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        if (LrclibLyrics.hasFreshEntry(cacheKey, now)) {
            return LrclibLyrics.getCached(cacheKey, now);
        }

        List<String> queryUrls = buildSearchUrls(ext);
        LrclibLyrics.Track best = null;
        double bestScore = -1.0;
        Set<Long> seenIds = new HashSet<>();

        for (String url : queryUrls) {
            String body = httpGet(url);
            if (body == null || !body.startsWith("[")) continue;
            try {
                JSONArray arr = new JSONArray(body);
                for (int i = 0; i < Math.min(arr.length(), 15); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    long id = obj.optLong("id", -1L);
                    if (id >= 0 && !seenIds.add(id)) continue;
                    LrclibLyrics.Track tr = parseRecord(obj, primaryTitle, primaryArtist);
                    if (tr == null) continue;
                    double[] sc = LrclibLyrics.scoreCandidateDetailed(
                            tr.title, tr.artist, tr.synced, obj.optDouble("duration", 0.0), ext, durationMs);
                    if (sc[1] >= 0.45 && sc[0] > bestScore) {
                        bestScore = sc[0];
                        best = tr;
                    }
                }
            } catch (Exception ignored) {
                // try next query
            }
            if (best != null && best.synced && bestScore >= 0.88) {
                break;
            }
        }

        double minScore = ext.artists.isEmpty() ? 0.62 : 0.55;
        LrclibLyrics.Track result = (best != null && bestScore >= minScore) ? best : null;
        LrclibLyrics.putCache(cacheKey, result, now);
        return result;
    }

    private static List<String> buildSearchUrls(LrclibLyrics.Extracted ext) {
        List<String> urls = new ArrayList<>();
        try {
            String t0 = ext.titles.get(0);
            String a0 = ext.artists.isEmpty() ? "" : ext.artists.get(0);
            if (!a0.isEmpty()) {
                urls.add(LrclibLyrics.API_SEARCH + "?track_name=" + URLEncoder.encode(t0, "UTF-8")
                        + "&artist_name=" + URLEncoder.encode(a0, "UTF-8"));
                if (ext.artists.size() > 1) {
                    urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(ext.artists.get(1) + " " + t0, "UTF-8"));
                }
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(a0 + " " + t0, "UTF-8"));
            }
            urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(t0, "UTF-8"));
            String[] words = t0.split("\\s+");
            if (ext.artists.isEmpty() && words.length >= 2) {
                StringBuilder rest = new StringBuilder();
                for (int i = 1; i < words.length; i++) {
                    if (i > 1) rest.append(' ');
                    rest.append(words[i]);
                }
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(rest.toString(), "UTF-8"));
            }
            if (ext.titles.size() > 1) {
                String qAlt = a0.isEmpty() ? ext.titles.get(1) : (a0 + " " + ext.titles.get(1));
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(qAlt, "UTF-8"));
            }
        } catch (Exception ignored) {
            // UTF-8 is always supported
        }
        return urls.size() > 5 ? urls.subList(0, 5) : urls;
    }

    private static LrclibLyrics.Track parseRecord(JSONObject obj, String fallbackTitle, String fallbackArtist) {
        String t = obj.optString("trackName", fallbackTitle);
        String a = obj.optString("artistName", fallbackArtist);
        String synced = obj.optString("syncedLyrics", "").trim();
        if (!synced.isEmpty()) {
            List<LrclibLyrics.Line> lines = LrclibLyrics.parseLrc(synced);
            if (!lines.isEmpty()) {
                return new LrclibLyrics.Track(t, a, lines, true);
            }
        }
        return LrclibLyrics.parsePlainLyrics(t, a, obj.optString("plainLyrics", ""));
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", LrclibLyrics.USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = conn.getInputStream();
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                return sb.toString();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}

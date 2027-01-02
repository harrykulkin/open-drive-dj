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
import java.util.List;

/**
 * Opt-in fallback lyrics providers (NetEase Cloud Music / QQ Music).
 * Disabled by default for privacy; only invoked when the user enables
 * "Fallback providers (NetEase / QQ)" in Settings.
 */
public final class FallbackLyricsFetcher {
    private static final int TIMEOUT_MS = 5000;

    private FallbackLyricsFetcher() {
    }

    public static LrclibLyrics.Track fetch(String title, String artist, long durationMs) {
        if (title == null || title.trim().isEmpty()) {
            return null;
        }
        String query = (artist == null || artist.trim().isEmpty())
                ? title.trim()
                : (artist.trim() + " " + title.trim());
        LrclibLyrics.Track netease = fetchNetEase(query, title, artist, durationMs);
        if (netease != null) {
            return netease;
        }
        return fetchQq(query, title, artist, durationMs);
    }

    private static LrclibLyrics.Track fetchNetEase(String query, String title, String artist, long durationMs) {
        try {
            String searchUrl = "https://music.163.com/api/search/get?type=1&limit=3&s="
                    + URLEncoder.encode(query, "UTF-8");
            String body = httpGet(searchUrl, "https://music.163.com/");
            if (body == null) return null;
            JSONObject root = new JSONObject(body);
            JSONObject result = root.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            if (songs == null || songs.length() == 0) return null;
            JSONObject first = songs.optJSONObject(0);
            if (first == null) return null;
            long songId = first.optLong("id", -1L);
            if (songId <= 0L) return null;
            String lrcUrl = "https://music.163.com/api/song/lyric?id=" + songId + "&lv=1";
            String lrcBody = httpGet(lrcUrl, "https://music.163.com/");
            if (lrcBody == null) return null;
            JSONObject lrcRoot = new JSONObject(lrcBody);
            JSONObject lrcObj = lrcRoot.optJSONObject("lrc");
            String lrc = lrcObj == null ? "" : lrcObj.optString("lyric", "").trim();
            if (lrc.isEmpty()) return null;
            long dur = first.optLong("duration", durationMs);
            return parseTrack(title, artist, lrc, dur);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static LrclibLyrics.Track fetchQq(String query, String title, String artist, long durationMs) {
        try {
            String searchUrl = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=3&format=json&w="
                    + URLEncoder.encode(query, "UTF-8");
            String body = httpGet(searchUrl, "https://y.qq.com/");
            if (body == null) return null;
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            JSONObject song = data == null ? null : data.optJSONObject("song");
            JSONArray list = song == null ? null : song.optJSONArray("list");
            if (list == null || list.length() == 0) return null;
            JSONObject first = list.optJSONObject(0);
            if (first == null) return null;
            String mid = first.optString("songmid", "");
            if (mid.isEmpty()) return null;
            String lrcUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?nobase64=1&format=json&songmid="
                    + URLEncoder.encode(mid, "UTF-8");
            String lrcBody = httpGet(lrcUrl, "https://y.qq.com/");
            if (lrcBody == null) return null;
            JSONObject lrcRoot = new JSONObject(lrcBody);
            String lrc = lrcRoot.optString("lyric", "").trim();
            if (lrc.isEmpty()) return null;
            long dur = first.optLong("interval", 0L) * 1000L;
            return parseTrack(title, artist, lrc, dur > 0 ? dur : durationMs);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static LrclibLyrics.Track parseTrack(String title, String artist, String lrc, long durationMs) {
        if (lrc == null || lrc.trim().isEmpty()) {
            return null;
        }
        List<LrclibLyrics.Line> lines = LrclibLyrics.parseLrc(lrc);
        if (!lines.isEmpty()) {
            return new LrclibLyrics.Track(title, artist, lines, true, durationMs, "", false);
        }
        LrclibLyrics.Track plain = LrclibLyrics.parsePlainLyrics(title, artist, lrc);
        if (plain == null) {
            return null;
        }
        return new LrclibLyrics.Track(plain.title, plain.artist, plain.lines, false, durationMs, "", false);
    }

    private static String httpGet(String urlStr, String referer) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", LrclibLyrics.USER_AGENT);
            conn.setRequestProperty("Referer", referer);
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

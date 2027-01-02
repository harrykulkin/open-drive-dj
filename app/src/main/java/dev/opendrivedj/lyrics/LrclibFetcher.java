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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Android-side LRCLIB HTTP fetcher backed by {@link LrclibLyrics}.
 * Supports 1-hour loop stripping + modulo sync badge, cover/remake title-only original fallback,
 * and opt-in NetEase/QQ fallback providers (default OFF).
 */
public final class LrclibFetcher {
    private static final int CONNECT_TIMEOUT_MS = 3_000;
    private static final int READ_TIMEOUT_MS = 4_000;
    private static final long MAX_TOTAL_FETCH_MS = 10_000L;
    private static final long MASHUP_FETCH_BUDGET_MS = 4_000L;

    private LrclibFetcher() {
    }

    public static LrclibLyrics.Track fetch(String rawTitle, String rawArtist, long durationMs) {
        return fetch(rawTitle, rawArtist, durationMs, false, null);
    }

    public static LrclibLyrics.Track fetch(
            String rawTitle,
            String rawArtist,
            long durationMs,
            boolean allowFallbackProviders) {
        return fetch(rawTitle, rawArtist, durationMs, allowFallbackProviders, null);
    }

    public static LrclibLyrics.Track fetch(
            String rawTitle,
            String rawArtist,
            long durationMs,
            boolean allowFallbackProviders,
            BooleanSupplier cancelled) {
        if (shouldStop(0L, cancelled)) {
            return null;
        }
        boolean loopMode = LrclibLyrics.isLoopTitle(rawTitle);
        String queryTitle = loopMode ? LrclibLyrics.stripLoopNoise(rawTitle) : rawTitle;
        if (queryTitle == null || queryTitle.trim().isEmpty()) {
            queryTitle = rawTitle;
        }
        boolean mashupMode = LrclibLyrics.isMultiSongTitle(queryTitle, rawArtist);
        LrclibLyrics.Extracted ext = LrclibLyrics.extractCandidates(queryTitle, rawArtist);
        if (ext.titles.isEmpty()) {
            return null;
        }
        String primaryTitle = ext.titles.get(0);
        String primaryArtist = ext.artists.isEmpty() ? "" : ext.artists.get(0);
        String cacheKey = (primaryTitle + "|" + primaryArtist + "|" + loopMode + "|" + allowFallbackProviders)
                .toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        if (LrclibLyrics.hasFreshEntry(cacheKey, now)) {
            return LrclibLyrics.getCached(cacheKey, now);
        }

        long budgetMs = mashupMode ? MASHUP_FETCH_BUDGET_MS : MAX_TOTAL_FETCH_MS;
        long deadlineMs = System.nanoTime() + budgetMs * 1_000_000L;

        List<String> queryUrls = buildSearchUrls(ext);
        if (mashupMode && queryUrls.size() > 2) {
            queryUrls = queryUrls.subList(0, 2);
        }
        LrclibLyrics.Track best = null;
        double bestScore = -1.0;
        boolean matchedOriginalFallback = false;
        Set<Long> seenIds = new HashSet<>();

        for (String url : queryUrls) {
            if (shouldStop(deadlineMs, cancelled)) {
                break;
            }
            String body = httpGet(url, remainingTimeoutMs(deadlineMs));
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
                            tr.title, tr.artist, tr.synced, obj.optDouble("duration", 0.0), ext,
                            loopMode ? 0L : durationMs);
                    if (sc[1] >= 0.45 && sc[0] > bestScore) {
                        bestScore = sc[0];
                        best = tr;
                        matchedOriginalFallback = false;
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
        long effDurationMs = loopMode ? 0L : durationMs;
        LrclibLyrics.Track result = (best != null && bestScore >= minScore) ? best : null;

        // Progressive trailing-token drop fallback for unknown award/event/stage tails.
        // Skip for mashup/medley ("A + B") titles so we don't stall or falsely match just "A".
        if (result == null && !mashupMode && !primaryTitle.isEmpty() && !shouldStop(deadlineMs, cancelled)) {
            List<String> dropCands = LrclibLyrics.trailingTokenDropCandidates(primaryTitle, 3);
            for (String shortTitle : dropCands) {
                if (shouldStop(deadlineMs, cancelled)) {
                    break;
                }
                LrclibLyrics.Extracted shortExt = new LrclibLyrics.Extracted(
                        Collections.singletonList(shortTitle), ext.artists);
                List<String> dropUrls = buildDropFallbackUrls(shortTitle, primaryArtist);
                double dropBestScore = -1.0;
                LrclibLyrics.Track dropBest = null;
                Set<Long> dropSeen = new HashSet<>();
                for (String url : dropUrls) {
                    if (shouldStop(deadlineMs, cancelled)) {
                        break;
                    }
                    String body = httpGet(url, remainingTimeoutMs(deadlineMs));
                    if (body == null || !body.startsWith("[")) continue;
                    try {
                        JSONArray arr = new JSONArray(body);
                        for (int i = 0; i < Math.min(arr.length(), 15); i++) {
                            JSONObject obj = arr.optJSONObject(i);
                            if (obj == null) continue;
                            long id = obj.optLong("id", -1L);
                            if (id >= 0 && !dropSeen.add(id)) continue;
                            double candDurSec = obj.optDouble("duration", 0.0);
                            if (!LrclibLyrics.isDurationCompatible(effDurationMs, candDurSec, 25.0)) {
                                continue;
                            }
                            LrclibLyrics.Track tr = parseRecord(obj, shortTitle, primaryArtist);
                            if (tr == null) continue;
                            double[] sc = LrclibLyrics.scoreCandidateDetailed(
                                    tr.title, tr.artist, tr.synced, candDurSec, shortExt, effDurationMs);
                            boolean ok = ext.artists.isEmpty()
                                    ? (sc[1] >= 0.85 && sc[0] >= 0.78)
                                    : (sc[1] >= 0.72 && sc[2] >= 0.45 && sc[0] >= 0.68);
                            if (ok && sc[0] > dropBestScore) {
                                dropBestScore = sc[0];
                                dropBest = tr;
                            }
                        }
                    } catch (Exception ignored) {
                        // try next url
                    }
                    if (dropBest != null && dropBest.synced && dropBestScore >= 0.88) {
                        break;
                    }
                }
                if (dropBest != null) {
                    result = dropBest;
                    matchedOriginalFallback = false;
                    break;
                }
            }
        }

        // Remake / cover original-lyrics fallback: retry title-only when artist+title fails.
        if (result == null && !mashupMode && !ext.artists.isEmpty() && !primaryTitle.isEmpty()
                && !shouldStop(deadlineMs, cancelled)) {
            LrclibLyrics.Extracted titleOnly = new LrclibLyrics.Extracted(ext.titles, new ArrayList<>());
            String fbUrl = buildTitleOnlyUrl(primaryTitle);
            if (fbUrl != null) {
                String body = httpGet(fbUrl, remainingTimeoutMs(deadlineMs));
                if (body != null && body.startsWith("[")) {
                    try {
                        JSONArray arr = new JSONArray(body);
                        double fbBestScore = -1.0;
                        LrclibLyrics.Track fbBest = null;
                        for (int i = 0; i < Math.min(arr.length(), 15); i++) {
                            JSONObject obj = arr.optJSONObject(i);
                            if (obj == null) continue;
                            double candDurSec = obj.optDouble("duration", 0.0);
                            LrclibLyrics.Track tr = parseRecord(obj, primaryTitle, primaryArtist);
                            if (tr == null) continue;
                            double[] fullSc = LrclibLyrics.scoreCandidateDetailed(
                                    tr.title, tr.artist, tr.synced, candDurSec, ext, effDurationMs);
                            if (fullSc[2] < 0.30
                                    && !LrclibLyrics.isDurationCompatible(effDurationMs, candDurSec, 35.0)) {
                                continue;
                            }
                            double[] sc = LrclibLyrics.scoreCandidateDetailed(
                                    tr.title, tr.artist, tr.synced, candDurSec, titleOnly, effDurationMs);
                            if (sc[1] >= 0.72 && sc[0] > fbBestScore) {
                                fbBestScore = sc[0];
                                fbBest = tr;
                            }
                        }
                        if (fbBest != null && fbBestScore >= 0.68) {
                            result = fbBest;
                            matchedOriginalFallback = true;
                        }
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            }
        }

        // Opt-in fallback providers (NetEase / QQ), default OFF.
        if (result == null && allowFallbackProviders && !mashupMode && !shouldStop(deadlineMs, cancelled)) {
            result = FallbackLyricsFetcher.fetch(primaryTitle, primaryArtist, loopMode ? 0L : durationMs);
        }

        if (shouldStop(0L, cancelled)) {
            return null;
        }

        if (result != null) {
            String badge = LrclibLyrics.combineBadges(
                    matchedOriginalFallback ? LrclibLyrics.BADGE_ORIGINAL : "",
                    loopMode ? LrclibLyrics.BADGE_LOOP : "");
            if (!badge.isEmpty() || loopMode) {
                result = result.withBadgeAndLoop(badge, loopMode);
            }
        }
        LrclibLyrics.putCache(cacheKey, result, now);
        return result;
    }

    private static boolean shouldStop(long deadlineNano, BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            return true;
        }
        return deadlineNano > 0L && System.nanoTime() >= deadlineNano;
    }

    private static int remainingTimeoutMs(long deadlineNano) {
        if (deadlineNano <= 0L) {
            return READ_TIMEOUT_MS;
        }
        long remMs = (deadlineNano - System.nanoTime()) / 1_000_000L;
        if (remMs <= 200L) {
            return 200;
        }
        return (int) Math.min(READ_TIMEOUT_MS, remMs);
    }

    private static String buildTitleOnlyUrl(String title) {
        try {
            return LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(title, "UTF-8");
        } catch (Exception ignored) {
            return null;
        }
    }

    private static List<String> buildDropFallbackUrls(String shortTitle, String artist) {
        List<String> urls = new ArrayList<>();
        try {
            if (artist != null && !artist.isEmpty()) {
                urls.add(LrclibLyrics.API_SEARCH + "?track_name=" + URLEncoder.encode(shortTitle, "UTF-8")
                        + "&artist_name=" + URLEncoder.encode(artist, "UTF-8"));
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(artist + " " + shortTitle, "UTF-8"));
            } else {
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(shortTitle, "UTF-8"));
            }
        } catch (Exception ignored) {
            // UTF-8 is always supported
        }
        return urls;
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
            if (!a0.isEmpty()) {
                urls.add(LrclibLyrics.API_SEARCH + "?q=" + URLEncoder.encode(a0, "UTF-8"));
            }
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
        long durMs = Math.round(obj.optDouble("duration", 0.0) * 1000.0);
        String synced = obj.optString("syncedLyrics", "").trim();
        if (!synced.isEmpty()) {
            List<LrclibLyrics.Line> lines = LrclibLyrics.parseLrc(synced);
            if (!lines.isEmpty()) {
                return new LrclibLyrics.Track(t, a, lines, true, durMs, "", false);
            }
        }
        LrclibLyrics.Track plain = LrclibLyrics.parsePlainLyrics(t, a, obj.optString("plainLyrics", ""));
        if (plain != null) {
            return new LrclibLyrics.Track(t, a, plain.lines, false, durMs, "", false);
        }
        return null;
    }

    private static String httpGet(String urlStr, int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            int connectMs = Math.min(CONNECT_TIMEOUT_MS, Math.max(200, readTimeoutMs));
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(Math.max(200, readTimeoutMs));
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

package dev.opendrivedj.dj;

import dev.opendrivedj.settings.SecureSettingsStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BYOK LLM REST client supporting OpenAI-compatible chat completions and Gemini REST API.
 * Produces structured lightweight JSON plans: {mode, queries[], artist_handle, spoken_intro}.
 * Uses pure {@code HttpURLConnection} + Android {@code org.json} (zero external dependencies).
 */
public final class DjLlmClient {
    private static final int TIMEOUT_MS = 8000;
    private static final String GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    public static final String DEFAULT_GEMINI_MODEL = "gemini-2.5-flash";

    private static final Pattern JSON_STR_FIELD = Pattern.compile("\"%s\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern QUERIES_ARRAY_RE = Pattern.compile("\"queries\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL);
    private static final Pattern QUOTED_ELEM_RE = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");

    public static final class DjPlan {
        public final String mode;
        public final List<String> queries;
        public final String artistHandle;
        public final String spokenIntro;

        public DjPlan(String mode, List<String> queries, String artistHandle, String spokenIntro) {
            this.mode = (mode == null || mode.trim().isEmpty()) ? "single" : mode.trim();
            this.queries = queries == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(queries));
            this.artistHandle = artistHandle == null ? "" : artistHandle.trim();
            this.spokenIntro = spokenIntro == null ? "" : spokenIntro.trim();
        }

        public String primaryQuery(String fallback) {
            return queries.isEmpty() ? (fallback == null ? "" : fallback) : queries.get(0);
        }
    }

    private DjLlmClient() {
    }

    /**
     * Pure-JVM parser for lightweight DJ plan JSON (works with or without markdown code fences).
     * Falls back cleanly to single-query mode when plain text is returned.
     */
    public static DjPlan parsePlanJson(String rawText, String fallbackQuery) {
        if (rawText == null || rawText.trim().isEmpty()) {
            List<String> fb = (fallbackQuery == null || fallbackQuery.trim().isEmpty())
                    ? Collections.emptyList()
                    : Collections.singletonList(fallbackQuery.trim());
            return new DjPlan("single", fb, "", "");
        }
        String text = rawText.trim();
        // Strip markdown fences if present
        if (text.startsWith("```")) {
            int firstNl = text.indexOf('\n');
            if (firstNl > 0) text = text.substring(firstNl + 1);
            int endFence = text.lastIndexOf("```");
            if (endFence >= 0) text = text.substring(0, endFence);
            text = text.trim();
        }
        int braceStart = text.indexOf('{');
        int braceEnd = text.lastIndexOf('}');
        if (braceStart >= 0 && braceEnd > braceStart) {
            String json = text.substring(braceStart, braceEnd + 1);
            String mode = extractStringField(json, "mode");
            String handle = extractStringField(json, "artist_handle");
            String intro = extractStringField(json, "spoken_intro");
            List<String> queries = extractQueriesArray(json);
            if (queries.isEmpty() && fallbackQuery != null && !fallbackQuery.trim().isEmpty()) {
                queries.add(fallbackQuery.trim());
            }
            return new DjPlan(mode.isEmpty() ? (queries.size() > 1 ? "playlist" : "single") : mode,
                    queries, handle, intro);
        }
        // Plain single-line response fallback
        return new DjPlan("single", Collections.singletonList(text), "", "");
    }

    private static String extractStringField(String json, String key) {
        Pattern p = Pattern.compile(String.format(JSON_STR_FIELD.pattern(), Pattern.quote(key)));
        Matcher m = p.matcher(json);
        return m.find() ? unescapeJson(m.group(1)).trim() : "";
    }

    private static List<String> extractQueriesArray(String json) {
        List<String> out = new ArrayList<>();
        Matcher arr = QUERIES_ARRAY_RE.matcher(json);
        if (!arr.find()) {
            return out;
        }
        String body = arr.group(1);
        Matcher item = QUOTED_ELEM_RE.matcher(body);
        while (item.find()) {
            String q = unescapeJson(item.group(1)).trim();
            if (!q.isEmpty()) {
                out.add(q);
            }
        }
        return out;
    }

    private static String unescapeJson(String s) {
        return s.replace("\\\"", "\"")
                .replace("\\n", " ")
                .replace("\\r", " ")
                .replace("\\\\", "\\");
    }

    /**
     * Requests a structured JSON DJ plan from the configured BYOK LLM.
     */
    public static DjPlan planFromUtterance(
            SecureSettingsStore.LlmProvider provider,
            String apiKey,
            String baseUrl,
            String model,
            String utterance,
            List<String> favorites) {
        String safeUtt = utterance == null ? "" : utterance.trim();
        if (provider == null || provider == SecureSettingsStore.LlmProvider.NONE
                || apiKey == null || apiKey.trim().isEmpty()
                || safeUtt.isEmpty()) {
            return null;
        }
        String sysPrompt = "You are a concise driving music DJ. Reply with ONLY valid JSON: "
                + "{\"mode\":\"single|playlist|channel\",\"queries\":[\"...\"],\"artist_handle\":\"@optional\",\"spoken_intro\":\"short sentence\"}. "
                + "No markdown fences, no extra text.";
        String userPrompt = "Request: " + safeUtt;
        if (favorites != null && !favorites.isEmpty()) {
            userPrompt += "\nRecent favorites: " + String.join(", ", favorites);
        }
        String raw = provider == SecureSettingsStore.LlmProvider.GEMINI_REST
                ? callGemini(apiKey.trim(), model, sysPrompt, userPrompt)
                : callOpenAiCompat(apiKey.trim(), baseUrl, model, sysPrompt, userPrompt);
        if (raw == null) {
            return null;
        }
        return parsePlanJson(raw, safeUtt);
    }

    /** Backward-compatible single-query wrapper. */
    public static String refineSearchQuery(
            SecureSettingsStore.LlmProvider provider,
            String apiKey,
            String baseUrl,
            String model,
            String utterance,
            List<String> favorites) {
        DjPlan plan = planFromUtterance(provider, apiKey, baseUrl, model, utterance, favorites);
        if (plan == null || plan.queries.isEmpty()) {
            return null;
        }
        return plan.queries.get(0);
    }

    private static String callOpenAiCompat(String apiKey, String baseUrl, String model, String sys, String user) {
        String root = (baseUrl == null || baseUrl.trim().isEmpty())
                ? "https://api.openai.com/v1"
                : baseUrl.trim().replaceAll("/+$", "");
        String mdl = (model == null || model.trim().isEmpty()) ? "gpt-4o-mini" : model.trim();
        try {
            JSONObject payload = new JSONObject();
            payload.put("model", mdl);
            payload.put("temperature", 0.3);
            payload.put("max_tokens", 160);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", sys));
            msgs.put(new JSONObject().put("role", "user").put("content", user));
            payload.put("messages", msgs);

            String resp = httpPostJson(root + "/chat/completions", payload.toString(), "Bearer " + apiKey);
            if (resp == null) return null;
            JSONObject obj = new JSONObject(resp);
            JSONArray choices = obj.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return null;
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            String text = msg == null ? "" : msg.optString("content", "").trim();
            return text.isEmpty() ? null : text;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String callGemini(String apiKey, String model, String sys, String user) {
        String mdl = (model == null || model.trim().isEmpty()) ? DEFAULT_GEMINI_MODEL : model.trim();
        try {
            String url = GEMINI_BASE + URLEncoder.encode(mdl, "UTF-8")
                    + ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8");
            JSONObject payload = new JSONObject();
            JSONArray contents = new JSONArray();
            JSONObject part = new JSONObject().put("text", sys + "\n\n" + user);
            contents.put(new JSONObject().put("parts", new JSONArray().put(part)));
            payload.put("contents", contents);

            String resp = httpPostJson(url, payload.toString(), null);
            if (resp == null) return null;
            JSONObject obj = new JSONObject(resp);
            JSONArray cands = obj.optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return null;
            JSONObject content = cands.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) return null;
            String text = parts.getJSONObject(0).optString("text", "").trim();
            return text.isEmpty() ? null : text;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String httpPostJson(String urlStr, String jsonBody, String authHeader) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            if (authHeader != null && !authHeader.isEmpty()) {
                conn.setRequestProperty("Authorization", authHeader);
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                return null;
            }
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

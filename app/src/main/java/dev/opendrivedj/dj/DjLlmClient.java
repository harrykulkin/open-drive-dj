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
import java.util.List;

/**
 * BYOK LLM REST client supporting OpenAI-compatible chat completions and Gemini REST API.
 * Uses pure {@code HttpURLConnection} + Android {@code org.json} (zero external dependencies).
 */
public final class DjLlmClient {
    private static final int TIMEOUT_MS = 8000;
    private static final String GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";

    private DjLlmClient() {
    }

    /**
     * Asks the configured BYOK LLM to turn a natural driving utterance into a concise YouTube search query.
     * Returns null when no LLM is configured or the request fails.
     */
    public static String refineSearchQuery(
            SecureSettingsStore.LlmProvider provider,
            String apiKey,
            String baseUrl,
            String model,
            String utterance,
            List<String> favorites) {
        if (provider == null || provider == SecureSettingsStore.LlmProvider.NONE
                || apiKey == null || apiKey.trim().isEmpty()
                || utterance == null || utterance.trim().isEmpty()) {
            return null;
        }
        String sysPrompt = "You are a concise driving music DJ. Reply with ONLY a single YouTube music search query (no quotes, no extra commentary).";
        String userPrompt = "Request: " + utterance.trim();
        if (favorites != null && !favorites.isEmpty()) {
            userPrompt += "\nRecent favorites: " + String.join(", ", favorites);
        }
        if (provider == SecureSettingsStore.LlmProvider.GEMINI_REST) {
            return callGemini(apiKey.trim(), model, sysPrompt, userPrompt);
        }
        return callOpenAiCompat(apiKey.trim(), baseUrl, model, sysPrompt, userPrompt);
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
            payload.put("max_tokens", 64);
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
        String mdl = (model == null || model.trim().isEmpty()) ? "gemini-2.0-flash" : model.trim();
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

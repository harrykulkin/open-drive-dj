package dev.opendrivedj.dj;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Local-only listening taste store kept in private SharedPreferences.
 * Never uploaded or shared externally.
 */
public final class LocalTasteStore {
    private static final String PREFS = "opendrivedj_taste";
    private static final int MAX_RECENT = 20;
    private static final String KEY_RECENT = "recent_queries";

    private LocalTasteStore() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void recordPlay(Context ctx, String queryOrArtist) {
        if (ctx == null || queryOrArtist == null || queryOrArtist.trim().isEmpty()) {
            return;
        }
        String clean = queryOrArtist.trim();
        SharedPreferences sp = prefs(ctx);
        int count = sp.getInt("cnt:" + clean, 0) + 1;
        String recent = sp.getString(KEY_RECENT, "");
        List<String> items = new ArrayList<>();
        items.add(clean);
        if (!recent.isEmpty()) {
            for (String s : recent.split("\n")) {
                if (!s.trim().isEmpty() && !s.equals(clean) && items.size() < MAX_RECENT) {
                    items.add(s.trim());
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(items.get(i));
        }
        sp.edit().putInt("cnt:" + clean, count).putString(KEY_RECENT, sb.toString()).apply();
    }

    public static List<String> topFavorites(Context ctx, int limit) {
        if (ctx == null || limit <= 0) {
            return Collections.emptyList();
        }
        Map<String, ?> all = prefs(ctx).getAll();
        List<Map.Entry<String, Integer>> scored = new ArrayList<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith("cnt:") && e.getValue() instanceof Integer) {
                scored.add(Map.entry(e.getKey().substring(4), (Integer) e.getValue()));
            }
        }
        scored.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) {
            out.add(scored.get(i).getKey());
        }
        return out;
    }

    public static void clear(Context ctx) {
        if (ctx != null) {
            prefs(ctx).edit().clear().apply();
        }
    }
}

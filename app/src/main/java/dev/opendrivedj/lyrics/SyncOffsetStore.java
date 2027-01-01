package dev.opendrivedj.lyrics;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tier 0 local persistent sync offset store backed by {@link SharedPreferences}.
 * Keys prefer {@code vid:<videoId>} and fall back to {@code meta:<artist>|<title>|<bucketSec>}.
 * Stores both scalar {@code offsetMs} and extensible multi-anchor lists.
 */
public final class SyncOffsetStore {
    private static final String PREFS_NAME = "opendrivedj_sync_offsets";
    private static final int MEM_CACHE_MAX = 128;

    private static final Map<String, SyncTimeline.SyncRecord> MEM = Collections.synchronizedMap(
            new LinkedHashMap<String, SyncTimeline.SyncRecord>(MEM_CACHE_MAX + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SyncTimeline.SyncRecord> eldest) {
                    return size() > MEM_CACHE_MAX;
                }
            });

    private SyncOffsetStore() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static SyncTimeline.SyncRecord get(Context ctx, String key) {
        if (key == null || key.trim().isEmpty()) {
            return null;
        }
        String k = key.trim();
        SyncTimeline.SyncRecord cached = MEM.get(k);
        if (cached != null) {
            return cached;
        }
        if (ctx == null) {
            return null;
        }
        String raw = prefs(ctx).getString(k, null);
        SyncTimeline.SyncRecord rec = SyncTimeline.SyncRecord.deserialize(raw);
        if (rec != null) {
            MEM.put(k, rec);
        }
        return rec;
    }

    public static void putOffset(Context ctx, String key, long offsetMs, String source) {
        putOffset(ctx, key, offsetMs, source, null);
    }

    public static void putOffset(
            Context ctx,
            String key,
            long offsetMs,
            String source,
            List<SyncTimeline.Anchor> anchors) {
        if (key == null || key.trim().isEmpty()) {
            return;
        }
        String k = key.trim();
        SyncTimeline.SyncRecord rec = new SyncTimeline.SyncRecord(
                offsetMs, anchors, System.currentTimeMillis(), source);
        MEM.put(k, rec);
        if (ctx != null) {
            prefs(ctx).edit().putString(k, rec.serialize()).apply();
        }
    }

    public static void remove(Context ctx, String key) {
        if (key == null || key.trim().isEmpty()) {
            return;
        }
        String k = key.trim();
        MEM.remove(k);
        if (ctx != null) {
            prefs(ctx).edit().remove(k).apply();
        }
    }

    public static void clearMemoryCache() {
        MEM.clear();
    }
}

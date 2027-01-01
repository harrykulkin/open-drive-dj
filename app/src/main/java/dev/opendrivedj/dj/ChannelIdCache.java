package dev.opendrivedj.dj;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM bounded cache mapping artist/handle names to YouTube channel IDs with a 30-day TTL.
 */
public final class ChannelIdCache {
    public static final long TTL_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final int DEFAULT_MAX_ENTRIES = 256;

    private static final class Entry {
        final String channelId;
        final long expiresAtMs;

        Entry(String channelId, long expiresAtMs) {
            this.channelId = channelId;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private final int maxEntries;
    private final long ttlMs;
    private final Map<String, Entry> map;

    public ChannelIdCache() {
        this(DEFAULT_MAX_ENTRIES, TTL_MS);
    }

    public ChannelIdCache(int maxEntries, long ttlMs) {
        this.maxEntries = Math.max(1, maxEntries);
        this.ttlMs = Math.max(1L, ttlMs);
        this.map = new LinkedHashMap<String, Entry>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ChannelIdCache.Entry> eldest) {
                return size() > ChannelIdCache.this.maxEntries;
            }
        };
    }

    private static String keyOf(String artistOrHandle) {
        if (artistOrHandle == null) return "";
        return artistOrHandle.trim().toLowerCase(Locale.ROOT);
    }

    public synchronized void put(String artistOrHandle, String channelId, long nowMs) {
        String key = keyOf(artistOrHandle);
        if (key.isEmpty() || channelId == null || channelId.trim().isEmpty()) {
            return;
        }
        map.put(key, new Entry(channelId.trim(), nowMs + ttlMs));
    }

    public synchronized String get(String artistOrHandle, long nowMs) {
        String key = keyOf(artistOrHandle);
        if (key.isEmpty()) {
            return null;
        }
        Entry e = map.get(key);
        if (e == null) {
            return null;
        }
        if (nowMs >= e.expiresAtMs) {
            map.remove(key);
            return null;
        }
        return e.channelId;
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized void clear() {
        map.clear();
    }
}

package dev.opendrivedj.lyrics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure-JVM timeline math and extensible multi-anchor sync models for OpenDriveDJ.
 * Zero Android dependencies so all sync calculations can be unit-tested directly on JVM.
 */
public final class SyncTimeline {
    public static final long STUDIO_DURATION_TOLERANCE_MS = 2_000L;
    public static final long DURATION_BUCKET_MS = 5_000L;
    public static final long MAX_AUTO_OFFSET_MS = 180_000L;

    public static final String SOURCE_NONE = "";
    public static final String SOURCE_STUDIO = "studio";
    public static final String SOURCE_SPONSORBLOCK = "sponsorblock";
    public static final String SOURCE_CC_ANCHOR = "cc";
    public static final String SOURCE_MANUAL = "manual";

    private static final Pattern VALID_VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern NON_KEY_CHARS = Pattern.compile("[^a-z0-9가-힣]+");

    private SyncTimeline() {
    }

    /** Non-music segment reported by SponsorBlock ({@code music_offtopic}). */
    public static final class OffTopicSegment {
        public final long startMs;
        public final long endMs;

        public OffTopicSegment(long startMs, long endMs) {
            this.startMs = Math.max(0L, startMs);
            this.endMs = Math.max(this.startMs, endMs);
        }

        public boolean isValid() {
            return endMs > startMs;
        }
    }

    /**
     * Studio-to-video timestamp correspondence anchor.
     * Extensible for future multi-anchor forced alignment: {@code (studioMs -> videoMs)}.
     */
    public static final class Anchor {
        public final long studioMs;
        public final long videoMs;

        public Anchor(long studioMs, long videoMs) {
            this.studioMs = Math.max(0L, studioMs);
            this.videoMs = Math.max(0L, videoMs);
        }

        public long offsetMs() {
            return studioMs - videoMs;
        }
    }

    /** Cached sync entry stored locally in Tier 0 ({@link SyncOffsetStore}). */
    public static final class SyncRecord {
        public final long offsetMs;
        public final List<Anchor> anchors;
        public final long updatedAtMs;
        public final String source;

        public SyncRecord(long offsetMs, List<Anchor> anchors, long updatedAtMs, String source) {
            this.offsetMs = offsetMs;
            this.anchors = anchors == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(anchors));
            this.updatedAtMs = updatedAtMs;
            this.source = source == null ? SOURCE_NONE : source;
        }

        public SyncRecord withOffset(long newOffsetMs, long nowMs, String newSource) {
            return new SyncRecord(newOffsetMs, anchors, nowMs, newSource);
        }

        /** Compact deterministic serialization (no external JSON dependency). */
        public String serialize() {
            StringBuilder sb = new StringBuilder();
            sb.append(offsetMs)
                    .append('|')
                    .append(updatedAtMs)
                    .append('|')
                    .append(sanitizeToken(source))
                    .append('|');
            for (int i = 0; i < anchors.size(); i++) {
                Anchor a = anchors.get(i);
                if (i > 0) sb.append(',');
                sb.append(a.studioMs).append(':').append(a.videoMs);
            }
            return sb.toString();
        }

        public static SyncRecord deserialize(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return null;
            }
            try {
                String[] parts = raw.split("\\|", 4);
                if (parts.length < 3) {
                    return null;
                }
                long offset = Long.parseLong(parts[0].trim());
                long updated = Long.parseLong(parts[1].trim());
                String src = parts[2].trim();
                List<Anchor> parsedAnchors = new ArrayList<>();
                if (parts.length >= 4 && !parts[3].trim().isEmpty()) {
                    String[] pairs = parts[3].trim().split(",");
                    for (String pair : pairs) {
                        int sep = pair.indexOf(':');
                        if (sep <= 0 || sep >= pair.length() - 1) continue;
                        long sMs = Long.parseLong(pair.substring(0, sep).trim());
                        long vMs = Long.parseLong(pair.substring(sep + 1).trim());
                        parsedAnchors.add(new Anchor(sMs, vMs));
                    }
                }
                return new SyncRecord(offset, parsedAnchors, updated, src);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        private static String sanitizeToken(String s) {
            if (s == null) return "";
            return s.replace('|', '_').replace(',', '_').replace(':', '_').trim();
        }
    }

    /** Returns true when {@code videoId} is a valid 11-char YouTube video ID. */
    public static boolean isValidVideoId(String videoId) {
        return videoId != null && VALID_VIDEO_ID.matcher(videoId.trim()).matches();
    }

    /**
     * Builds the Tier 0 cache key: prefers {@code videoId}, otherwise falls back to
     * {@code (artist | title | durationBucket)} for external MediaSession tracks (e.g. Brave).
     */
    public static String buildCacheKey(String videoId, String artist, String title, long durationMs) {
        if (isValidVideoId(videoId)) {
            return "vid:" + videoId.trim();
        }
        String normArtist = normalizeKeyPart(artist);
        String normTitle = normalizeKeyPart(title);
        if (normTitle.isEmpty()) {
            return "";
        }
        long bucketSec = durationMs > 0L
                ? Math.round((double) durationMs / DURATION_BUCKET_MS) * (DURATION_BUCKET_MS / 1000L)
                : 0L;
        return "meta:" + normArtist + "|" + normTitle + "|" + bucketSec;
    }

    /** Returns true when the video duration matches the LRCLIB studio track duration within ±2s. */
    public static boolean isStudioDurationMatch(long videoDurationMs, long lrclibDurationMs) {
        if (videoDurationMs <= 0L || lrclibDurationMs <= 0L) {
            return false;
        }
        return Math.abs(videoDurationMs - lrclibDurationMs) <= STUDIO_DURATION_TOLERANCE_MS;
    }

    /** Sorts and merges overlapping or touching non-music segments so nothing is double-subtracted. */
    public static List<OffTopicSegment> mergeSegments(List<OffTopicSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return Collections.emptyList();
        }
        List<OffTopicSegment> sorted = new ArrayList<>();
        for (OffTopicSegment seg : segments) {
            if (seg != null && seg.isValid()) {
                sorted.add(seg);
            }
        }
        if (sorted.isEmpty()) {
            return Collections.emptyList();
        }
        sorted.sort(Comparator.comparingLong(s -> s.startMs));
        List<OffTopicSegment> merged = new ArrayList<>();
        OffTopicSegment cur = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            OffTopicSegment next = sorted.get(i);
            if (next.startMs <= cur.endMs) {
                cur = new OffTopicSegment(cur.startMs, Math.max(cur.endMs, next.endMs));
            } else {
                merged.add(cur);
                cur = next;
            }
        }
        merged.add(cur);
        return merged;
    }

    /**
     * Converts raw video playback position into music-only elapsed time by subtracting
     * all SponsorBlock {@code music_offtopic} segments (intro, mid-song skits, outro).
     * While inside a non-music segment, music elapsed time stays paused at that segment's start.
     */
    public static long musicElapsedMs(long videoPosMs, List<OffTopicSegment> offTopicSegments) {
        long pos = Math.max(0L, videoPosMs);
        List<OffTopicSegment> merged = mergeSegments(offTopicSegments);
        if (merged.isEmpty()) {
            return pos;
        }
        long nonMusicMs = 0L;
        for (OffTopicSegment seg : merged) {
            if (pos <= seg.startMs) {
                break;
            }
            if (pos >= seg.endMs) {
                nonMusicMs += (seg.endMs - seg.startMs);
            } else {
                nonMusicMs += (pos - seg.startMs);
                break;
            }
        }
        return Math.max(0L, pos - nonMusicMs);
    }

    /**
     * Computes the effective synced lyrics timestamp from raw video position, manual/auto offset,
     * and SponsorBlock {@code music_offtopic} segments.
     */
    public static long effectiveSyncedPosMs(
            long videoPosMs,
            long manualOffsetMs,
            List<OffTopicSegment> offTopicSegments) {
        long musicMs = musicElapsedMs(videoPosMs, offTopicSegments);
        return Math.max(0L, musicMs + manualOffsetMs);
    }

    /**
     * Computes the offset needed so that {@code effectiveSyncedPosMs} lands directly on
     * {@code lineTimeMs} at the current {@code baseMusicPosMs}.
     * Sign convention matches {@code syncedPos = musicPos + offsetMs}:
     * {@code offsetMs = lineTimeMs - baseMusicPosMs}.
     */
    public static long computeSnapOffsetMs(long baseMusicPosMs, long lineTimeMs) {
        return Math.max(0L, lineTimeMs) - Math.max(0L, baseMusicPosMs);
    }

    /**
     * Computes the median value from a non-empty list of offset samples.
     * Returns {@code 0L} for null/empty lists.
     */
    public static long median(List<Long> values) {
        if (values == null || values.isEmpty()) {
            return 0L;
        }
        List<Long> copy = new ArrayList<>(values);
        Collections.sort(copy);
        int n = copy.size();
        if ((n & 1) == 1) {
            return copy.get(n / 2);
        }
        return (copy.get(n / 2 - 1) + copy.get(n / 2)) / 2L;
    }

    /** Clamps an automatically inferred offset to a safe range so bogus matches never break sync. */
    public static long clampAutoOffset(long offsetMs) {
        if (offsetMs > MAX_AUTO_OFFSET_MS) return MAX_AUTO_OFFSET_MS;
        if (offsetMs < -MAX_AUTO_OFFSET_MS) return -MAX_AUTO_OFFSET_MS;
        return offsetMs;
    }

    private static String normalizeKeyPart(String s) {
        if (s == null || s.trim().isEmpty()) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();
        return NON_KEY_CHARS.matcher(n).replaceAll("");
    }
}

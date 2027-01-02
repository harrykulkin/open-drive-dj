package dev.opendrivedj.overlay;

import dev.opendrivedj.lyrics.LrclibLyrics;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-JVM state machine for {@link LyricsTracker}.
 * Isolates generation-guarded lyrics fetch locking, stale videoId invalidation
 * on abrupt title changes, and compilation metadata enricher wait timing
 * so it can be deterministically unit-tested without Android Handler/Looper.
 */
public final class LyricsTrackerState {
    public static final long ENRICHER_WAIT_MAX_MS = 1_500L;
    public static final long FETCH_STALL_TIMEOUT_MS = 15_000L;

    private volatile int fetchGen = 0;
    private boolean fetching = false;
    private long fetchStartedMs = 0L;
    private String activeTrackKey = "";
    private String activeVideoId = "";
    private String invalidatedVideoId = "";
    private String enrichedVideoId = "";
    private String commentFetchedVideoId = "";
    private String lastRawTitle = "";
    private String pendingPreviousTitle = "";
    private long enrichWaitStartedMs = 0L;

    public int getFetchGen() {
        return fetchGen;
    }

    public boolean isFetching() {
        return fetching;
    }

    public String getActiveTrackKey() {
        return activeTrackKey;
    }

    public String getActiveVideoId() {
        return activeVideoId;
    }

    public String getEnrichedVideoId() {
        return enrichedVideoId;
    }

    public String getCommentFetchedVideoId() {
        return commentFetchedVideoId;
    }

    public String getLastRawTitle() {
        return lastRawTitle;
    }

    public boolean isInvalidatedVideoId(String videoId) {
        return videoId != null && !videoId.isEmpty() && videoId.equals(invalidatedVideoId);
    }

    /**
     * Updates active videoId (e.g. from {@code PlaybackRouter.playUrl()}).
     * Returns true if the videoId changed and metadata/track state was reset.
     */
    public boolean setActiveVideoId(String videoId) {
        return setActiveVideoId(videoId, "");
    }

    /**
     * Updates active videoId while recording {@code previousTitle} as a transition guard.
     * While the player still reports {@code previousTitle} (e.g. Brave taking 1-3s to switch),
     * {@link #observeRawTitle(String, String)} ignores the lingering title instead of polluting
     * {@code lastRawTitle} and self-invalidating the newly launched {@code videoId}.
     */
    public boolean setActiveVideoId(String videoId, String previousTitle) {
        String vid = videoId == null ? "" : videoId.trim();
        String prev = previousTitle == null ? "" : previousTitle.trim();
        if (vid.equals(activeVideoId)) {
            if (!vid.isEmpty()) {
                invalidatedVideoId = "";
                if (!prev.isEmpty()) {
                    pendingPreviousTitle = prev;
                    lastRawTitle = "";
                }
            }
            return false;
        }
        activeVideoId = vid;
        invalidatedVideoId = "";
        enrichedVideoId = "";
        commentFetchedVideoId = "";
        activeTrackKey = "";
        lastRawTitle = "";
        pendingPreviousTitle = prev;
        enrichWaitStartedMs = 0L;
        invalidateInFlightFetch();
        return true;
    }

    public void markEnriched(String videoId) {
        enrichedVideoId = videoId == null ? "" : videoId.trim();
        enrichWaitStartedMs = 0L;
    }

    public void markCommentFetched(String videoId) {
        commentFetchedVideoId = videoId == null ? "" : videoId.trim();
    }

    /**
     * Starts a new lyrics fetch for {@code trackKey}, bumping {@code fetchGen}.
     * Any previous in-flight fetch will see a mismatched generation and be discarded.
     */
    public int beginFetch(String trackKey) {
        return beginFetch(trackKey, 0L);
    }

    public int beginFetch(String trackKey, long nowMs) {
        fetchGen++;
        activeTrackKey = trackKey == null ? "" : trackKey;
        fetching = true;
        fetchStartedMs = nowMs;
        return fetchGen;
    }

    /** Returns true while {@code gen} is still the active fetch generation (safe from worker threads). */
    public boolean isCurrentFetch(int gen) {
        return gen == fetchGen;
    }

    /**
     * Completes a lyrics fetch callback for {@code gen}.
     * Returns true only if {@code gen} matches the current generation (caller should apply result).
     * Stale callbacks are discarded without modifying the current generation's {@code fetching} state.
     */
    public boolean completeFetch(int gen) {
        if (gen != fetchGen) {
            return false;
        }
        fetching = false;
        fetchStartedMs = 0L;
        return true;
    }

    /**
     * Safety release if an in-flight fetch stalls past {@link #FETCH_STALL_TIMEOUT_MS}.
     * Bumps {@code fetchGen} so the late callback is discarded and clears {@code fetching}.
     */
    public boolean resetIfFetchStalled(long nowMs) {
        if (!fetching || fetchStartedMs <= 0L || nowMs <= fetchStartedMs) {
            return false;
        }
        if ((nowMs - fetchStartedMs) < FETCH_STALL_TIMEOUT_MS) {
            return false;
        }
        invalidateInFlightFetch();
        return true;
    }

    /**
     * Bumps {@code fetchGen} and releases {@code fetching} so a refresh or reset never deadlocks.
     */
    public void invalidateInFlightFetch() {
        fetchGen++;
        fetching = false;
        fetchStartedMs = 0L;
    }

    public void refresh() {
        activeTrackKey = "";
        enrichWaitStartedMs = 0L;
        invalidateInFlightFetch();
    }

    public void stop() {
        activeTrackKey = "";
        activeVideoId = "";
        invalidatedVideoId = "";
        enrichedVideoId = "";
        commentFetchedVideoId = "";
        lastRawTitle = "";
        pendingPreviousTitle = "";
        enrichWaitStartedMs = 0L;
        invalidateInFlightFetch();
    }

    /**
     * Checks whether the player title changed abruptly relative to the last observed title
     * for {@code currentVideoId}. If so, clears {@code activeVideoId} and records it as
     * invalidated so the tracker does not resurrect a stale {@code lastLaunchedVideoId}.
     */
    public boolean observeRawTitle(String newRawTitle, String currentVideoId) {
        String cleanNew = newRawTitle == null ? "" : newRawTitle.trim();
        if (cleanNew.isEmpty()) {
            return false;
        }
        String vid = currentVideoId == null ? "" : currentVideoId.trim();
        if (!pendingPreviousTitle.isEmpty()) {
            if (!isAbruptTitleChange(pendingPreviousTitle, cleanNew)) {
                // Previous track title is still lingering during player transition;
                // avoid polluting lastRawTitle so the upcoming new title does not self-invalidate vid.
                return false;
            }
            pendingPreviousTitle = "";
        }
        boolean invalidated = false;
        if (!vid.isEmpty() && !lastRawTitle.isEmpty() && isAbruptTitleChange(lastRawTitle, cleanNew)) {
            invalidatedVideoId = vid;
            if (vid.equals(activeVideoId)) {
                activeVideoId = "";
            }
            enrichedVideoId = "";
            commentFetchedVideoId = "";
            activeTrackKey = "";
            enrichWaitStartedMs = 0L;
            invalidateInFlightFetch();
            invalidated = true;
        }
        lastRawTitle = cleanNew;
        return invalidated;
    }

    /**
     * Returns true when a compilation-style title should briefly wait (up to 1.5s)
     * for {@code YouTubeMetaEnricher} to finish before attempting single-song lyrics lookup.
     */
    public boolean shouldWaitForCompilationEnricher(
            boolean isCompilation,
            boolean hasYtKey,
            String videoId,
            boolean hasChapters,
            long nowMs) {
        if (!isCompilation || !hasYtKey || videoId == null || videoId.isEmpty() || hasChapters) {
            enrichWaitStartedMs = 0L;
            return false;
        }
        if (videoId.equals(enrichedVideoId)) {
            enrichWaitStartedMs = 0L;
            return false;
        }
        if (enrichWaitStartedMs == 0L) {
            enrichWaitStartedMs = nowMs;
            return true;
        }
        return (nowMs - enrichWaitStartedMs) < ENRICHER_WAIT_MAX_MS;
    }

    /**
     * Returns true when two normalized titles represent materially different tracks
     * (ignoring minor suffixes like "- YouTube" or whitespace differences).
     */
    public static boolean isAbruptTitleChange(String oldTitle, String newTitle) {
        if (oldTitle == null || newTitle == null) {
            return false;
        }
        String[] oldNorm = LrclibLyrics.normalizeTrack(oldTitle, "");
        String[] newNorm = LrclibLyrics.normalizeTrack(newTitle, "");
        String a = compact(oldNorm[0]);
        String b = compact(newNorm[0]);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.equals(b) || a.contains(b) || b.contains(a)) {
            return false;
        }
        Set<String> tokensA = tokenize(oldNorm[0]);
        Set<String> tokensB = tokenize(newNorm[0]);
        if (tokensA.isEmpty() || tokensB.isEmpty()) {
            return true;
        }
        int overlap = 0;
        for (String t : tokensA) {
            if (tokensB.contains(t)) {
                overlap++;
            }
        }
        int minSize = Math.min(tokensA.size(), tokensB.size());
        return overlap * 2 < minSize;
    }

    private static String compact(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9가-힣]", "");
    }

    private static Set<String> tokenize(String s) {
        Set<String> out = new HashSet<>();
        if (s == null) return out;
        String[] parts = s.toLowerCase(Locale.ROOT).split("[^a-z0-9가-힣]+");
        for (String p : parts) {
            if (p.length() >= 2) {
                out.add(p);
            }
        }
        return out;
    }
}

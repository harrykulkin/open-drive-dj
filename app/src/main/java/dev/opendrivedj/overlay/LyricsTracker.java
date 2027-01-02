package dev.opendrivedj.overlay;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import dev.opendrivedj.R;
import dev.opendrivedj.auto.AutoDjMediaService;
import dev.opendrivedj.dj.YouTubeZeroKeyResolver;
import dev.opendrivedj.lyrics.AaLyricFormatter;
import dev.opendrivedj.lyrics.CommentTracklistParser;
import dev.opendrivedj.lyrics.DescriptionChapterParser;
import dev.opendrivedj.lyrics.LrclibFetcher;
import dev.opendrivedj.lyrics.LrclibLyrics;
import dev.opendrivedj.lyrics.SponsorBlockClient;
import dev.opendrivedj.lyrics.SyncOffsetStore;
import dev.opendrivedj.lyrics.SyncTimeline;
import dev.opendrivedj.lyrics.YouTubeCaptionSync;
import dev.opendrivedj.lyrics.YouTubeMetaEnricher;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Independent lyrics tracking controller decoupled from overlay UI views.
 * Keeps running for Android Auto subtitle mirroring even when the phone overlay is OFF.
 * Supports compilation chapter priority ([n/N]), opt-in comment tracklist parsing,
 * 1-hour loop modulo sync ((반복)), cover original fallback ((원곡)),
 * and opt-in fallback providers (NetEase / QQ).
 */
public final class LyricsTracker {
    public interface UiListener {
        void onStatus(String displayTitle, String statusText, String chapterBadge);
        void onLyrics(String prev, String current, String next, String badge);
        void onAutoHideRequested();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService LYRICS_EXEC = Executors.newFixedThreadPool(2, daemonFactory("oddj-lyrics"));
    private static final ExecutorService META_EXEC = Executors.newSingleThreadExecutor(daemonFactory("oddj-meta"));
    private static final ExecutorService SYNC_EXEC = Executors.newFixedThreadPool(2, daemonFactory("oddj-sync"));
    private static final long TICK_MS = 200L;
    private static final long AUTO_HIDE_PAUSED_MS = 25_000L;

    private static ThreadFactory daemonFactory(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }

    private static Context appCtx;
    private static UiListener uiListener;
    private static boolean running = false;

    private static final LyricsTrackerState STATE = new LyricsTrackerState();
    private static boolean enriching = false;
    private static boolean fetchingComments = false;
    private static YouTubeMetaEnricher.VideoMeta activeMeta = null;
    private static List<DescriptionChapterParser.Chapter> optionalCommentChapters = null;

    private static String overrideTitle = "";
    private static String overrideArtist = "";
    private static String displayTitle = "OpenDriveDJ";
    private static String activeBadge = "";
    private static LrclibLyrics.Track activeTrack = null;
    private static long offsetMs = 0L;
    private static String syncSource = SyncTimeline.SOURCE_NONE;
    private static boolean manualOverrideActive = false;
    private static String activeSyncKey = "";
    private static String activeMetaSyncKey = "";
    private static String activeResolvedVideoId = "";
    private static List<SyncTimeline.OffTopicSegment> activeOffTopicSegments = Collections.emptyList();
    private static long lastBaseMusicPosMs = 0L;
    private static int lastLineIndex = -1;
    private static int syncGen = 0;
    private static long pausedSinceMs = 0L;
    private static long demoStartMs = 0L;
    private static String lastPrevLine = "";
    private static String lastCurLine = "";
    private static String lastNextLine = "";
    private static String lastCombinedBadge = "";
    private static String lastPublishedAaLine = "";
    private static long lastPublishedAaMs = 0L;

    private LyricsTracker() {
    }

    public static void setUiListener(UiListener listener) {
        uiListener = listener;
        if (listener != null) {
            emitCurrentState();
        }
    }

    /** Optional hook to feed fetched comment texts for compilation tracklist parsing (default OFF). */
    public static void setCommentCandidates(Context ctx, List<String> comments) {
        if (ctx == null || !SecureSettingsStore.isCommentTracklistEnabled(ctx)) {
            return;
        }
        List<DescriptionChapterParser.Chapter> parsed = CommentTracklistParser.parseBestFromComments(comments);
        if (!parsed.isEmpty()) {
            MAIN.post(() -> optionalCommentChapters = parsed);
        }
    }

    public static void start(Context ctx, String hintTitle, String hintArtist) {
        start(ctx, hintTitle, hintArtist, "");
    }

    public static void start(Context ctx, String hintTitle, String hintArtist, String videoId) {
        final Context app = ctx.getApplicationContext();
        MAIN.post(() -> {
            appCtx = app;
            if (hintTitle != null && !hintTitle.trim().isEmpty()) {
                overrideTitle = hintTitle.trim();
                overrideArtist = hintArtist == null ? "" : hintArtist.trim();
                String[] norm = LrclibLyrics.normalizeTrack(overrideTitle, overrideArtist);
                displayTitle = norm[1].isEmpty() ? norm[0] : (norm[1] + " - " + norm[0]);
            }
            if (videoId != null && !videoId.trim().isEmpty()) {
                if (STATE.setActiveVideoId(videoId)) {
                    activeMeta = null;
                    optionalCommentChapters = null;
                    clearActiveTrackUiState();
                }
            }
            pausedSinceMs = 0L;
            demoStartMs = SystemClock.elapsedRealtime();
            running = true;
            emitCurrentState();
            MAIN.removeCallbacks(TICK);
            MAIN.post(TICK);
        });
    }

    public static void stop() {
        MAIN.post(() -> {
            running = false;
            MAIN.removeCallbacks(TICK);
            STATE.stop();
            activeTrack = null;
            activeMeta = null;
            optionalCommentChapters = null;
            resetSyncState();
            enriching = false;
            fetchingComments = false;
            pausedSinceMs = 0L;
            lastPublishedAaLine = "";
            lastPrevLine = "";
            lastCurLine = "";
            lastNextLine = "";
            lastCombinedBadge = "";
            activeBadge = "";
        });
    }

    public static void setActiveVideoId(String videoId) {
        setActiveVideoId(videoId, "");
    }

    public static void setActiveVideoId(String videoId, String previousTitle) {
        MAIN.post(() -> {
            if (STATE.setActiveVideoId(videoId, previousTitle)) {
                activeMeta = null;
                optionalCommentChapters = null;
                clearActiveTrackUiState();
                emitStatus();
            }
        });
    }

    public static void addOffset(long deltaMs) {
        MAIN.post(() -> {
            offsetMs += deltaMs;
            syncSource = SyncTimeline.SOURCE_MANUAL;
            manualOverrideActive = true;
            persistActiveOffset();
            emitStatus();
            reemitLyricsNow();
        });
    }

    /**
     * Tier 3 1-Tap Snap: aligns the tapped lyric line (relative to the current window index:
     * {@code -1} = prev, {@code 0} = current, {@code +1} = next) to the current music position,
     * saves the resulting offset locally in Tier 0 ({@link SyncOffsetStore}), and updates UI.
     */
    public static void snapToRelativeLine(int relativeIndex) {
        MAIN.post(() -> {
            if (activeTrack == null || activeTrack.lines.isEmpty()) {
                return;
            }
            int size = activeTrack.lines.size();
            int targetIdx;
            if (lastLineIndex < 0) {
                targetIdx = relativeIndex > 0 ? 0 : 0;
            } else {
                targetIdx = Math.max(0, Math.min(size - 1, lastLineIndex + relativeIndex));
            }
            long lineTimeMs = activeTrack.lines.get(targetIdx).timeMs;
            long newOffset = SyncTimeline.computeSnapOffsetMs(lastBaseMusicPosMs, lineTimeMs);
            offsetMs = newOffset;
            syncSource = SyncTimeline.SOURCE_MANUAL;
            manualOverrideActive = true;
            persistActiveOffset();
            emitStatus();
            reemitLyricsNow();
            if (appCtx != null) {
                String msg = appCtx.getString(R.string.toast_sync_snapped_fmt, newOffset / 1000.0);
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void persistActiveOffset() {
        if (appCtx == null) {
            return;
        }
        if (!activeSyncKey.isEmpty()) {
            SyncOffsetStore.putOffset(appCtx, activeSyncKey, offsetMs, SyncTimeline.SOURCE_MANUAL);
        }
        if (!activeMetaSyncKey.isEmpty() && !activeMetaSyncKey.equals(activeSyncKey)) {
            SyncOffsetStore.putOffset(appCtx, activeMetaSyncKey, offsetMs, SyncTimeline.SOURCE_MANUAL);
        }
    }

    private static void clearActiveTrackUiState() {
        activeTrack = null;
        resetSyncState();
        activeBadge = "";
        lastPrevLine = "";
        lastCurLine = "";
        lastNextLine = "";
        lastCombinedBadge = "";
    }

    private static void resetSyncState() {
        syncGen++;
        offsetMs = 0L;
        syncSource = SyncTimeline.SOURCE_NONE;
        manualOverrideActive = false;
        activeSyncKey = "";
        activeMetaSyncKey = "";
        activeResolvedVideoId = "";
        activeOffTopicSegments = Collections.emptyList();
        lastBaseMusicPosMs = 0L;
        lastLineIndex = -1;
    }

    private static void reemitLyricsNow() {
        if (activeTrack == null || activeTrack.lines.isEmpty()) {
            return;
        }
        long syncedPos = LrclibLyrics.effectivePositionMs(
                Math.max(0L, lastBaseMusicPosMs + offsetMs),
                activeTrack.durationMs,
                activeTrack.loopMode);
        lastLineIndex = LrclibLyrics.windowIndexAt(activeTrack.lines, syncedPos);
        LrclibLyrics.Window w = LrclibLyrics.windowAt(activeTrack.lines, syncedPos);
        String combinedBadge = LrclibLyrics.combineBadges(activeBadge, activeTrack.badge);
        lastPrevLine = w.prev;
        lastCurLine = w.current;
        lastNextLine = w.next;
        lastCombinedBadge = combinedBadge;
        UiListener l = uiListener;
        if (l != null) {
            l.onLyrics(w.prev, w.current, w.next, combinedBadge);
        }
    }

    private static String localizeSyncSource(String source) {
        if (source == null || source.isEmpty() || appCtx == null) {
            return "";
        }
        switch (source) {
            case SyncTimeline.SOURCE_MANUAL:
                return appCtx.getString(R.string.lyrics_sync_src_manual);
            case SyncTimeline.SOURCE_CC_ANCHOR:
                return appCtx.getString(R.string.lyrics_sync_src_cc);
            case SyncTimeline.SOURCE_STUDIO:
                return appCtx.getString(R.string.lyrics_sync_src_studio);
            case SyncTimeline.SOURCE_SPONSORBLOCK:
                return appCtx.getString(R.string.lyrics_sync_src_sb);
            default:
                return appCtx.getString(R.string.lyrics_sync_src_auto);
        }
    }

    public static void refresh() {
        MAIN.post(() -> {
            LrclibLyrics.clearCache();
            SponsorBlockClient.clearMemoryCache();
            YouTubeCaptionSync.clearMemoryCache();
            STATE.refresh();
            activeTrack = null;
            resetSyncState();
            emitStatus();
        });
    }

    private static void emitCurrentState() {
        emitStatus();
        UiListener l = uiListener;
        if (l == null) {
            return;
        }
        String combinedBadge = LrclibLyrics.combineBadges(
                activeBadge,
                activeTrack == null ? "" : activeTrack.badge);
        if (activeTrack != null && !activeTrack.lines.isEmpty()) {
            if (!lastCurLine.isEmpty() || !lastPrevLine.isEmpty() || !lastNextLine.isEmpty()) {
                l.onLyrics(lastPrevLine, lastCurLine, lastNextLine, lastCombinedBadge);
            } else {
                LrclibLyrics.Window w = LrclibLyrics.windowAt(activeTrack.lines, 0L);
                l.onLyrics(w.prev, w.current, w.next, combinedBadge);
            }
        } else if (STATE.isFetching()) {
            l.onLyrics("", appCtx != null ? appCtx.getString(R.string.lyrics_loading) : "♪ Loading lyrics...", "", activeBadge);
        } else if (!STATE.getActiveTrackKey().isEmpty()
                && !displayTitle.isEmpty() && !"OpenDriveDJ".equals(displayTitle)) {
            int msgRes = LrclibLyrics.isMultiSongTitle(displayTitle, "")
                    ? R.string.lyrics_not_found_mashup
                    : R.string.lyrics_not_found;
            l.onLyrics("", "♪ " + displayTitle,
                    appCtx != null ? appCtx.getString(msgRes)
                            : (msgRes == R.string.lyrics_not_found_mashup
                                    ? "Lyrics unavailable for medley/mashup tracks"
                                    : "Synced lyrics not found"),
                    activeBadge);
        }
    }

    private static void emitStatus() {
        String syncTag;
        if (activeTrack == null) {
            int res = STATE.isFetching() ? R.string.lyrics_status_searching : R.string.lyrics_status_unavailable;
            syncTag = appCtx != null ? appCtx.getString(res) : (STATE.isFetching() ? "Searching lyrics..." : "Lyrics unavailable");
        } else {
            int res = activeTrack.synced ? R.string.lyrics_status_synced : R.string.lyrics_status_plain;
            syncTag = appCtx != null ? appCtx.getString(res) : (activeTrack.synced ? "Synced" : "Plain lyrics");
        }
        String srcTag = localizeSyncSource(syncSource);
        String offTag;
        if (activeTrack == null || (offsetMs == 0L && activeOffTopicSegments.isEmpty())) {
            offTag = "";
        } else if (offsetMs == 0L) {
            offTag = appCtx != null
                    ? appCtx.getString(R.string.lyrics_offset_source_fmt, 0.0,
                            appCtx.getString(R.string.lyrics_sync_src_sb))
                    : " · offset +0.0s (sb)";
        } else if (!srcTag.isEmpty() && appCtx != null) {
            offTag = appCtx.getString(R.string.lyrics_offset_source_fmt, offsetMs / 1000.0, srcTag);
        } else {
            offTag = appCtx != null
                    ? appCtx.getString(R.string.lyrics_offset_fmt, offsetMs / 1000.0)
                    : String.format(" · offset %+.1fs", offsetMs / 1000.0);
        }
        String badge = LrclibLyrics.combineBadges(
                activeBadge,
                activeTrack == null ? "" : activeTrack.badge);
        UiListener l = uiListener;
        if (l != null) {
            l.onStatus(displayTitle, syncTag + offTag, badge);
        }
    }

    private static void startAutoSyncPipeline(
            Context ctx,
            int mySyncGen,
            String knownVideoId,
            String normArtist,
            String normTitle,
            long videoDurationMs,
            LrclibLyrics.Track track) {
        SYNC_EXEC.execute(() -> {
            String effectiveVid = SyncTimeline.isValidVideoId(knownVideoId) ? knownVideoId.trim() : "";
            // Reuse YouTubeZeroKeyResolver (O(N), cached, short timeout) for external MediaSession tracks.
            if (effectiveVid.isEmpty() && !normTitle.isEmpty()) {
                String q = normArtist.isEmpty() ? normTitle : (normArtist + " " + normTitle);
                String resolved = YouTubeZeroKeyResolver.resolveFirstVideoIdCached(q);
                if (SyncTimeline.isValidVideoId(resolved)) {
                    effectiveVid = resolved;
                }
            }

            final String fVid = effectiveVid;
            if (!fVid.isEmpty()) {
                final String vidKey = SyncTimeline.buildCacheKey(fVid, normArtist, normTitle, videoDurationMs);
                final SyncTimeline.SyncRecord vidRecord = SyncOffsetStore.get(ctx, vidKey);
                MAIN.post(() -> {
                    if (mySyncGen != syncGen) {
                        return;
                    }
                    activeResolvedVideoId = fVid;
                    if (!vidKey.isEmpty()) {
                        activeSyncKey = vidKey;
                    }
                    if (vidRecord != null && !manualOverrideActive) {
                        offsetMs = vidRecord.offsetMs;
                        syncSource = vidRecord.source;
                        manualOverrideActive = SyncTimeline.SOURCE_MANUAL.equals(vidRecord.source);
                        emitStatus();
                        reemitLyricsNow();
                    }
                });
            }

            // Tier 1-②: SponsorBlock music_offtopic (intro, mid-song skits, outro).
            final List<SyncTimeline.OffTopicSegment> offTopic = fVid.isEmpty()
                    ? Collections.emptyList()
                    : SponsorBlockClient.fetchOffTopicSegments(ctx, fVid);
            if (!offTopic.isEmpty()) {
                MAIN.post(() -> {
                    if (mySyncGen != syncGen) {
                        return;
                    }
                    activeOffTopicSegments = offTopic;
                    if (syncSource.isEmpty()) {
                        syncSource = SyncTimeline.SOURCE_SPONSORBLOCK;
                    }
                    emitStatus();
                    reemitLyricsNow();
                });
            }

            // Tier 1-①: Official studio duration match (|video - lrclib| <= 2,000ms) -> default offset 0.
            if (SyncTimeline.isStudioDurationMatch(videoDurationMs, track.durationMs)) {
                MAIN.post(() -> {
                    if (mySyncGen != syncGen || manualOverrideActive) {
                        return;
                    }
                    if (syncSource.isEmpty() || SyncTimeline.SOURCE_STUDIO.equals(syncSource)) {
                        offsetMs = 0L;
                        syncSource = SyncTimeline.SOURCE_STUDIO;
                        emitStatus();
                        reemitLyricsNow();
                    }
                });
                return;
            }

            // Tier 1-③: YouTube CC (timedtext) -> LRCLIB fuzzy match median offset (never displays CC text).
            if (fVid.isEmpty() || !offTopic.isEmpty()) {
                return;
            }
            String checkKey = SyncTimeline.buildCacheKey(fVid, normArtist, normTitle, videoDurationMs);
            SyncTimeline.SyncRecord existing = SyncOffsetStore.get(ctx, checkKey);
            if (existing != null && SyncTimeline.SOURCE_MANUAL.equals(existing.source)) {
                return;
            }
            YouTubeCaptionSync.OffsetEstimate est =
                    YouTubeCaptionSync.fetchAndEstimateOffset(fVid, track.lines);
            if (est.matched) {
                SyncOffsetStore.putOffset(ctx, checkKey, est.offsetMs, SyncTimeline.SOURCE_CC_ANCHOR);
                MAIN.post(() -> {
                    if (mySyncGen != syncGen || manualOverrideActive) {
                        return;
                    }
                    offsetMs = est.offsetMs;
                    syncSource = SyncTimeline.SOURCE_CC_ANCHOR;
                    emitStatus();
                    reemitLyricsNow();
                });
            }
        });
    }

    private static String computeChapterBadge(List<DescriptionChapterParser.Chapter> chapters,
                                              DescriptionChapterParser.Chapter active) {
        if (chapters == null || chapters.isEmpty() || active == null) {
            return "";
        }
        int idx = chapters.indexOf(active);
        if (idx < 0) return "";
        return "[" + (idx + 1) + "/" + chapters.size() + "]";
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            if (!running || appCtx == null) {
                return;
            }
            PlayerTarget target = SecureSettingsStore.getPlayerTarget(appCtx);
            ActiveTrackContext ctx = MediaSessionInspector.inspect(appCtx, target);
            String title = ctx == null ? "" : ctx.title;
            String artist = ctx == null ? "" : ctx.artist;
            long durationMs = ctx == null ? 0L : ctx.durationMs;
            long posMs = ctx == null ? 0L : ctx.positionMs;
            boolean playing = ctx != null && ctx.playing;
            String vid = (ctx != null && !ctx.videoId.isEmpty()) ? ctx.videoId : STATE.getActiveVideoId();
            if (vid.isEmpty()) {
                String fallbackVid = PlaybackRouter.getLastLaunchedVideoId();
                if (!STATE.isInvalidatedVideoId(fallbackVid)) {
                    vid = fallbackVid;
                }
            }

            if (title.isEmpty() && !overrideTitle.isEmpty()) {
                title = overrideTitle;
                artist = overrideArtist;
                posMs = SystemClock.elapsedRealtime() - demoStartMs;
                playing = true;
            }

            if (!playing) {
                if (pausedSinceMs == 0L) {
                    pausedSinceMs = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - pausedSinceMs > AUTO_HIDE_PAUSED_MS) {
                    UiListener l = uiListener;
                    if (l != null) {
                        l.onAutoHideRequested();
                    }
                    if (SecureSettingsStore.isAaLyricMirrorEnabled(appCtx)) {
                        MAIN.postDelayed(this, 1000L);
                    } else {
                        running = false;
                    }
                    return;
                }
            } else {
                pausedSinceMs = 0L;
            }

            // Invalidate stale videoId/activeMeta if MediaSession title abruptly changed.
            if (STATE.observeRawTitle(title, vid)) {
                vid = "";
                activeMeta = null;
                optionalCommentChapters = null;
                clearActiveTrackUiState();
                emitStatus();
            }

            long nowTickMs = SystemClock.elapsedRealtime();
            if (STATE.resetIfFetchStalled(nowTickMs)) {
                emitStatus();
                UiListener stalledListener = uiListener;
                if (stalledListener != null) {
                    int msgRes = LrclibLyrics.isMultiSongTitle(title, artist)
                            ? R.string.lyrics_not_found_mashup
                            : R.string.lyrics_not_found;
                    stalledListener.onLyrics("", "♪ " + displayTitle, appCtx.getString(msgRes), activeBadge);
                }
            }
            boolean isCompilation = LrclibLyrics.isCompilationTitle(title);

            // Enrich videoId metadata once for chapters (1 quota unit, cached).
            String ytKey = SecureSettingsStore.getYouTubeApiKey(appCtx);
            if (!ytKey.isEmpty() && !vid.isEmpty() && !vid.equals(STATE.getEnrichedVideoId()) && !enriching) {
                enriching = true;
                final String fVid = vid;
                final String fKey = ytKey;
                META_EXEC.execute(() -> {
                    YouTubeMetaEnricher.VideoMeta meta = YouTubeMetaEnricher.enrich(fKey, fVid);
                    MAIN.post(() -> {
                        enriching = false;
                        if (!fVid.equals(STATE.getActiveVideoId()) && !fVid.equals(PlaybackRouter.getLastLaunchedVideoId())) {
                            return;
                        }
                        if (STATE.isInvalidatedVideoId(fVid)) {
                            return;
                        }
                        STATE.markEnriched(fVid);
                        if (meta != null) {
                            activeMeta = meta;
                        }
                    });
                });
            }

            // Opt-in comment tracklist fetch (1 quota unit, cached) only after enrich completes with no description chapters.
            boolean hasMetaChapters = activeMeta != null && !activeMeta.chapters.isEmpty();
            if (isCompilation && !hasMetaChapters && !ytKey.isEmpty() && !vid.isEmpty()
                    && vid.equals(STATE.getEnrichedVideoId())
                    && SecureSettingsStore.isCommentTracklistEnabled(appCtx)
                    && !vid.equals(STATE.getCommentFetchedVideoId()) && !fetchingComments) {
                fetchingComments = true;
                final String fVid = vid;
                final String fKey = ytKey;
                META_EXEC.execute(() -> {
                    List<DescriptionChapterParser.Chapter> parsed = CommentTracklistParser.fetchAndParse(fKey, fVid);
                    MAIN.post(() -> {
                        fetchingComments = false;
                        if (STATE.isInvalidatedVideoId(fVid)) {
                            return;
                        }
                        STATE.markCommentFetched(fVid);
                        if (!parsed.isEmpty() && (fVid.equals(STATE.getActiveVideoId())
                                || fVid.equals(PlaybackRouter.getLastLaunchedVideoId()))) {
                            optionalCommentChapters = parsed;
                        }
                    });
                });
            }

            // Compilation priority: resolve chapter tracklist before single-song matching.
            List<DescriptionChapterParser.Chapter> chapters = null;
            if (hasMetaChapters) {
                chapters = activeMeta.chapters;
            } else if (isCompilation && SecureSettingsStore.isCommentTracklistEnabled(appCtx)
                    && optionalCommentChapters != null && !optionalCommentChapters.isEmpty()) {
                chapters = optionalCommentChapters;
            }

            // Wait up to 1.5s for YouTubeMetaEnricher on compilation-style titles before single-song lookup.
            boolean hasChapters = chapters != null && !chapters.isEmpty();
            if (STATE.shouldWaitForCompilationEnricher(isCompilation, !ytKey.isEmpty(), vid, hasChapters, nowTickMs)) {
                MAIN.postDelayed(this, TICK_MS);
                return;
            }

            String chapterBadge = "";
            long effectivePosForChapter = posMs;
            boolean chapterActive = false;
            if (hasChapters) {
                DescriptionChapterParser.Chapter ch =
                        DescriptionChapterParser.chapterAt(chapters, effectivePosForChapter);
                if (ch != null && !ch.label.isEmpty()) {
                    title = ch.label;
                    posMs = Math.max(0L, effectivePosForChapter - ch.startMs);
                    durationMs = 0L; // Never pass full compilation length for an individual chapter.
                    chapterBadge = computeChapterBadge(chapters, ch);
                    chapterActive = true;
                }
            }
            activeBadge = chapterBadge;

            String trackKey = title + "|" + artist + "|" + vid + (chapterActive ? "|ch" : "");
            if (!title.isEmpty() && !trackKey.equals(STATE.getActiveTrackKey())) {
                final int myGen = STATE.beginFetch(trackKey, nowTickMs);
                activeTrack = null;
                resetSyncState();
                final int mySyncGen = syncGen;
                String[] norm = LrclibLyrics.normalizeTrack(title, artist);
                displayTitle = norm[1].isEmpty() ? norm[0] : (norm[1] + " - " + norm[0]);
                final String normTitle = norm[0];
                final String normArtist = norm[1];
                activeMetaSyncKey = SyncTimeline.buildCacheKey("", normArtist, normTitle, durationMs);
                activeSyncKey = SyncTimeline.buildCacheKey(vid, normArtist, normTitle, durationMs);
                SyncTimeline.SyncRecord cachedSync = SyncOffsetStore.get(appCtx, activeSyncKey);
                if (cachedSync == null && !activeMetaSyncKey.equals(activeSyncKey)) {
                    cachedSync = SyncOffsetStore.get(appCtx, activeMetaSyncKey);
                }
                if (cachedSync != null) {
                    offsetMs = cachedSync.offsetMs;
                    syncSource = cachedSync.source;
                    manualOverrideActive = SyncTimeline.SOURCE_MANUAL.equals(cachedSync.source);
                }
                emitStatus();
                UiListener l = uiListener;
                if (l != null) {
                    l.onLyrics("", appCtx.getString(R.string.lyrics_loading), "", activeBadge);
                }
                final String fTitle = title;
                final String fArtist = artist;
                final String fVid = vid;
                final long fDur = durationMs;
                final Context fCtx = appCtx;
                final boolean allowFallback = SecureSettingsStore.isFallbackLyricsProvidersEnabled(appCtx);
                final boolean isMashup = LrclibLyrics.isMultiSongTitle(fTitle, fArtist);
                LYRICS_EXEC.execute(() -> {
                    LrclibLyrics.Track fetched = LrclibFetcher.fetch(
                            fTitle, fArtist, fDur, allowFallback, () -> !STATE.isCurrentFetch(myGen));
                    MAIN.post(() -> {
                        if (!STATE.completeFetch(myGen)) {
                            return;
                        }
                        activeTrack = fetched;
                        if (fetched != null && fetched.title != null && !fetched.title.isEmpty()) {
                            displayTitle = fetched.artist == null || fetched.artist.isEmpty()
                                    ? fetched.title
                                    : (fetched.artist + " - " + fetched.title);
                        }
                        emitStatus();
                        UiListener l2 = uiListener;
                        if (fetched == null && l2 != null) {
                            int msgRes = isMashup ? R.string.lyrics_not_found_mashup : R.string.lyrics_not_found;
                            l2.onLyrics("", "♪ " + displayTitle, fCtx.getString(msgRes), activeBadge);
                            return;
                        }
                        if (fetched != null && fetched.synced && !fetched.lines.isEmpty()) {
                            startAutoSyncPipeline(fCtx, mySyncGen, fVid, normArtist, normTitle, fDur, fetched);
                        }
                    });
                });
            }

            if (activeTrack != null && !activeTrack.lines.isEmpty()) {
                lastBaseMusicPosMs = SyncTimeline.musicElapsedMs(posMs, activeOffTopicSegments);
                long effectivePos = SyncTimeline.effectiveSyncedPosMs(posMs, offsetMs, activeOffTopicSegments);
                long syncedPos = LrclibLyrics.effectivePositionMs(
                        effectivePos, activeTrack.durationMs, activeTrack.loopMode);
                lastLineIndex = LrclibLyrics.windowIndexAt(activeTrack.lines, syncedPos);
                LrclibLyrics.Window w = LrclibLyrics.windowAt(activeTrack.lines, syncedPos);
                String combinedBadge = LrclibLyrics.combineBadges(activeBadge, activeTrack.badge);
                lastPrevLine = w.prev;
                lastCurLine = w.current;
                lastNextLine = w.next;
                lastCombinedBadge = combinedBadge;
                UiListener l = uiListener;
                if (l != null) {
                    l.onLyrics(w.prev, w.current, w.next, combinedBadge);
                }
                long nowMs = SystemClock.elapsedRealtime();
                if (SecureSettingsStore.isAaLyricMirrorEnabled(appCtx)
                        && !w.current.isEmpty()
                        && !w.current.equals(lastPublishedAaLine)
                        && nowMs - lastPublishedAaMs >= 2500L) {
                    lastPublishedAaLine = w.current;
                    lastPublishedAaMs = nowMs;
                    String formatted = AaLyricFormatter.formatLine(w.current);
                    AutoDjMediaService.updateIdleLyricSubtitle(displayTitle, formatted);
                }
            }

            MAIN.postDelayed(this, TICK_MS);
        }
    };
}

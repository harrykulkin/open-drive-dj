package dev.opendrivedj.playback;

/**
 * Pure-JVM decision logic for skip-next and skip-previous transport routing.
 * - {@code forward=true}: native skip if supported; otherwise {@link Action#QUEUE_NEXT}
 *   or {@link Action#NONE} (no {@code relaunchLast()} on queue exhaustion).
 * - {@code forward=false}: native skip if supported; otherwise for players without
 *   {@code ACTION_SKIP_TO_PREVIOUS} (e.g. Brave), {@code <= 3s} prefers {@link Action#QUEUE_PREV}
 *   and {@code > 3s} performs {@link Action#SEEK_TO_ZERO}.
 */
public final class PlaybackSkipPolicy {
    public static final long PREV_RESTART_THRESHOLD_MS = 3_000L;

    public enum Action {
        NATIVE_NEXT,
        NATIVE_PREV,
        QUEUE_NEXT,
        QUEUE_PREV,
        SEEK_TO_ZERO,
        NONE
    }

    private PlaybackSkipPolicy() {
    }

    public static Action resolve(
            boolean isPlaying,
            boolean hasSkipNext,
            boolean hasSkipPrev,
            long positionMs,
            boolean forward,
            boolean hasQueueNext,
            boolean hasQueuePrev) {
        return resolve(isPlaying, hasSkipNext, hasSkipPrev, positionMs, forward, hasQueueNext, hasQueuePrev, false);
    }

    /**
     * Extended decision overload allowing a best-effort native {@code skipToNext()} fallback
     * when {@code DjQueue} is empty and a player (such as Brave playing YouTube) omits
     * {@code ACTION_SKIP_TO_NEXT} from its MediaSession bitmask.
     */
    public static Action resolve(
            boolean isPlaying,
            boolean hasSkipNext,
            boolean hasSkipPrev,
            long positionMs,
            boolean forward,
            boolean hasQueueNext,
            boolean hasQueuePrev,
            boolean hasNativeNextFallback) {
        return resolve(
                isPlaying, hasSkipNext, hasSkipPrev, positionMs, forward,
                hasQueueNext, hasQueuePrev, hasNativeNextFallback, false);
    }

    /**
     * Extended overload where {@code preferQueueForForward} prioritizes OpenDriveDJ's own
     * {@code DjQueue} over {@code ACTION_SKIP_TO_NEXT} (e.g. Brave browser, where native
     * skip-next may be ignored or jump to an unrelated YouTube autoplay item).
     */
    public static Action resolve(
            boolean isPlaying,
            boolean hasSkipNext,
            boolean hasSkipPrev,
            long positionMs,
            boolean forward,
            boolean hasQueueNext,
            boolean hasQueuePrev,
            boolean hasNativeNextFallback,
            boolean preferQueueForForward) {
        if (forward) {
            if (preferQueueForForward && hasQueueNext) {
                return Action.QUEUE_NEXT;
            }
            if (isPlaying && hasSkipNext) {
                return Action.NATIVE_NEXT;
            }
            if (hasQueueNext) {
                return Action.QUEUE_NEXT;
            }
            return hasNativeNextFallback ? Action.NATIVE_NEXT : Action.NONE;
        }
        if (isPlaying && hasSkipPrev) {
            return Action.NATIVE_PREV;
        }
        if (isPlaying) {
            if (positionMs <= PREV_RESTART_THRESHOLD_MS && hasQueuePrev) {
                return Action.QUEUE_PREV;
            }
            return Action.SEEK_TO_ZERO;
        }
        return hasQueuePrev ? Action.QUEUE_PREV : Action.NONE;
    }
}

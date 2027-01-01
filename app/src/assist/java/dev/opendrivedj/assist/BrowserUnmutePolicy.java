package dev.opendrivedj.assist;

import java.util.Locale;

/**
 * Pure-JVM matcher and bounding-box guard for YouTube's "Tap to unmute" overlay pill.
 * Never matches active "Mute" buttons so playing audio cannot be accidentally muted.
 */
public final class BrowserUnmutePolicy {
    public static final String BRAVE_PACKAGE = "com.brave.browser";
    public static final long AUTO_OVERLAY_COOLDOWN_MS = 4500L;
    public static final String[] UNMUTE_LABELS = {
            "탭하여 음소거 해제",
            "tap to unmute",
            "음소거 해제",
            "unmute",
            "소리 켜기"
    };

    private BrowserUnmutePolicy() {
    }

    public static boolean matchesUnmuteLabel(CharSequence text, CharSequence desc) {
        String t = text == null ? "" : text.toString().trim().toLowerCase(Locale.ROOT);
        String d = desc == null ? "" : desc.toString().trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() && d.isEmpty()) {
            return false;
        }
        for (String label : UNMUTE_LABELS) {
            if (t.contains(label) || d.contains(label)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isValidUnmuteBounds(int left, int top, int right, int bottom, int screenW, int screenH) {
        if (right <= left || bottom <= top || screenW <= 0 || screenH <= 0) {
            return false;
        }
        int w = right - left;
        int h = bottom - top;
        if (w < 12 || h < 12) {
            return false;
        }
        if (w > (int) (screenW * 0.88f) && h > (int) (screenH * 0.40f)) {
            return false;
        }
        int cx = left + w / 2;
        int cy = top + h / 2;
        return cx >= 0 && cx <= screenW && cy >= 0 && cy <= (int) (screenH * 0.72f);
    }

    /**
     * Guards automatic lyrics overlay launch after a confirmed browser unmute event.
     * Prevents duplicate opens, respects user auto-overlay toggle and overlay permission,
     * and suppresses rapid re-triggers during the cooldown window.
     */
    public static boolean shouldTriggerAutoOverlay(
            boolean autoOverlayEnabled,
            boolean canDrawOverlays,
            boolean alreadyShowing,
            long nowMs,
            long lastTriggerMs,
            long cooldownMs) {
        if (!autoOverlayEnabled || !canDrawOverlays || alreadyShowing) {
            return false;
        }
        return lastTriggerMs <= 0L || (nowMs - lastTriggerMs) >= cooldownMs;
    }
}

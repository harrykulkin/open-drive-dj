package dev.opendrivedj.assist;

/**
 * Assist-flavor hook backed by {@link BrowserUnmuteAccessibilityService}.
 */
public final class BrowserUnmuteHook {
    private static volatile Runnable onUnmuteSuccessListener;

    private BrowserUnmuteHook() {
    }

    public static boolean isFlavorSupported() {
        return true;
    }

    public static boolean isAvailable() {
        return BrowserUnmuteAccessibilityService.isRunning();
    }

    public static void arm(long windowMs) {
        BrowserUnmuteAccessibilityService.arm(windowMs);
    }

    public static void setOnUnmuteSuccessListener(Runnable listener) {
        onUnmuteSuccessListener = listener;
    }

    static void notifyUnmuteSucceeded() {
        Runnable listener = onUnmuteSuccessListener;
        if (listener != null) {
            listener.run();
        }
    }
}

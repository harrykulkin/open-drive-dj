package dev.opendrivedj.assist;

/**
 * Core-flavor no-op stub. The {@code core} flavor ships with zero accessibility permissions.
 */
public final class BrowserUnmuteHook {
    private BrowserUnmuteHook() {
    }

    public static boolean isFlavorSupported() {
        return false;
    }

    public static boolean isAvailable() {
        return false;
    }

    public static void arm(long windowMs) {
        // No-op in core flavor.
    }

    public static void setOnUnmuteSuccessListener(Runnable listener) {
        // No-op in core flavor.
    }
}

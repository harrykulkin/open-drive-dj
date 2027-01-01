package dev.opendrivedj.assist;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * Opt-in assist-flavor AccessibilityService scoped exclusively to {@code com.brave.browser}.
 * Automatically taps YouTube's "Tap to unmute" overlay pill after DJ playback launch.
 */
public class BrowserUnmuteAccessibilityService extends AccessibilityService {
    private static final int MAX_NODES = 2000;
    private static final long SCAN_THROTTLE_MS = 650L;
    private static final long CLICK_COOLDOWN_MS = 4500L;
    private static final long POLL_MS = 800L;

    private static volatile BrowserUnmuteAccessibilityService live;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastScanMs;
    private long lastClickMs;
    private long armUntilMs;
    private int armGen;

    public static boolean isRunning() {
        return live != null;
    }

    public static void arm(long windowMs) {
        BrowserUnmuteAccessibilityService svc = live;
        if (svc == null) return;
        long clamped = Math.max(1500L, Math.min(windowMs, 15_000L));
        svc.main.post(() -> {
            svc.armUntilMs = Math.max(svc.armUntilMs, SystemClock.elapsedRealtime() + clamped);
            int gen = ++svc.armGen;
            svc.poll(gen);
        });
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        live = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        live = null;
        main.removeCallbacksAndMessages(null);
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (!BrowserUnmutePolicy.BRAVE_PACKAGE.contentEquals(event.getPackageName())) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastScanMs < SCAN_THROTTLE_MS) return;
        lastScanMs = now;
        tryClickUnmute();
    }

    @Override
    public void onInterrupt() {
        // no-op
    }

    private void poll(int gen) {
        if (gen != armGen) return;
        if (tryClickUnmute()) {
            armUntilMs = 0L;
            return;
        }
        if (SystemClock.elapsedRealtime() < armUntilMs) {
            main.postDelayed(() -> poll(gen), POLL_MS);
        }
    }

    private boolean tryClickUnmute() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastClickMs < CLICK_COOLDOWN_MS) return false;
        PowerManager pm = getSystemService(PowerManager.class);
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (pm == null || !pm.isInteractive() || (km != null && km.isKeyguardLocked())) {
            return false;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm != null ? dm.widthPixels : 1080;
        int screenH = dm != null ? dm.heightPixels : 2340;
        for (AccessibilityWindowInfo window : getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || !BrowserUnmutePolicy.BRAVE_PACKAGE.contentEquals(String.valueOf(root.getPackageName()))) {
                continue;
            }
            AccessibilityNodeInfo node = findNode(root, new int[]{MAX_NODES}, screenW, screenH);
            if (node != null) {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                boolean clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                lastClickMs = now;
                if (!clicked) {
                    tapBounds(r, screenW, screenH);
                }
                return true;
            }
        }
        return false;
    }

    private void tapBounds(Rect r, int screenW, int screenH) {
        if (!BrowserUnmutePolicy.isValidUnmuteBounds(r.left, r.top, r.right, r.bottom, screenW, screenH)) {
            return;
        }
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0L, 60L))
                .build();
        dispatchGesture(g, null, main);
    }

    private static AccessibilityNodeInfo findNode(
            AccessibilityNodeInfo node, int[] left, int screenW, int screenH) {
        if (node == null || left[0]-- <= 0) return null;
        if (node.isVisibleToUser()
                && BrowserUnmutePolicy.matchesUnmuteLabel(node.getText(), node.getContentDescription())) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (BrowserUnmutePolicy.isValidUnmuteBounds(r.left, r.top, r.right, r.bottom, screenW, screenH)) {
                return node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findNode(node.getChild(i), left, screenW, screenH);
            if (found != null) return found;
        }
        return null;
    }
}

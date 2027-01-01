package dev.opendrivedj.assist;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import dev.opendrivedj.overlay.LyricsOverlayManager;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.MediaSessionInspector;
import dev.opendrivedj.playback.PlaybackRouter;
import dev.opendrivedj.playback.PlayerTarget;
import dev.opendrivedj.settings.SecureSettingsStore;

/**
 * Opt-in assist-flavor AccessibilityService scoped exclusively to {@code com.brave.browser}.
 * Automatically taps YouTube's "Tap to unmute" overlay pill after DJ playback launch.
 */
public class BrowserUnmuteAccessibilityService extends AccessibilityService {
    private static final String TAG = "OpenDriveDJ-Unmute";
    private static final int MAX_NODES = 2000;
    private static final long SCAN_THROTTLE_MS = 650L;
    private static final long CLICK_COOLDOWN_MS = 4500L;
    private static final long POLL_MS = 800L;
    private static final long VERIFY_GESTURE_DELAY_MS = 450L;
    private static final int MAX_CLICKABLE_ANCESTOR_DEPTH = 5;

    private static volatile BrowserUnmuteAccessibilityService live;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastScanMs;
    private long lastClickMs;
    private long lastOverlayTriggerMs;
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
                AccessibilityNodeInfo clickNode = findClickableAncestor(node, screenW, screenH);
                boolean clicked = clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                lastClickMs = now;
                Log.i(TAG, clicked ? "UNMUTE_CLICKED" : "UNMUTE_CLICK_FAILED");
                if (!clicked) {
                    tapBounds(r, screenW, screenH);
                } else {
                    // Chromium WebView can report ACTION_CLICK=true while ignoring synthetic clicks
                    // for WebAudio user-gesture unlock; verify after 450ms and tap live center if still shown.
                    main.postDelayed(() -> verifyOrGestureUnmute(screenW, screenH), VERIFY_GESTURE_DELAY_MS);
                }
                return true;
            }
        }
        return false;
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo btn, int screenW, int screenH) {
        AccessibilityNodeInfo cur = btn;
        for (int up = 0; up < MAX_CLICKABLE_ANCESTOR_DEPTH && cur != null; up++) {
            if (cur.isClickable()) {
                Rect r = new Rect();
                cur.getBoundsInScreen(r);
                if (BrowserUnmutePolicy.isValidUnmuteBounds(r.left, r.top, r.right, r.bottom, screenW, screenH)) {
                    return cur;
                }
            }
            cur = cur.getParent();
        }
        return btn;
    }

    private void verifyOrGestureUnmute(int screenW, int screenH) {
        PowerManager pm = getSystemService(PowerManager.class);
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (pm == null || !pm.isInteractive() || (km != null && km.isKeyguardLocked())) {
            return;
        }
        for (AccessibilityWindowInfo window : getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || !BrowserUnmutePolicy.BRAVE_PACKAGE.contentEquals(String.valueOf(root.getPackageName()))) {
                continue;
            }
            AccessibilityNodeInfo stillThere = findNode(root, new int[]{MAX_NODES}, screenW, screenH);
            if (stillThere != null) {
                Rect r = new Rect();
                stillThere.getBoundsInScreen(r);
                tapBounds(r, screenW, screenH);
                return;
            }
        }
        // Unmute pill disappeared after ACTION_CLICK; safe to show lyrics overlay now.
        onUnmuteSucceeded();
    }

    private void onUnmuteSucceeded() {
        BrowserUnmuteHook.notifyUnmuteSucceeded();
        long now = SystemClock.elapsedRealtime();
        Context app = getApplicationContext();
        if (!BrowserUnmutePolicy.shouldTriggerAutoOverlay(
                SecureSettingsStore.isAaAutoOverlayEnabled(app),
                Settings.canDrawOverlays(app),
                LyricsOverlayManager.isShowing(),
                now,
                lastOverlayTriggerMs,
                BrowserUnmutePolicy.AUTO_OVERLAY_COOLDOWN_MS)) {
            return;
        }
        lastOverlayTriggerMs = now;
        PlayerTarget target = SecureSettingsStore.getPlayerTarget(app);
        ActiveTrackContext cur = MediaSessionInspector.inspect(app, target);
        String title = cur == null ? "" : cur.title;
        String artist = cur == null ? "" : cur.artist;
        String videoId = (cur != null && !cur.videoId.isEmpty())
                ? cur.videoId
                : PlaybackRouter.getLastLaunchedVideoId();
        Log.i(TAG, "UNMUTE_AUTO_OVERLAY_SHOW");
        LyricsOverlayManager.show(app, title, artist, videoId);
    }

    private void tapBounds(Rect r, int screenW, int screenH) {
        if (r == null || !BrowserUnmutePolicy.isValidUnmuteBounds(r.left, r.top, r.right, r.bottom, screenW, screenH)) {
            return;
        }
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0L, 60L))
                .build();
        boolean dispatched = dispatchGesture(g, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                Log.i(TAG, "UNMUTE_GESTURE_OK");
                onUnmuteSucceeded();
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                Log.i(TAG, "UNMUTE_GESTURE_CANCELLED");
            }
        }, main);
        if (!dispatched) {
            Log.i(TAG, "UNMUTE_GESTURE_REJECTED");
        }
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

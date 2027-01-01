package dev.opendrivedj.auto;

/**
 * Tracks Android Auto (gearhead) connection state independently from other
 * MediaBrowserService clients (such as systemui or bluetooth) so their
 * {@code onGetRoot()} calls never clear {@code carConnected}.
 */
public final class CarConnectionState {
    public static final String GEARHEAD_PACKAGE = "com.google.android.projection.gearhead";

    private volatile boolean connected = false;

    public boolean isConnected() {
        return connected;
    }

    /**
     * Marks connected when Android Auto (gearhead) binds.
     * Non-gearhead clients never clear an active connection.
     */
    public boolean onClientConnected(String clientPackageName) {
        if (GEARHEAD_PACKAGE.equals(clientPackageName)) {
            connected = true;
            return true;
        }
        return false;
    }

    public void onCarModeExited() {
        connected = false;
    }

    public void onServiceDestroyed() {
        connected = false;
    }
}

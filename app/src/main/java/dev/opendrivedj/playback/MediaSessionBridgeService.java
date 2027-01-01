package dev.opendrivedj.playback;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Minimal NotificationListenerService required by Android so
 * {@link android.media.session.MediaSessionManager#getActiveSessions} can read active media sessions.
 *
 * <p>Privacy invariant: notifications themselves are never read, stored, or forwarded.
 */
public class MediaSessionBridgeService extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        // Intentionally ignored — only used as a MediaSessionManager component token.
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // Intentionally ignored.
    }
}

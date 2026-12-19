package app.songhome.launcher.media

import android.service.notification.NotificationListenerService

/**
 * Exists only so the user can grant "notification access", which Android requires before
 * MediaSessionManager.getActiveSessions shows other apps' media sessions. It does nothing itself.
 */
class MediaListenerService : NotificationListenerService()

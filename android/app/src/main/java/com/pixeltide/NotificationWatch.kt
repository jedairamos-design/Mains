package com.pixeltide

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Notes which apps are waiting. It never reads a notification's text, and stores or sends nothing. */
class NotificationWatch : NotificationListenerService() {
    private val colours by lazy { AppColour(packageManager) }

    override fun onListenerConnected() {
        Waiting.clear()
        try { activeNotifications?.forEach { add(it, currentRanking) } } catch (_: SecurityException) {}
    }

    override fun onListenerDisconnected() = Waiting.clear()
    override fun onNotificationPosted(n: StatusBarNotification, ranking: RankingMap) = add(n, ranking)
    override fun onNotificationRemoved(n: StatusBarNotification) = Waiting.remove(n.key)

    private fun add(n: StatusBarNotification, ranking: RankingMap?) {
        val note = n.notification
        val rank = Ranking()
        val silent = ranking?.getRanking(n.key, rank) == true && rank.importance < NotificationManager.IMPORTANCE_DEFAULT
        // Music players, downloads, silent notices and group headers are not someone waiting.
        if (silent || n.isOngoing || n.packageName == packageName || note.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            Waiting.remove(n.key); return
        }
        Waiting.post(n.key, colours.of(n.packageName, note.color), n.postTime, note.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }
}

package com.example.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.ConcurrentHashMap

data class CachedNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAtMs: Long,
    val canReply: Boolean,
    val isGroupSummary: Boolean = false
)

private data class ReplyActionTarget(
    val actionIntent: PendingIntent,
    val remoteInputs: Array<RemoteInput>
)

class SkyPilotNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        syncFromActiveNotifications()
    }

    override fun onListenerDisconnected() {
        if (instance === this) {
            instance = null
        }
        cachedNotifications.clear()
        replyTargets.clear()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            upsertNotification(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) {
            cachedNotifications.remove(sbn.key)
            replyTargets.remove(sbn.key)
        }
    }

    private fun syncFromActiveNotifications() {
        try {
            cachedNotifications.clear()
            replyTargets.clear()
            activeNotifications?.forEach { upsertNotification(it) }
        } catch (_: Exception) {
        }
    }

    private fun upsertNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == packageName) return
        val notif = sbn.notification ?: return
        val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (notif.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        if (isOngoing) return

        val extras = notif.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val plainText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifEmpty { plainText }.ifEmpty { subText }
        if (title.isEmpty() && body.isEmpty()) return

        val appLabel = resolveAppLabel(pkg)
        val replyTarget = extractReplyTarget(notif)
        val isSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        cachedNotifications[sbn.key] = CachedNotification(
            key = sbn.key,
            packageName = pkg,
            appLabel = appLabel,
            title = title.ifEmpty { appLabel },
            text = body.take(240),
            postedAtMs = sbn.postTime,
            canReply = replyTarget != null,
            isGroupSummary = isSummary
        )
        if (replyTarget != null) {
            replyTargets[sbn.key] = replyTarget
        } else {
            replyTargets.remove(sbn.key)
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(appInfo).toString().ifBlank { pkg.substringAfterLast('.') }
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    private fun extractReplyTarget(notification: Notification): ReplyActionTarget? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs
            val intent = action.actionIntent
            if (intent != null && inputs != null && inputs.isNotEmpty()) {
                return ReplyActionTarget(actionIntent = intent, remoteInputs = inputs)
            }
        }
        return null
    }

    companion object {
        @Volatile
        private var instance: SkyPilotNotificationListenerService? = null

        private val cachedNotifications = ConcurrentHashMap<String, CachedNotification>()
        private val replyTargets = ConcurrentHashMap<String, ReplyActionTarget>()

        fun isEnabled(context: Context): Boolean {
            return try {
                NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            } catch (_: Exception) {
                false
            }
        }

        fun listNotifications(filterQuery: String = "", limit: Int = 8): List<CachedNotification> {
            instance?.syncFromActiveNotifications()
            val q = filterQuery.trim().lowercase()
            val all = cachedNotifications.values.toList()
            val nonSummaryPkgs = all.asSequence()
                .filter { !it.isGroupSummary }
                .map { it.packageName }
                .toHashSet()
            return all
                .asSequence()
                .filter { !(it.isGroupSummary && it.packageName in nonSummaryPkgs) }
                .filter { item ->
                    if (q.isEmpty()) true
                    else item.title.lowercase().contains(q) ||
                        item.appLabel.lowercase().contains(q) ||
                        item.text.lowercase().contains(q) ||
                        item.packageName.lowercase().contains(q)
                }
                .sortedByDescending { it.postedAtMs }
                .take(limit)
                .toList()
        }

        fun readNotificationsSummary(context: Context, filterQuery: String = ""): String {
            if (!isEnabled(context)) {
                return "Failed: Enable Notification Reader access in Setup first."
            }
            val items = listNotifications(filterQuery, limit = 8)
            if (items.isEmpty()) {
                return if (filterQuery.isBlank()) {
                    "No unread notifications right now."
                } else {
                    "No notifications matching '$filterQuery'."
                }
            }
            return buildString {
                append("Active notifications (${items.size}): ")
                items.forEachIndexed { idx, item ->
                    if (idx > 0) append(" | ")
                    val replyTag = if (item.canReply) " [replyable]" else ""
                    append("${idx + 1}) ${item.appLabel} - ${item.title}: ${item.text.take(110)}$replyTag")
                }
            }
        }

        fun findBestReplyableNotification(targetQuery: String): CachedNotification? {
            instance?.syncFromActiveNotifications()
            val q = targetQuery.trim().lowercase()
            val candidates = cachedNotifications.values
                .filter { it.canReply }
                .sortedByDescending { it.postedAtMs }
            if (q.isEmpty()) return candidates.firstOrNull()
            return candidates.firstOrNull {
                it.key == targetQuery ||
                    it.title.lowercase() == q ||
                    it.appLabel.lowercase() == q
            } ?: candidates.firstOrNull {
                it.title.lowercase().contains(q) ||
                    it.appLabel.lowercase().contains(q) ||
                    it.text.lowercase().contains(q)
            }
        }

        fun sendReply(context: Context, key: String, message: String): String {
            if (!isEnabled(context)) {
                return "Failed: Enable Notification Reader access in Setup first."
            }
            val cleanMsg = message.trim()
            if (cleanMsg.isEmpty()) return "Failed: empty reply message"
            val target = replyTargets[key]
                ?: return "Failed: notification reply action is no longer available"
            return try {
                val bundle = Bundle()
                for (remoteInput in target.remoteInputs) {
                    bundle.putCharSequence(remoteInput.resultKey, cleanMsg)
                }
                val replyIntent = Intent()
                RemoteInput.addResultsToIntent(target.remoteInputs, replyIntent, bundle)
                target.actionIntent.send(context, 0, replyIntent)
                val info = cachedNotifications[key]
                if (info != null) {
                    "replied to ${info.title} on ${info.appLabel}"
                } else {
                    "sent reply"
                }
            } catch (_: Exception) {
                "Failed sending notification reply"
            }
        }

        fun dismissNotifications(context: Context, targetQuery: String): String {
            if (!isEnabled(context)) {
                return "Failed: Enable Notification Reader access in Setup first."
            }
            val service = instance ?: return "Failed: Notification listener disconnected"
            service.syncFromActiveNotifications()
            val q = targetQuery.trim().lowercase()
            val clearAll = q.isEmpty() || q in setOf("all", "sab", "clear", "*")
            val items = cachedNotifications.values.toList()
            if (items.isEmpty()) return "no active notifications to clear"
            var count = 0
            for (item in items) {
                val matches = clearAll ||
                    item.key == targetQuery ||
                    item.title.lowercase().contains(q) ||
                    item.appLabel.lowercase().contains(q)
                if (matches) {
                    try {
                        service.cancelNotification(item.key)
                        cachedNotifications.remove(item.key)
                        replyTargets.remove(item.key)
                        count += 1
                    } catch (_: Exception) {
                    }
                }
            }
            return if (count > 0) {
                "dismissed $count notification(s)"
            } else {
                "Failed: no notification matching '$targetQuery'"
            }
        }
    }
}

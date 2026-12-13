package com.example.jarvis

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

/** Gelen mesaj bildirimlerini okur (WhatsApp, SMS, Telegram...). Ücretsiz, API gerektirmez. */
class NotifService : NotificationListenerService() {

    companion object {
        private val APPS = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "org.thoughtcrime.securesms" to "Signal",
            "com.google.android.apps.messaging" to "Mesajlar",
            "com.samsung.android.messaging" to "Mesajlar",
            "com.android.mms" to "Mesajlar",
            "com.instagram.android" to "Instagram"
        )
        private val COUNT_ONLY = Regex("^\\d+\\s+\\S*\\s*(yeni\\s+)?(mesaj|message).*", RegexOption.IGNORE_CASE)

        fun isEnabled(ctx: Context) =
            NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val known = APPS[sbn.packageName]
        if (known == null && n.category != Notification.CATEGORY_MESSAGE) return

        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (title.startsWith("WhatsApp") || COUNT_ONLY.matches(text)) return

        val app = known ?: try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (_: Exception) { sbn.packageName }

        val reply = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
        Inbox.add(InboxItem(title, text, app, System.currentTimeMillis(), reply))
    }
}

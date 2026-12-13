package com.example.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** WhatsApp'ta mesaj hazır olunca "Gönder" düğmesine basar. Ücretsiz, API gerektirmez. */
class WaSendService : AccessibilityService() {

    companion object {
        @Volatile private var armedAt = 0L

        fun arm() { armedAt = System.currentTimeMillis() }
        fun disarm() { armedAt = 0L }

        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, WaSendService::class.java).flattenToString()
            val list = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return list.split(':').any { it.equals(me, true) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val t = armedAt
        if (t == 0L) return
        if (System.currentTimeMillis() - t > 15_000) { disarm(); return }
        val root = rootInActiveWindow ?: return
        val btn = findSend(root) ?: return
        var n: AccessibilityNodeInfo? = btn
        while (n != null && !n.isClickable) n = n.parent
        if (n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            disarm()
        }
    }

    private fun findSend(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/send")
                ?.firstOrNull()?.let { return it }
        }
        return scan(root)
    }

    private fun scan(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val d = n.contentDescription?.toString()?.lowercase()
        if (d == "gönder" || d == "send") return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            scan(c)?.let { return it }
        }
        return null
    }

    override fun onInterrupt() {}
}

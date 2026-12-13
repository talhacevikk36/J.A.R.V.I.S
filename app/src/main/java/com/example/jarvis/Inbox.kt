package com.example.jarvis

import android.app.Notification

data class InboxItem(
    val sender: String,
    val text: String,
    val app: String,
    val time: Long,
    val reply: Notification.Action?
)

object Inbox {
    private val items = ArrayDeque<InboxItem>()

    @Synchronized fun add(i: InboxItem) {
        val last = items.lastOrNull()
        if (last != null && last.sender == i.sender && last.text == i.text) return
        items.addLast(i)
        while (items.size > 50) items.removeFirst()
    }

    @Synchronized fun recent(count: Int, sender: String?): List<InboxItem> =
        items.filter { sender.isNullOrBlank() || it.sender.contains(sender, true) }.takeLast(count)

    @Synchronized fun lastRepliable(sender: String): InboxItem? =
        items.lastOrNull { it.sender.contains(sender, true) && it.reply != null }
}

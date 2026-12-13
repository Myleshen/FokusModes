package dev.myleshen.fokus

import android.app.NotificationManager

data class DndSnapshot(
    val filter: Int,
    val categories: Int,
    val callSenders: Int,
    val messageSenders: Int,
    val conversationSenders: Int,
    val suppressedEffects: Int,
) {
    fun toPolicy(): NotificationManager.Policy = NotificationManager.Policy(
        categories,
        callSenders,
        messageSenders,
        conversationSenders,
        suppressedEffects,
    )

    companion object {
        fun from(filter: Int, policy: NotificationManager.Policy): DndSnapshot = DndSnapshot(
            filter = filter,
            categories = policy.priorityCategories,
            callSenders = policy.priorityCallSenders,
            messageSenders = policy.priorityMessageSenders,
            conversationSenders = policy.priorityConversationSenders,
            suppressedEffects = policy.suppressedVisualEffects,
        )
    }
}

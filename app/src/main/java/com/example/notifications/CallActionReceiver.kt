package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.repository.ChatRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DECLINE_CALL) return
        val conversationId = intent.getStringExtra(NotificationHelper.EXTRA_CALL_CONVERSATION_ID)
            ?.takeIf { it.isNotBlank() } ?: return

        NotificationHelper.cancelIncomingCallNotification(context, conversationId)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ChatRepository(context).declineCallSession(conversationId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.example.notifications.ACTION_DECLINE_CALL"
    }
}

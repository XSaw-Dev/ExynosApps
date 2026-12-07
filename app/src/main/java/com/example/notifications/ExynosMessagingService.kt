package com.example.notifications

import android.util.Log
import com.example.R
import com.example.data.preferences.DataSaverPreferences
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class ExynosMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        val prefs = DataSaverPreferences(applicationContext)
        serviceScope.launch {
            prefs.saveFcmToken(token)
            val uid = Firebase.auth.currentUser?.uid ?: return@launch
            val path = "users/$uid"
            try {
                val db = FirestoreProvider.getInstance(applicationContext)
                db.collection("users").document(uid).update(
                    mapOf(
                        "fcmToken" to token,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, path)
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val prefs = DataSaverPreferences(applicationContext)
        serviceScope.launch {
            val settings = prefs.settingsFlow.first()
            if (!settings.notificationsEnabled) return@launch

            val data = remoteMessage.data
            val conversationId = data["conversationId"] ?: "general"
            val title = remoteMessage.notification?.title ?: data["title"] ?: "ExynosGram"
            val body = remoteMessage.notification?.body ?: data["body"] ?: "Pesan baru"

            NotificationHelper.showChatNotification(
                context = applicationContext,
                conversationId = conversationId,
                title = title,
                body = body
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private companion object {
        const val TAG = "ExynosFCM"
    }
}

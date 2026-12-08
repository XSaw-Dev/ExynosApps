package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    const val CHANNEL_ID = "exynosgram_messages"
    const val CHANNEL_CALLS_ID = "exynosgram_calls"
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_CALL_CONVERSATION_ID = "extra_call_conversation_id"
    const val EXTRA_CALL_ACTION = "extra_call_action"
    const val EXTRA_CALL_WITH_VIDEO = "extra_call_with_video"
    const val CALL_ACTION_ANSWER = "ANSWER"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.channel_messages_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_messages_desc)
                    enableVibration(true)
                    setShowBadge(true)
                }
                manager.createNotificationChannel(channel)
            }
            if (manager.getNotificationChannel(CHANNEL_CALLS_ID) == null) {
                val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .build()
                val callChannel = NotificationChannel(
                    CHANNEL_CALLS_ID,
                    context.getString(R.string.channel_calls_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_calls_desc)
                    enableVibration(true)
                    setSound(ringtoneUri, audioAttrs)
                    setShowBadge(true)
                }
                manager.createNotificationChannel(callChannel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showChatNotification(
        context: Context,
        conversationId: String,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_exynos)
            .setContentTitle(title.ifBlank { "ExynosGram" })
            .setContentText(body.ifBlank { "Pesan baru masuk" })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(conversationId.hashCode(), notification)
        } catch (_: SecurityException) {
            // Ignored when notification permission was revoked
        }
    }

    fun showIncomingCallNotification(
        context: Context,
        conversationId: String,
        callerTitle: String,
        subtitle: String,
        isVideoCall: Boolean
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val baseCode = ("call_$conversationId").hashCode()

        val answerVoiceIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CALL_CONVERSATION_ID, conversationId)
            putExtra(EXTRA_CALL_ACTION, CALL_ACTION_ANSWER)
            putExtra(EXTRA_CALL_WITH_VIDEO, isVideoCall)
        }
        val answerPendingIntent = PendingIntent.getActivity(
            context,
            baseCode + 1,
            answerVoiceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerVideoIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CALL_CONVERSATION_ID, conversationId)
            putExtra(EXTRA_CALL_ACTION, CALL_ACTION_ANSWER)
            putExtra(EXTRA_CALL_WITH_VIDEO, true)
        }
        val answerVideoPendingIntent = PendingIntent.getActivity(
            context,
            baseCode + 2,
            answerVideoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_DECLINE_CALL
            putExtra(EXTRA_CALL_CONVERSATION_ID, conversationId)
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            baseCode + 3,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val caller = Person.Builder()
            .setName(callerTitle.ifBlank { "ExynosGram" })
            .setImportant(true)
            .build()

        val style = NotificationCompat.CallStyle.forIncomingCall(
            caller,
            declinePendingIntent,
            answerPendingIntent
        ).setIsVideo(isVideoCall)

        val builder = NotificationCompat.Builder(context, CHANNEL_CALLS_ID)
            .setSmallIcon(R.drawable.ic_stat_exynos)
            .setContentTitle(callerTitle.ifBlank { "Panggilan Masuk" })
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setOngoing(true)
            .setStyle(style)
            .setContentIntent(answerPendingIntent)

        if (!isVideoCall) {
            builder.addAction(
                0,
                "Angkat + Video",
                answerVideoPendingIntent
            )
        }

        try {
            NotificationManagerCompat.from(context).notify(callNotificationId(conversationId), builder.build())
        } catch (_: SecurityException) {
            // Ignored when notification permission was revoked
        }
    }

    fun cancelIncomingCallNotification(context: Context, conversationId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(callNotificationId(conversationId))
        }
    }

    private fun callNotificationId(conversationId: String): Int =
        ("call_notif_$conversationId").hashCode()
}

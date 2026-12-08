package com.example.calls

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.notifications.NotificationHelper

class ActiveCallService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasCamera = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic && !hasCamera) {
            stopSelf()
            return START_NOT_STICKY
        }

        NotificationHelper.ensureChannel(this)
        val title = intent?.getStringExtra(EXTRA_CALL_TITLE).orEmpty().ifBlank { "Panggilan Berlangsung" }
        val withCamera = intent?.getBooleanExtra(EXTRA_WITH_CAMERA, false) == true

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            ONGOING_CALL_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, NotificationHelper.CHANNEL_CALLS_ID)
            .setSmallIcon(R.drawable.ic_stat_exynos)
            .setContentTitle(title)
            .setContentText(if (withCamera) "Video call aktif • Ketuk untuk kembali" else "Panggilan suara aktif • Ketuk untuk kembali")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .build()

        var serviceType = 0
        if (hasMic) {
            serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if (hasCamera && withCamera) {
            serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }

        try {
            ServiceCompat.startForeground(
                this,
                ONGOING_CALL_NOTIFICATION_ID,
                notification,
                serviceType
            )
        } catch (_: SecurityException) {
            stopSelf()
        }

        return START_NOT_STICKY
    }

    companion object {
        private const val ONGOING_CALL_NOTIFICATION_ID = 88401
        private const val ACTION_STOP = "com.example.calls.ACTION_STOP_CALL_SERVICE"
        private const val EXTRA_CALL_TITLE = "extra_call_title"
        private const val EXTRA_WITH_CAMERA = "extra_with_camera"

        fun start(context: Context, title: String, withCamera: Boolean) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasCam = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic && !hasCam) return

            val intent = Intent(context, ActiveCallService::class.java).apply {
                putExtra(EXTRA_CALL_TITLE, title)
                putExtra(EXTRA_WITH_CAMERA, withCamera)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Ignore if OS restricts foreground start from background state
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ActiveCallService::class.java))
            }
        }
    }
}

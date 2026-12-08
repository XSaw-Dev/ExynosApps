package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.bluetooth.BluetoothChatManager
import com.example.data.preferences.DataSaverPreferences
import com.example.data.repository.ChatRepository
import com.example.notifications.NotificationHelper
import com.example.ui.auth.AuthScreen
import com.example.ui.screens.ExynosHomeScreen
import com.example.ui.theme.ExynosGramTheme
import com.example.ui.viewmodel.ExynosViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

data class PendingCallAction(
    val conversationId: String,
    val withVideo: Boolean,
    val nonce: Long = System.currentTimeMillis()
)

class MainActivity : ComponentActivity() {
    private var notificationConversationId by mutableStateOf<String?>(null)
    private var pendingCallAction by mutableStateOf<PendingCallAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)
        handleIncomingIntent(intent)

        setContent {
            ExynosGramTheme {
                ExynosGramApp(
                    initialConversationId = notificationConversationId,
                    pendingCallAction = pendingCallAction,
                    onConsumeCallAction = { pendingCallAction = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        notificationConversationId = intent.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
        val callConvId = intent.getStringExtra(NotificationHelper.EXTRA_CALL_CONVERSATION_ID)
        val callAction = intent.getStringExtra(NotificationHelper.EXTRA_CALL_ACTION)
        if (!callConvId.isNullOrBlank() && callAction == NotificationHelper.CALL_ACTION_ANSWER) {
            val withVideo = intent.getBooleanExtra(NotificationHelper.EXTRA_CALL_WITH_VIDEO, false)
            pendingCallAction = PendingCallAction(
                conversationId = callConvId,
                withVideo = withVideo,
                nonce = System.nanoTime()
            )
            intent.removeExtra(NotificationHelper.EXTRA_CALL_ACTION)
        }
    }
}

@Composable
fun ExynosGramApp(
    initialConversationId: String?,
    pendingCallAction: PendingCallAction?,
    onConsumeCallAction: () -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    val appScope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val signedInUser = currentUser
    if (signedInUser == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = signedInUser.uid
        key(uid) {
            val viewModel: ExynosViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        ExynosViewModel(
                            repository = ChatRepository(app),
                            preferences = DataSaverPreferences(app),
                            bluetoothManager = BluetoothChatManager(app),
                            appContext = app,
                            currentUserId = uid
                        )
                    }
                }
            )
            ExynosHomeScreen(
                viewModel = viewModel,
                initialConversationId = initialConversationId,
                pendingCallAction = pendingCallAction,
                onConsumeCallAction = onConsumeCallAction,
                appScope = appScope
            )
        }
    }
}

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
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    private var notificationConversationId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)
        notificationConversationId = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)

        setContent {
            ExynosGramTheme {
                ExynosGramApp(initialConversationId = notificationConversationId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationConversationId = intent.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
    }
}

@Composable
fun ExynosGramApp(initialConversationId: String?) {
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
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        ExynosViewModel(
                            repository = ChatRepository(db),
                            preferences = DataSaverPreferences(app),
                            appContext = app,
                            currentUserId = uid
                        )
                    }
                }
            )
            ExynosHomeScreen(
                viewModel = viewModel,
                initialConversationId = initialConversationId,
                appScope = appScope
            )
        }
    }
}

package com.example.data.remote

import android.content.Context
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings

/**
 * Provides the named Firestore instance configured once with a bounded 40 MB
 * persistent local disk cache so repeated reads are served locally first,
 * preventing unnecessary load and quota spikes on the Firebase backend.
 */
object FirestoreProvider {
    private const val CACHE_SIZE_BYTES = 40L * 1024L * 1024L

    @Volatile
    private var configured = false

    fun getInstance(context: Context): FirebaseFirestore {
        val appContext = context.applicationContext
        val databaseId = appContext.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(databaseId)
        if (!configured) {
            synchronized(this) {
                if (!configured) {
                    try {
                        val cacheSettings = PersistentCacheSettings.newBuilder()
                            .setSizeBytes(CACHE_SIZE_BYTES)
                            .build()
                        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(cacheSettings)
                            .build()
                    } catch (_: IllegalStateException) {
                        // Firestore instance already started on this process
                    }
                    configured = true
                }
            }
        }
        return db
    }
}

package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.offlineOutboxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "toker_offline_outbox"
)

@Serializable
data class PendingOutboxMessage(
    val clientMessageId: String,
    val conversationId: String,
    val participantIds: List<String>,
    val senderPublicKey: String,
    val ciphertextBase64: String,
    val ivBase64: String,
    val messageType: String = "TEXT",
    val previewCiphertextBase64: String = ciphertextBase64,
    val previewIvBase64: String = ivBase64,
    val expiresAtMillis: Long? = null,
    val enqueuedAtMillis: Long = System.currentTimeMillis(),
    val attempts: Int = 0
)

object OfflineOutboxSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(items: List<PendingOutboxMessage>): String = json.encodeToString(items)

    fun decode(raw: String?): List<PendingOutboxMessage> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PendingOutboxMessage>>(raw) }
            .getOrDefault(emptyList())
    }
}

/**
 * Persistent FIFO Outbox Queue backed by Preferences DataStore + an in-memory [FifoOutboxQueue]
 * and [ConnectivityManager.NetworkCallback].
 * Guarantees exact send-order delivery across offline periods and process restarts.
 */
class OfflineOutboxStore(context: Context) {
    private val appContext = context.applicationContext
    private val flushMutex = Mutex()
    private val inMemoryQueue = FifoOutboxQueue<PendingOutboxMessage> { it.clientMessageId }
    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private object Keys {
        val FIFO_QUEUE_JSON = stringPreferencesKey("fifo_outbox_queue_json")
    }

    val pendingItems: Flow<List<PendingOutboxMessage>> =
        appContext.offlineOutboxDataStore.data.map { prefs ->
            OfflineOutboxSerializer.decode(prefs[Keys.FIFO_QUEUE_JSON])
        }

    suspend fun enqueue(item: PendingOutboxMessage) {
        flushMutex.withLock {
            hydrateFromDiskLocked()
            if (inMemoryQueue.enqueue(item)) {
                persistQueueLocked()
            }
        }
    }

    /**
     * Flushes queued items in strict FIFO order using [sender].
     * Stops immediately on the first transient failure so later messages never overtake earlier ones.
     */
    suspend fun flushInOrder(
        sender: suspend (PendingOutboxMessage) -> Result<Unit>
    ): Int {
        var sentCount = 0
        flushMutex.withLock {
            hydrateFromDiskLocked()
            while (!inMemoryQueue.isEmpty()) {
                val head = inMemoryQueue.peek() ?: break
                val result = sender(head)
                if (result.isSuccess) {
                    inMemoryQueue.dequeue()
                    sentCount++
                    persistQueueLocked()
                } else {
                    break
                }
            }
        }
        return sentCount
    }

    fun observeConnectivityAndFlush(
        scope: CoroutineScope,
        sender: suspend (PendingOutboxMessage) -> Result<Unit>
    ): () -> Unit {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return {}
        val ioScope = CoroutineScope(scope.coroutineContext + SupervisorJob() + Dispatchers.IO)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                ioScope.launch { flushInOrder(sender) }
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        return {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }

    private suspend fun hydrateFromDiskLocked() {
        val prefs = appContext.offlineOutboxDataStore.data.first()
        val stored = OfflineOutboxSerializer.decode(prefs[Keys.FIFO_QUEUE_JSON])
        inMemoryQueue.restoreAll(stored)
        _pendingCount.value = inMemoryQueue.size()
    }

    private suspend fun persistQueueLocked() {
        val snapshot = inMemoryQueue.snapshot()
        appContext.offlineOutboxDataStore.edit { prefs ->
            prefs[Keys.FIFO_QUEUE_JSON] = OfflineOutboxSerializer.encode(snapshot)
        }
        _pendingCount.value = snapshot.size
    }
}

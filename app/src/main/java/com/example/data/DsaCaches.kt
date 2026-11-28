package com.example.data

import androidx.compose.runtime.Immutable
import java.util.Locale

/**
 * Thread-safe O(1) access-ordered LRU cache for decrypted messages, conversation previews,
 * and decoded cryptographic fingerprints so list emissions or countdown ticks never re-decrypt
 * unchanged ciphertexts.
 */
class BoundedLruCache<K : Any, V : Any>(
    private val maxEntries: Int = 512
) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V) {
        map[key] = value
    }

    @Synchronized
    fun getOrPut(key: K, compute: () -> V): V {
        map[key]?.let { return it }
        val created = compute()
        map[key] = created
        return created
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size
}

/**
 * O(L + K) prefix Trie for fast autocomplete and contact/user directory prefix lookups
 * without scanning the entire list on every keystroke.
 */
class PrefixTrieIndex<T : Any> {
    private class TrieNode<T : Any> {
        val children = HashMap<Char, TrieNode<T>>(8)
        val items = LinkedHashSet<T>()
    }

    private val root = TrieNode<T>()

    fun insert(key: String, item: T) {
        val clean = key.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return
        var node = root
        for (ch in clean) {
            node = node.children.getOrPut(ch) { TrieNode() }
            node.items.add(item)
        }
    }

    /**
     * Indexes full string plus whitespace-delimited tokens (e.g., first/last name, @handle without '@')
     * so autocomplete matches any name token in O(L + K).
     */
    fun insertSearchFields(item: T, vararg fields: String) {
        for (field in fields) {
            val trimmed = field.trim().lowercase(Locale.ROOT)
            if (trimmed.isEmpty()) continue
            insert(trimmed, item)
            val strippedHandle = trimmed.removePrefix("@")
            if (strippedHandle != trimmed && strippedHandle.isNotEmpty()) {
                insert(strippedHandle, item)
            }
            trimmed.split(' ', '_', '-', '.')
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != trimmed }
                .forEach { token -> insert(token, item) }
        }
    }

    fun searchPrefix(prefix: String, limit: Int = 50): List<T> {
        val clean = prefix.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return emptyList()
        var node = root
        for (ch in clean) {
            node = node.children[ch] ?: return emptyList()
        }
        return if (node.items.size <= limit) {
            node.items.toList()
        } else {
            node.items.take(limit)
        }
    }
}

/**
 * O(1) Conversation List Reordering using a HashMap + Doubly Linked List (LRU-head pattern).
 * Moving an active conversation to the top on send/receive takes O(1) pointer rewiring
 * instead of O(N log N) full-list re-sorting.
 */
class ConversationLruOrderIndex<T : Any>(
    private val idSelector: (T) -> String
) {
    private class Node<T : Any>(
        val id: String,
        var value: T,
        var prev: Node<T>? = null,
        var next: Node<T>? = null
    )

    private val index = HashMap<String, Node<T>>(64)
    private var head: Node<T>? = null
    private var tail: Node<T>? = null

    @Synchronized
    fun seed(orderedNewestFirst: List<T>) {
        index.clear()
        head = null
        tail = null
        for (item in orderedNewestFirst) {
            val id = idSelector(item)
            if (id.isBlank() || index.containsKey(id)) continue
            val node = Node(id = id, value = item)
            appendTail(node)
            index[id] = node
        }
    }

    /**
     * O(1) promote-to-top when a message is sent or received in conversation [id].
     */
    @Synchronized
    fun onConversationActivity(updatedItem: T) {
        val id = idSelector(updatedItem)
        if (id.isBlank()) return
        val existing = index[id]
        if (existing != null) {
            existing.value = updatedItem
            moveToHead(existing)
        } else {
            val node = Node(id = id, value = updatedItem)
            prependHead(node)
            index[id] = node
        }
    }

    /**
     * O(1) updates an existing conversation's metadata (e.g., unread count/presence) without reordering.
     */
    @Synchronized
    fun updateInPlace(updatedItem: T): Boolean {
        val id = idSelector(updatedItem)
        val existing = index[id] ?: return false
        existing.value = updatedItem
        return true
    }

    /**
     * O(1) removal when a conversation is deleted or archived.
     */
    @Synchronized
    fun remove(conversationId: String): Boolean {
        val node = index.remove(conversationId) ?: return false
        unlink(node)
        return true
    }

    @Synchronized
    fun size(): Int = index.size

    @Synchronized
    fun snapshot(): List<T> {
        if (index.isEmpty()) return emptyList()
        val out = ArrayList<T>(index.size)
        var cur = head
        while (cur != null) {
            out.add(cur.value)
            cur = cur.next
        }
        return out
    }

    private fun moveToHead(node: Node<T>) {
        if (node === head) return
        unlink(node)
        prependHead(node)
    }

    private fun prependHead(node: Node<T>) {
        node.prev = null
        node.next = head
        head?.prev = node
        head = node
        if (tail == null) {
            tail = node
        }
    }

    private fun appendTail(node: Node<T>) {
        node.next = null
        node.prev = tail
        tail?.next = node
        tail = node
        if (head == null) {
            head = node
        }
    }

    private fun unlink(node: Node<T>) {
        val p = node.prev
        val n = node.next
        if (p != null) p.next = n else head = n
        if (n != null) n.prev = p else tail = p
        node.prev = null
        node.next = null
    }
}

/**
 * Deque-backed Sliding Window buffer for lag-free chat scrolling.
 * Holds a bounded window (e.g., 40 initial + up to 160 retained) so Compose LazyColumn
 * renders only active messages and prepends older history pages without jumping.
 */
class SlidingWindowMessageDeque<T : Any>(
    private val maxRetained: Int = 160,
    private val idSelector: (T) -> String
) {
    private val deque = ArrayDeque<T>(maxRetained.coerceAtMost(256))
    private val seenIds = HashSet<String>(maxRetained.coerceAtMost(256))

    /**
     * Replaces or appends the newest live window (ordered oldest -> newest).
     */
    @Synchronized
    fun appendOrUpdateLatestWindow(latestChronological: List<T>) {
        if (latestChronological.isEmpty()) return
        val incomingById = HashMap<String, T>(latestChronological.size)
        for (item in latestChronological) {
            incomingById[idSelector(item)] = item
        }
        for (i in 0 until deque.size) {
            val id = idSelector(deque[i])
            val refreshed = incomingById.remove(id)
            if (refreshed != null) {
                deque[i] = refreshed
            }
        }
        for (item in latestChronological) {
            val id = idSelector(item)
            if (id in incomingById && seenIds.add(id)) {
                deque.addLast(item)
            }
        }
        while (deque.size > maxRetained) {
            val evicted = deque.removeFirst()
            seenIds.remove(idSelector(evicted))
        }
    }

    /**
     * Prepends an older page fetched via cursor pagination (oldest -> newest order).
     * Returns the exact number of newly inserted items so LazyColumn can restore scroll anchor.
     */
    @Synchronized
    fun prependOlderPage(olderChronological: List<T>): Int {
        var addedCount = 0
        for (i in olderChronological.lastIndex downTo 0) {
            val item = olderChronological[i]
            val id = idSelector(item)
            if (seenIds.add(id)) {
                deque.addFirst(item)
                addedCount++
            }
        }
        while (deque.size > maxRetained) {
            val evicted = deque.removeLast()
            seenIds.remove(idSelector(evicted))
        }
        return addedCount
    }

    @Synchronized
    fun oldestCursorItem(): T? = deque.firstOrNull()

    @Synchronized
    fun newestItem(): T? = deque.lastOrNull()

    @Synchronized
    fun size(): Int = deque.size

    @Synchronized
    fun snapshot(): List<T> = deque.toList()

    @Synchronized
    fun clear() {
        deque.clear()
        seenIds.clear()
    }
}

/**
 * Thread-safe O(1) FIFO queue with O(1) deduplication for offline outbox buffering.
 */
class FifoOutboxQueue<T : Any>(
    private val idSelector: (T) -> String
) {
    private val queue = ArrayDeque<T>()
    private val ids = HashSet<String>()

    @Synchronized
    fun enqueue(item: T): Boolean {
        val id = idSelector(item)
        if (!ids.add(id)) return false
        queue.addLast(item)
        return true
    }

    @Synchronized
    fun peek(): T? = queue.firstOrNull()

    @Synchronized
    fun dequeue(): T? {
        val head = queue.removeFirstOrNull() ?: return null
        ids.remove(idSelector(head))
        return head
    }

    @Synchronized
    fun removeById(id: String): Boolean {
        if (!ids.remove(id)) return false
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            if (idSelector(iterator.next()) == id) {
                iterator.remove()
                return true
            }
        }
        return false
    }

    @Synchronized
    fun restoreAll(itemsInOrder: List<T>) {
        queue.clear()
        ids.clear()
        for (item in itemsInOrder) {
            val id = idSelector(item)
            if (ids.add(id)) {
                queue.addLast(item)
            }
        }
    }

    @Synchronized
    fun snapshot(): List<T> = queue.toList()

    @Synchronized
    fun size(): Int = queue.size

    @Synchronized
    fun isEmpty(): Boolean = queue.isEmpty()
}

@Immutable
data class AdminDashboardMetrics(
    val totalUsers: Int = 0,
    val onlineUsers: Int = 0,
    val suspendedUsers: Int = 0,
    val verifiedUsers: Int = 0,
    val hiddenUsers: Int = 0,
    val adminUsers: Int = 0
)

enum class AdminUserFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    SUSPENDED("Suspended"),
    VERIFIED("Verified"),
    ADMINS("Admins"),
    HIDDEN("Hidden")
}

object ConversationSearchDsa {

    /**
     * Single-pass O(N) conversation search ranking prefix name matches ahead of
     * substring name or message preview matches, with zero-allocation fast path when blank.
     */
    fun filterAndRankConversations(
        items: List<ConversationListItemUi>,
        query: String
    ): List<ConversationListItemUi> {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty() || items.isEmpty()) return items
        val prefixHits = ArrayList<ConversationListItemUi>(items.size.coerceAtMost(24))
        val substringHits = ArrayList<ConversationListItemUi>(items.size.coerceAtMost(32))
        for (item in items) {
            val nameLower = item.peerName.lowercase(Locale.ROOT)
            if (nameLower.startsWith(needle)) {
                prefixHits.add(item)
            } else if (nameLower.contains(needle) ||
                item.lastMessagePreview.lowercase(Locale.ROOT).contains(needle)
            ) {
                substringHits.add(item)
            }
        }
        if (substringHits.isEmpty()) return prefixHits
        val combined = ArrayList<ConversationListItemUi>(prefixHits.size + substringHits.size)
        combined.addAll(prefixHits)
        combined.addAll(substringHits)
        return combined
    }

    /**
     * Single-pass O(N) group search ranking prefix group-name matches ahead of
     * substring group-name or preview matches.
     */
    fun filterAndRankGroups(
        items: List<GroupListItemUi>,
        query: String
    ): List<GroupListItemUi> {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty() || items.isEmpty()) return items
        val prefixHits = ArrayList<GroupListItemUi>(items.size.coerceAtMost(16))
        val substringHits = ArrayList<GroupListItemUi>(items.size.coerceAtMost(24))
        for (item in items) {
            val nameLower = item.group.name.lowercase(Locale.ROOT)
            if (nameLower.startsWith(needle)) {
                prefixHits.add(item)
            } else if (nameLower.contains(needle) ||
                item.lastMessagePreview.lowercase(Locale.ROOT).contains(needle)
            ) {
                substringHits.add(item)
            }
        }
        if (substringHits.isEmpty()) return prefixHits
        val combined = ArrayList<GroupListItemUi>(prefixHits.size + substringHits.size)
        combined.addAll(prefixHits)
        combined.addAll(substringHits)
        return combined
    }
}

object FeedMessageSearchDsa {
    fun filterFeedMessages(
        items: List<FeedMessage>,
        query: String
    ): List<FeedMessage> {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty() || items.isEmpty()) return items
        val results = ArrayList<FeedMessage>(items.size.coerceAtMost(64))
        for (item in items) {
            if (item.text.lowercase(Locale.ROOT).contains(needle) ||
                item.senderName.lowercase(Locale.ROOT).contains(needle)
            ) {
                results.add(item)
            }
        }
        return results
    }
}

object UserDirectoryDsa {

    /**
     * Single-pass O(N) aggregation of admin tracking KPIs over the directory snapshot.
     */
    fun computeMetricsSinglePass(
        users: List<DirectoryUser>,
        adminUids: Set<String>
    ): AdminDashboardMetrics {
        var online = 0
        var suspended = 0
        var verified = 0
        var hidden = 0
        var admins = 0
        for (user in users) {
            if (user.presenceEnum == PresenceStatus.ONLINE) online++
            if (user.accountStatusEnum == AccountStatus.SUSPENDED) suspended++
            if (user.verifiedBadge) verified++
            if (!user.discoverable) hidden++
            if (user.uid in adminUids) admins++
        }
        return AdminDashboardMetrics(
            totalUsers = users.size,
            onlineUsers = online,
            suspendedUsers = suspended,
            verifiedUsers = verified,
            hiddenUsers = hidden,
            adminUsers = admins
        )
    }

    /**
     * Single-pass O(N) filter + relevance scoring for directory/admin user search.
     * Exact UID/handle matches rank ahead of prefix matches, which rank ahead of substring matches.
     */
    fun filterAndRankUsers(
        users: List<DirectoryUser>,
        query: String,
        filter: AdminUserFilter = AdminUserFilter.ALL,
        adminUids: Set<String> = emptySet()
    ): List<DirectoryUser> {
        val needle = query.trim().lowercase(Locale.ROOT)
        val hasQuery = needle.isNotEmpty()
        val bucketExactOrPrefix = ArrayList<DirectoryUser>(users.size.coerceAtMost(32))
        val bucketSubstring = ArrayList<DirectoryUser>(users.size.coerceAtMost(64))

        for (user in users) {
            val matchesFilter = when (filter) {
                AdminUserFilter.ALL -> true
                AdminUserFilter.ONLINE -> user.presenceEnum == PresenceStatus.ONLINE
                AdminUserFilter.SUSPENDED -> user.accountStatusEnum == AccountStatus.SUSPENDED
                AdminUserFilter.VERIFIED -> user.verifiedBadge
                AdminUserFilter.ADMINS -> user.uid in adminUids
                AdminUserFilter.HIDDEN -> !user.discoverable
            }
            if (!matchesFilter) continue

            if (!hasQuery) {
                bucketExactOrPrefix.add(user)
                continue
            }

            val nameLower = user.displayName.lowercase(Locale.ROOT)
            val handleLower = user.handle.lowercase(Locale.ROOT)
            val uidLower = user.uid.lowercase(Locale.ROOT)
            val isPrefixHit = nameLower.startsWith(needle) ||
                handleLower.startsWith(needle) ||
                handleLower.removePrefix("@").startsWith(needle) ||
                uidLower.startsWith(needle)
            if (isPrefixHit) {
                bucketExactOrPrefix.add(user)
            } else {
                val isSubstringHit = nameLower.contains(needle) ||
                    handleLower.contains(needle) ||
                    uidLower.contains(needle) ||
                    user.statusMessage.lowercase(Locale.ROOT).contains(needle) ||
                    user.adminNote.lowercase(Locale.ROOT).contains(needle)
                if (isSubstringHit) {
                    bucketSubstring.add(user)
                }
            }
        }

        if (bucketSubstring.isEmpty()) return bucketExactOrPrefix
        val combined = ArrayList<DirectoryUser>(bucketExactOrPrefix.size + bucketSubstring.size)
        combined.addAll(bucketExactOrPrefix)
        combined.addAll(bucketSubstring)
        return combined
    }

    /**
     * O(log N) binary search returning the first index whose key >= [targetMillis] in an ascending
     * timestamp list, or `list.size` if all items are older.
     */
    fun <T> lowerBoundByTimestamp(
        items: List<T>,
        targetMillis: Long,
        timestampExtractor: (T) -> Long
    ): Int {
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (timestampExtractor(items[mid]) < targetMillis) {
                low = mid + 1
            } else {
                high = mid
            }
        }
        return low
    }
}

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

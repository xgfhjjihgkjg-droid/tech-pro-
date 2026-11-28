package com.example

import com.example.data.AccountStatus
import com.example.data.AdminAuditLog
import com.example.data.AdminRole
import com.example.data.AdminUserFilter
import com.example.data.BoundedLruCache
import com.example.data.Conversation
import com.example.data.ConversationListItemUi
import com.example.data.ConversationSearchDsa
import com.example.data.DirectoryUser
import com.example.data.FeedMessage
import com.example.data.FeedMessageSearchDsa
import com.example.data.GroupChat
import com.example.data.GroupListItemUi
import com.example.data.MessageCountSummary
import com.example.data.PrefixTrieIndex
import com.example.data.PresenceStatus
import com.example.data.UserDirectoryDsa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdminDsaUnitTest {

    @Test
    fun `bounded lru cache evicts least recently used entry in O(1)`() {
        val cache = BoundedLruCache<String, Int>(maxEntries = 3)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("c", 3)
        // Touch "a" so "b" becomes least recently used
        assertEquals(1, cache.get("a"))
        cache.put("d", 4)

        assertEquals(3, cache.size())
        assertNull(cache.get("b"))
        assertEquals(1, cache.get("a"))
        assertEquals(3, cache.get("c"))
        assertEquals(4, cache.get("d"))
    }

    @Test
    fun `user directory dsa computes single pass metrics, ranked search, and lower bound`() {
        val users = listOf(
            DirectoryUser(
                uid = "u1",
                displayName = "Super Admin",
                handle = "@super_admin",
                presence = PresenceStatus.ONLINE.name,
                discoverable = true,
                accountStatus = AccountStatus.ACTIVE.name,
                verifiedBadge = true,
                signInCount = 5L
            ),
            DirectoryUser(
                uid = "u2",
                displayName = "Bob Marley",
                handle = "@bob_m",
                presence = PresenceStatus.OFFLINE.name,
                discoverable = false,
                accountStatus = AccountStatus.SUSPENDED.name,
                verifiedBadge = false,
                adminNote = "Flagged spam"
            ),
            DirectoryUser(
                uid = "u3",
                displayName = "Riya Sen",
                handle = "@riya_adm",
                presence = PresenceStatus.ONLINE.name,
                discoverable = true,
                accountStatus = AccountStatus.ACTIVE.name,
                verifiedBadge = true
            ),
            DirectoryUser(
                uid = "u4",
                displayName = "Admirable Dev",
                handle = "@dev_adm",
                presence = PresenceStatus.AWAY.name,
                discoverable = true,
                accountStatus = AccountStatus.ACTIVE.name,
                verifiedBadge = false
            )
        )
        val adminSet = setOf("u1")
        val metrics = UserDirectoryDsa.computeMetricsSinglePass(users, adminSet)
        assertEquals(4, metrics.totalUsers)
        assertEquals(2, metrics.onlineUsers)
        assertEquals(1, metrics.suspendedUsers)
        assertEquals(2, metrics.verifiedUsers)
        assertEquals(1, metrics.hiddenUsers)
        assertEquals(1, metrics.adminUsers)

        val suspendedOnly = UserDirectoryDsa.filterAndRankUsers(users, "", AdminUserFilter.SUSPENDED, adminSet)
        assertEquals(listOf("u2"), suspendedOnly.map { it.uid })

        // Prefix hit ("Admirable Dev") ranks ahead of substring hit ("Super Admin" / "@riya_adm")
        val ranked = UserDirectoryDsa.filterAndRankUsers(users, "adm", AdminUserFilter.ALL, adminSet)
        assertEquals("u4", ranked.first().uid)
        assertEquals(setOf("u1", "u3", "u4"), ranked.map { it.uid }.toSet())

        val timestamps = listOf(100L, 250L, 500L, 900L, 1200L)
        assertEquals(2, UserDirectoryDsa.lowerBoundByTimestamp(timestamps, 400L) { it })
        assertEquals(2, UserDirectoryDsa.lowerBoundByTimestamp(timestamps, 500L) { it })
        assertEquals(5, UserDirectoryDsa.lowerBoundByTimestamp(timestamps, 1500L) { it })
    }

    @Test
    fun `prefix trie and conversation search dsa rank prefix matches ahead of substrings`() {
        val trie = PrefixTrieIndex<String>()
        trie.insert("Alice Carter", "u1")
        trie.insert("Alina Brooks", "u2")
        trie.insert("Bob Builder", "u3")

        assertEquals(listOf("u1", "u2"), trie.searchPrefix("al"))
        assertEquals(emptyList<String>(), trie.searchPrefix("zz"))

        val convItems = listOf(
            ConversationListItemUi(
                conversation = Conversation(id = "c1"),
                peerId = "p1",
                peerName = "Team Design",
                peerPhotoUrl = null,
                peerPresence = PresenceStatus.ONLINE,
                peerStatusMessage = "",
                peerPublicKey = "",
                lastMessagePreview = "Hello Alex",
                isLastMessageEncrypted = true
            ),
            ConversationListItemUi(
                conversation = Conversation(id = "c2"),
                peerId = "p2",
                peerName = "Alex Morgan",
                peerPhotoUrl = null,
                peerPresence = PresenceStatus.ONLINE,
                peerStatusMessage = "",
                peerPublicKey = "",
                lastMessagePreview = "See you soon",
                isLastMessageEncrypted = true
            )
        )
        val convRanked = ConversationSearchDsa.filterAndRankConversations(convItems, "alex")
        assertEquals(listOf("c2", "c1"), convRanked.map { it.conversation.id })

        val groups = listOf(
            GroupListItemUi(GroupChat(id = "g1", name = "Weekend Trip"), 4, "Bring snacks for dev"),
            GroupListItemUi(GroupChat(id = "g2", name = "DevOps Sync"), 8, "Standup at 10")
        )
        val groupRanked = ConversationSearchDsa.filterAndRankGroups(groups, "dev")
        assertEquals(listOf("g2", "g1"), groupRanked.map { it.group.id })
    }

    @Test
    fun `admin role and audit log models preserve defaults and account status parsing`() {
        assertEquals(AccountStatus.ACTIVE, AccountStatus.fromRaw(null))
        assertEquals(AccountStatus.ACTIVE, AccountStatus.fromRaw("UNKNOWN"))
        assertEquals(AccountStatus.SUSPENDED, AccountStatus.fromRaw("SUSPENDED"))

        val role = AdminRole(uid = "admin_1", email = "xgfhjjihgkjg@gmail.com", role = "SUPER_ADMIN")
        assertEquals("SUPER_ADMIN", role.role)
        val log = AdminAuditLog(id = "log_1", action = "SUSPEND_USER", targetUid = "u2")
        assertEquals("SUSPEND_USER", log.action)
    }

    @Test
    fun `feed message search dsa and message count summary filter and aggregate accurately`() {
        val feed = listOf(
            FeedMessage(id = "m1", senderId = "u1", senderName = "Alice", text = "Welcome to ToKer"),
            FeedMessage(id = "m2", senderId = "u2", senderName = "Bob", text = "Deploying Firestore update"),
            FeedMessage(id = "m3", senderId = "u3", senderName = "Charlie", text = "Hello Alice!")
        )
        assertEquals(3, FeedMessageSearchDsa.filterFeedMessages(feed, "   ").size)
        assertEquals(listOf("m1", "m3"), FeedMessageSearchDsa.filterFeedMessages(feed, "alice").map { it.id })
        assertEquals(listOf("m2"), FeedMessageSearchDsa.filterFeedMessages(feed, "firestore").map { it.id })

        val stats = MessageCountSummary(totalCount = 14, unreadCount = 3)
        val conv = ConversationListItemUi(
            conversation = Conversation(id = "c_1"),
            peerId = "u2",
            peerName = "Bob",
            peerPhotoUrl = null,
            peerPresence = PresenceStatus.ONLINE,
            peerStatusMessage = "",
            peerPublicKey = "",
            lastMessagePreview = "Hey",
            isLastMessageEncrypted = true,
            messageCount = stats.totalCount,
            unreadCount = stats.unreadCount
        )
        val grp = GroupListItemUi(
            group = GroupChat(id = "g_1", name = "Core"),
            memberCount = 5,
            lastMessagePreview = "Ready",
            messageCount = 6,
            unreadCount = 1
        )
        assertEquals(20, conv.messageCount + grp.messageCount)
        assertEquals(4, conv.unreadCount + grp.unreadCount)
    }
}

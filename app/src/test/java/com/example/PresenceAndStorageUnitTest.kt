package com.example

import com.example.data.Conversation
import com.example.data.ConversationListItemUi
import com.example.data.ConversationSearchDsa
import com.example.data.PresenceStatus
import com.example.data.PrivacyAudience
import com.example.ui.components.resolveEffectivePresence
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Test

class PresenceAndStorageUnitTest {

    @Test
    fun `fresh online presence stays online within heartbeat window`() {
        val nowMillis = 1_700_000_200_000L
        val recentSeen = Timestamp(Date(nowMillis - 30_000L))

        val resolved = resolveEffectivePresence(
            presence = PresenceStatus.ONLINE,
            lastSeenAt = recentSeen,
            visibility = PrivacyAudience.EVERYONE,
            isSavedContact = false,
            nowMillis = nowMillis
        )

        assertEquals(PresenceStatus.ONLINE, resolved)
    }

    @Test
    fun `stale online presence expires to offline after threshold`() {
        val nowMillis = 1_700_000_500_000L
        val staleSeen = Timestamp(Date(nowMillis - 240_000L))

        val resolved = resolveEffectivePresence(
            presence = PresenceStatus.ONLINE,
            lastSeenAt = staleSeen,
            visibility = PrivacyAudience.EVERYONE,
            isSavedContact = true,
            nowMillis = nowMillis
        )

        assertEquals(PresenceStatus.OFFLINE, resolved)
    }

    @Test
    fun `away and busy statuses are preserved when visible`() {
        val nowMillis = 1_700_000_500_000L
        val oldSeen = Timestamp(Date(nowMillis - 600_000L))

        assertEquals(
            PresenceStatus.AWAY,
            resolveEffectivePresence(
                presence = PresenceStatus.AWAY,
                lastSeenAt = oldSeen,
                visibility = PrivacyAudience.EVERYONE,
                isSavedContact = false,
                nowMillis = nowMillis
            )
        )
        assertEquals(
            PresenceStatus.BUSY,
            resolveEffectivePresence(
                presence = PresenceStatus.BUSY,
                lastSeenAt = oldSeen,
                visibility = PrivacyAudience.CONTACTS,
                isSavedContact = true,
                nowMillis = nowMillis
            )
        )
    }

    @Test
    fun `presence respects privacy audience visibility`() {
        val nowMillis = 1_700_000_200_000L
        val recentSeen = Timestamp(Date(nowMillis - 10_000L))

        assertEquals(
            PresenceStatus.OFFLINE,
            resolveEffectivePresence(
                presence = PresenceStatus.ONLINE,
                lastSeenAt = recentSeen,
                visibility = PrivacyAudience.NOBODY,
                isSavedContact = true,
                nowMillis = nowMillis
            )
        )
        assertEquals(
            PresenceStatus.OFFLINE,
            resolveEffectivePresence(
                presence = PresenceStatus.ONLINE,
                lastSeenAt = recentSeen,
                visibility = PrivacyAudience.CONTACTS,
                isSavedContact = false,
                nowMillis = nowMillis
            )
        )
        assertEquals(
            PresenceStatus.ONLINE,
            resolveEffectivePresence(
                presence = PresenceStatus.ONLINE,
                lastSeenAt = recentSeen,
                visibility = PrivacyAudience.CONTACTS,
                isSavedContact = true,
                nowMillis = nowMillis
            )
        )
    }

    @Test
    fun `unread count summary tracks unread messages only across filtered chats`() {
        val items = listOf(
            ConversationListItemUi(
                conversation = Conversation(id = "c1", participantIds = listOf("me", "u1")),
                peerId = "u1",
                peerName = "Riya Sen",
                peerPhotoUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/u1.jpg",
                peerPresence = PresenceStatus.ONLINE,
                peerStatusMessage = "Hey",
                peerPublicKey = "pk1",
                lastMessagePreview = "Are we on?",
                isLastMessageEncrypted = true,
                messageCount = 42,
                unreadCount = 3
            ),
            ConversationListItemUi(
                conversation = Conversation(id = "c2", participantIds = listOf("me", "u2")),
                peerId = "u2",
                peerName = "Aman",
                peerPhotoUrl = null,
                peerPresence = PresenceStatus.OFFLINE,
                peerStatusMessage = "",
                peerPublicKey = "pk2",
                lastMessagePreview = "Done",
                isLastMessageEncrypted = true,
                messageCount = 19,
                unreadCount = 0
            )
        )

        val totalUnread = items.sumOf { it.unreadCount }
        val filtered = ConversationSearchDsa.filterAndRankConversations(items, "riya")

        assertEquals(3, totalUnread)
        assertEquals(1, filtered.size)
        assertEquals(3, filtered.sumOf { it.unreadCount })
        assertEquals(PresenceStatus.ONLINE, PresenceStatus.fromRaw("ONLINE"))
        assertEquals(PresenceStatus.OFFLINE, PresenceStatus.fromRaw("unknown"))
    }
}

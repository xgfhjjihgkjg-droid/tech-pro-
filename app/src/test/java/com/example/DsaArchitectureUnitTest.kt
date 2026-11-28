package com.example

import com.example.data.ConversationLruOrderIndex
import com.example.data.DirectoryUser
import com.example.data.FifoOutboxQueue
import com.example.data.OfflineOutboxSerializer
import com.example.data.PendingOutboxMessage
import com.example.data.PrefixTrieIndex
import com.example.data.SlidingWindowMessageDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DsaArchitectureUnitTest {

    private data class ConvStub(val id: String, val preview: String)
    private data class MsgStub(val id: String, val text: String, val ts: Long)

    @Test
    fun conversationLruOrderIndex_movesActiveToHeadInO1AndRemovesCleanly() {
        val index = ConversationLruOrderIndex<ConvStub> { it.id }
        index.seed(
            listOf(
                ConvStub("c1", "first"),
                ConvStub("c2", "second"),
                ConvStub("c3", "third")
            )
        )

        // Promote c3 -> should jump to head ahead of c1, c2
        index.onConversationActivity(ConvStub("c3", "new ping"))
        assertEquals(listOf("c3", "c1", "c2"), index.snapshot().map { it.id })
        assertEquals("new ping", index.snapshot().first().preview)

        // Update c2 metadata in-place without reordering
        assertTrue(index.updateInPlace(ConvStub("c2", "read")))
        assertEquals(listOf("c3", "c1", "c2"), index.snapshot().map { it.id })
        assertEquals("read", index.snapshot().last().preview)

        // New conversation inserted at head
        index.onConversationActivity(ConvStub("c4", "brand new"))
        assertEquals(listOf("c4", "c3", "c1", "c2"), index.snapshot().map { it.id })

        // O(1) remove middle element
        assertTrue(index.remove("c1"))
        assertFalse(index.remove("missing"))
        assertEquals(listOf("c4", "c3", "c2"), index.snapshot().map { it.id })
    }

    @Test
    fun slidingWindowMessageDeque_prependsOlderPagesAndEnforcesWindowBound() {
        val buffer = SlidingWindowMessageDeque<MsgStub>(maxRetained = 5) { it.id }

        // Live tail window (newest 3 messages, oldest -> newest)
        buffer.appendOrUpdateLatestWindow(
            listOf(
                MsgStub("m3", "three", 300L),
                MsgStub("m4", "four", 400L),
                MsgStub("m5", "five", 500L)
            )
        )
        assertEquals("m3", buffer.oldestCursorItem()?.id)

        // User scrolls up -> prepend older page (m1, m2) plus overlapping m3
        val added = buffer.prependOlderPage(
            listOf(
                MsgStub("m1", "one", 100L),
                MsgStub("m2", "two", 200L),
                MsgStub("m3", "three", 300L)
            )
        )
        assertEquals(2, added)
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5"), buffer.snapshot().map { it.id })

        // New incoming message m6 evicts oldest head (m1) to stay bounded at maxRetained=5
        buffer.appendOrUpdateLatestWindow(listOf(MsgStub("m6", "six", 600L)))
        assertEquals(listOf("m2", "m3", "m4", "m5", "m6"), buffer.snapshot().map { it.id })
    }

    @Test
    fun fifoOutboxQueue_preservesStrictInsertionOrderAndSerializationRoundTrip() {
        val queue = FifoOutboxQueue<PendingOutboxMessage> { it.clientMessageId }
        val p1 = PendingOutboxMessage("cli_1", "conv1", listOf("u1", "u2"), "pk", "ct1", "iv1")
        val p2 = PendingOutboxMessage("cli_2", "conv1", listOf("u1", "u2"), "pk", "ct2", "iv2")
        val p3 = PendingOutboxMessage("cli_3", "conv2", listOf("u1", "u3"), "pk", "ct3", "iv3")

        assertTrue(queue.enqueue(p1))
        assertFalse(queue.enqueue(p1)) // deduplicated by clientMessageId
        assertTrue(queue.enqueue(p2))
        assertTrue(queue.enqueue(p3))

        val encoded = OfflineOutboxSerializer.encode(queue.snapshot())
        val decoded = OfflineOutboxSerializer.decode(encoded)
        val restored = FifoOutboxQueue<PendingOutboxMessage> { it.clientMessageId }
        restored.restoreAll(decoded)

        assertEquals("cli_1", restored.dequeue()?.clientMessageId)
        assertEquals("cli_2", restored.dequeue()?.clientMessageId)
        assertEquals("cli_3", restored.dequeue()?.clientMessageId)
        assertNull(restored.dequeue())
    }

    @Test
    fun prefixTrieIndex_supportsMultiFieldAndHandleAutocompleteInPrefixTime() {
        val trie = PrefixTrieIndex<DirectoryUser>()
        val aarav = DirectoryUser(uid = "u1", displayName = "Aarav Sharma", handle = "@aarav_dev")
        val aanya = DirectoryUser(uid = "u2", displayName = "Aanya Verma", handle = "@aanyav")
        val rohan = DirectoryUser(uid = "u3", displayName = "Rohan Das", handle = "@rohan")

        listOf(aarav, aanya, rohan).forEach {
            trie.insertSearchFields(it, it.displayName, it.handle, it.uid)
        }

        assertEquals(setOf("u1", "u2"), trie.searchPrefix("aa").map { it.uid }.toSet())
        assertEquals(listOf("u1"), trie.searchPrefix("sharma").map { it.uid })
        assertEquals(listOf("u2"), trie.searchPrefix("aanyav").map { it.uid })
        assertEquals(listOf("u3"), trie.searchPrefix("@ro").map { it.uid })
        assertTrue(trie.searchPrefix("zzz").isEmpty())
    }
}

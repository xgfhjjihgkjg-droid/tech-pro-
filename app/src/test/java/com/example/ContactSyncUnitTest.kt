package com.example

import com.example.data.ContactSyncHelper
import com.example.data.DevicePhoneContact
import com.example.data.DirectoryUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSyncUnitTest {

    @Test
    fun normalizeE164OrDigits_preservesLeadingPlusAndStripsFormatting() {
        assertEquals("+15550109999", ContactSyncHelper.normalizeE164OrDigits("+1 (555) 010-9999"))
        assertEquals("5550109999", ContactSyncHelper.normalizeE164OrDigits("(555) 010-9999"))
        assertEquals("", ContactSyncHelper.normalizeE164OrDigits("   "))
    }

    @Test
    fun isValidE164PhoneNumber_validatesInternationalFormat() {
        assertTrue(ContactSyncHelper.isValidE164PhoneNumber("+1 555-010-9999"))
        assertTrue(ContactSyncHelper.isValidE164PhoneNumber("+91 98765 43210"))
        assertFalse(ContactSyncHelper.isValidE164PhoneNumber("5550109999"))
        assertFalse(ContactSyncHelper.isValidE164PhoneNumber("+0123456789"))
        assertFalse(ContactSyncHelper.isValidE164PhoneNumber("+12345"))
    }

    @Test
    fun hashPhoneForDirectory_matchesLocalAndE164FormatsDeterministically() {
        val e164Hash = ContactSyncHelper.hashPhoneForDirectory("+1 (555) 010-9999")
        val localHash = ContactSyncHelper.hashPhoneForDirectory("555-010-9999")
        val differentHash = ContactSyncHelper.hashPhoneForDirectory("+1 555 010 8888")

        assertNotNull(e164Hash)
        assertEquals(64, e164Hash?.length)
        assertEquals(e164Hash, localHash)
        assertNotEquals(e164Hash, differentHash)
        assertNull(ContactSyncHelper.hashPhoneForDirectory("12345"))
    }

    @Test
    fun matchContactsWithDirectory_joinsMatchedAndUnmatchedAndExcludesSelf() {
        val aliceHash = ContactSyncHelper.hashPhoneForDirectory("+15550101111")!!
        val selfHash = ContactSyncHelper.hashPhoneForDirectory("+15550100000")!!
        val bobHash = ContactSyncHelper.hashPhoneForDirectory("+15550102222")!!

        val deviceContacts = listOf(
            DevicePhoneContact("Alice Mobile", "(555) 010-1111", "5550101111", aliceHash),
            DevicePhoneContact("Me", "+1 555 010 0000", "+15550100000", selfHash),
            DevicePhoneContact("Bob Friend", "+1 555 010 2222", "+15550102222", bobHash)
        )

        val directoryUsers = listOf(
            DirectoryUser(uid = "me-uid", displayName = "Me", phoneHash = selfHash),
            DirectoryUser(uid = "alice-uid", displayName = "Alice", phoneHash = aliceHash),
            DirectoryUser(uid = "charlie-uid", displayName = "Charlie", phoneHash = null)
        )

        val result = ContactSyncHelper.matchContactsWithDirectory(
            deviceContacts = deviceContacts,
            directoryUsers = directoryUsers,
            currentUserId = "me-uid"
        )

        assertEquals(3, result.totalContactsScanned)
        assertEquals(1, result.matchedUsers.size)
        assertEquals("alice-uid", result.matchedUsers.first().second.uid)
        assertEquals(2, result.unmatchedContacts.size)
        assertTrue(result.unmatchedContacts.any { it.displayName == "Bob Friend" })
    }
}

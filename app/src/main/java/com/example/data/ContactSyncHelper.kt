package com.example.data

import android.content.Context
import android.provider.ContactsContract
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DevicePhoneContact(
    val displayName: String,
    val rawPhoneNumber: String,
    val normalizedNumber: String,
    val phoneHash: String
)

data class SyncedContactsResult(
    val matchedUsers: List<Pair<DevicePhoneContact, DirectoryUser>>,
    val unmatchedContacts: List<DevicePhoneContact>,
    val totalContactsScanned: Int
)

object ContactSyncHelper {

    fun normalizeE164OrDigits(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasPlus = trimmed.startsWith("+")
        val digitsOnly = buildString(trimmed.length) {
            for (ch in trimmed) {
                if (ch.isDigit()) append(ch)
            }
        }
        if (digitsOnly.isEmpty()) return ""
        return if (hasPlus) "+$digitsOnly" else digitsOnly
    }

    fun isValidE164PhoneNumber(raw: String): Boolean {
        val normalized = normalizeE164OrDigits(raw)
        return normalized.matches(Regex("^\\+[1-9]\\d{6,14}$"))
    }

    /**
     * Produces a deterministic, privacy-preserving SHA-256 hash using the canonical
     * trailing 10 digits (or all digits for shorter international numbers) so local and
     * E.164 formats of the same phone number match without storing raw phone numbers in
     * the public Firestore directory.
     */
    fun hashPhoneForDirectory(raw: String): String? {
        val digits = buildString(raw.length) {
            for (ch in raw) {
                if (ch.isDigit()) append(ch)
            }
        }
        if (digits.length < 7) return null
        val canonicalKey = if (digits.length >= 10) digits.takeLast(10) else digits
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("toker_ph_v1:$canonicalKey".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    suspend fun readDevicePhoneContacts(context: Context): List<DevicePhoneContact> =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val seenHashes = HashSet<String>()
            val result = ArrayList<DevicePhoneContact>()

            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameCol >= 0 && numCol >= 0) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)?.trim().orEmpty()
                        val rawNum = cursor.getString(numCol)?.trim().orEmpty()
                        if (rawNum.isBlank()) continue
                        val normalized = normalizeE164OrDigits(rawNum)
                        val hash = hashPhoneForDirectory(rawNum) ?: continue
                        if (seenHashes.add(hash)) {
                            result.add(
                                DevicePhoneContact(
                                    displayName = name.ifBlank { rawNum },
                                    rawPhoneNumber = rawNum,
                                    normalizedNumber = normalized,
                                    phoneHash = hash
                                )
                            )
                        }
                    }
                }
            }
            result
        }

    /**
     * O(N + M) hash-join between scanned device contacts and discoverable ToKer directory users.
     */
    fun matchContactsWithDirectory(
        deviceContacts: List<DevicePhoneContact>,
        directoryUsers: List<DirectoryUser>,
        currentUserId: String
    ): SyncedContactsResult {
        val dirByPhoneHash = HashMap<String, DirectoryUser>(directoryUsers.size * 2)
        for (user in directoryUsers) {
            if (user.uid != currentUserId && !user.phoneHash.isNullOrBlank()) {
                dirByPhoneHash[user.phoneHash] = user
            }
        }
        val matched = ArrayList<Pair<DevicePhoneContact, DirectoryUser>>()
        val unmatched = ArrayList<DevicePhoneContact>()
        val matchedUids = HashSet<String>()

        for (contact in deviceContacts) {
            val peer = dirByPhoneHash[contact.phoneHash]
            if (peer != null && matchedUids.add(peer.uid)) {
                matched.add(contact to peer)
            } else if (peer == null) {
                unmatched.add(contact)
            }
        }
        return SyncedContactsResult(
            matchedUsers = matched,
            unmatchedContacts = unmatched,
            totalContactsScanned = deviceContacts.size
        )
    }
}

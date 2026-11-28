package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.BiometricAuthHelper
import com.example.data.ContactSyncHelper
import com.example.data.ConversationListItemUi
import com.example.data.DevicePhoneContact
import com.example.data.DirectoryUser
import com.example.data.GroupListItemUi
import com.example.data.LocalAppStrings
import com.example.data.PrivacyAudience
import com.example.data.PrivateAccount
import com.example.data.ScheduledMessageItem
import com.example.data.ScheduledMessageStatus
import com.example.data.SecuritySettings
import com.example.data.SyncedContactsResult
import com.example.data.findActivity
import com.example.data.sendPhoneOtp
import com.example.data.verifyPhoneOtpCode
import com.example.ui.components.UserAvatarWithPresence
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddContactSheet(
    myUid: String,
    myHandle: String,
    myPhoneNumber: String?,
    savedContactIds: List<String>,
    directoryUsers: List<DirectoryUser>,
    onBindPhoneNumber: (String) -> Unit,
    onSyncDeviceContacts: (List<DevicePhoneContact>, (SyncedContactsResult) -> Unit) -> Unit,
    onSearchAndAdd: (String) -> Unit,
    onToggleSaved: (String) -> Unit,
    onStartChat: (DirectoryUser) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    var query by remember { mutableStateOf("") }
    var myPhoneDraft by remember(myPhoneNumber) { mutableStateOf(myPhoneNumber.orEmpty()) }
    var otpVerificationId by remember { mutableStateOf<String?>(null) }
    var otpInput by remember { mutableStateOf("") }
    var phoneActionLoading by remember { mutableStateOf(false) }
    var phoneStatusMessage by remember { mutableStateOf<String?>(null) }
    var phoneErrorMessage by remember { mutableStateOf<String?>(null) }

    var isSyncingContacts by remember { mutableStateOf(false) }
    var syncPermissionDenied by remember { mutableStateOf(false) }
    var syncedResult by remember { mutableStateOf<SyncedContactsResult?>(null) }

    val savedContactSet = remember(savedContactIds) { savedContactIds.toHashSet() }
    val savedUsers = remember(directoryUsers, savedContactSet, myUid) {
        directoryUsers.filter { it.uid != myUid && it.uid in savedContactSet }
    }

    fun runDeviceContactSync() {
        isSyncingContacts = true
        syncPermissionDenied = false
        scope.launch {
            val deviceContacts = runCatching {
                ContactSyncHelper.readDevicePhoneContacts(context)
            }.getOrDefault(emptyList())
            onSyncDeviceContacts(deviceContacts) { result ->
                syncedResult = result
                isSyncingContacts = false
            }
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runDeviceContactSync()
        } else {
            syncPermissionDenied = true
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(strings.tabContacts, style = MaterialTheme.typography.titleLarge)
            }

            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.handleLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(myHandle.ifBlank { "@toker_user" }, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "UID: $myUid",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("ToKer", "$myHandle ($myUid)"))
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = strings.copyLabel)
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.my_phone_number_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedTextField(
                        value = myPhoneDraft,
                        onValueChange = { if (it.length <= 24) myPhoneDraft = it },
                        placeholder = { Text(stringResource(R.string.phone_number_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("my_phone_bind_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                phoneErrorMessage = null
                                phoneStatusMessage = null
                                onBindPhoneNumber(myPhoneDraft)
                            },
                            enabled = myPhoneDraft.isNotBlank() && !phoneActionLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("my_phone_bind_save_button")
                        ) {
                            Text("Save Number")
                        }

                        Button(
                            onClick = {
                                val activity = context.findActivity()
                                if (activity == null) {
                                    phoneErrorMessage = "Host activity unavailable for SMS OTP."
                                    return@Button
                                }
                                phoneErrorMessage = null
                                phoneStatusMessage = null
                                phoneActionLoading = true
                                sendPhoneOtp(
                                    activity = activity,
                                    rawPhoneNumber = myPhoneDraft,
                                    resendToken = null,
                                    linkToCurrentUser = true,
                                    onCodeSent = { verId, _ ->
                                        phoneActionLoading = false
                                        otpVerificationId = verId
                                        phoneStatusMessage = "SMS OTP sent to $myPhoneDraft"
                                    },
                                    onAutoVerified = {
                                        phoneActionLoading = false
                                        otpVerificationId = null
                                        onBindPhoneNumber(myPhoneDraft)
                                        phoneStatusMessage = "Phone number verified & linked"
                                    },
                                    onError = { msg ->
                                        phoneActionLoading = false
                                        phoneErrorMessage = msg
                                    },
                                    scope = scope
                                )
                            },
                            enabled = myPhoneDraft.isNotBlank() && !phoneActionLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("my_phone_verify_otp_button")
                        ) {
                            if (phoneActionLoading && otpVerificationId == null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify SMS")
                            }
                        }
                    }

                    if (otpVerificationId != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = otpInput,
                                onValueChange = { next ->
                                    val digits = next.filter { it.isDigit() }
                                    if (digits.length <= 8) otpInput = digits
                                },
                                label = { Text(stringResource(R.string.otp_code_hint)) },
                                leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("my_phone_otp_code_input")
                            )
                            Button(
                                onClick = {
                                    val verId = otpVerificationId ?: return@Button
                                    phoneErrorMessage = null
                                    phoneActionLoading = true
                                    verifyPhoneOtpCode(
                                        verificationId = verId,
                                        smsCode = otpInput,
                                        linkToCurrentUser = true,
                                        onSuccess = {
                                            phoneActionLoading = false
                                            otpVerificationId = null
                                            otpInput = ""
                                            onBindPhoneNumber(myPhoneDraft)
                                            phoneStatusMessage = "Phone verified & synced"
                                        },
                                        onError = { msg ->
                                            phoneActionLoading = false
                                            phoneErrorMessage = msg
                                        },
                                        scope = scope
                                    )
                                },
                                enabled = !phoneActionLoading && otpInput.length >= 4,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("my_phone_otp_confirm_button")
                            ) {
                                Text("Confirm")
                            }
                        }
                    }

                    if (!phoneStatusMessage.isNullOrBlank()) {
                        Text(
                            text = phoneStatusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!phoneErrorMessage.isNullOrBlank()) {
                        val hintSuffix = if (phoneErrorMessage!!.contains("disabled", ignoreCase = true) ||
                            phoneErrorMessage!!.contains("Integrity", ignoreCase = true)
                        ) {
                            " Tap \"Save Number\" above to bind your number for Contact Sync right away."
                        } else {
                            ""
                        }
                        Text(
                            text = "${phoneErrorMessage!!}$hintSuffix",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Contacts, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.sync_contacts_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = stringResource(R.string.sync_contacts_permission_rationale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            val hasPermission = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPermission) {
                                runDeviceContactSync()
                            } else {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        },
                        enabled = !isSyncingContacts,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sync_device_contacts_button")
                    ) {
                        if (isSyncingContacts) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing contacts…")
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.sync_contacts_cta))
                        }
                    }

                    if (syncPermissionDenied) {
                        Text(
                            text = "Contacts permission was denied. Enable Contacts permission in Android Settings to sync your phone book.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    syncedResult?.let { result ->
                        Text(
                            text = "Scanned ${result.totalContactsScanned} device numbers • ${result.matchedUsers.size} found on ToKer",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        result.matchedUsers.forEach { (deviceContact, peer) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UserAvatarWithPresence(
                                        name = peer.displayName,
                                        photoUrl = peer.photoUrl,
                                        avatarBase64 = peer.avatarBase64,
                                        presence = peer.presenceEnum,
                                        size = 36.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(deviceContact.displayName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "${peer.displayName} • ${deviceContact.normalizedNumber}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            onDismiss()
                                            onStartChat(peer)
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("synced_contact_chat_${peer.uid}")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Chat")
                                    }
                                }
                            }
                        }

                        if (result.unmatchedContacts.isNotEmpty()) {
                            Text(
                                text = "Invite to ToKer (${result.unmatchedContacts.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            result.unmatchedContacts.take(15).forEach { deviceContact ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(deviceContact.displayName, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            text = deviceContact.rawPhoneNumber,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val shareText = "Join me on ToKer for end-to-end encrypted chats & calls! Add my handle ${myHandle.ifBlank { myUid }}."
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, shareText)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Invite ${deviceContact.displayName}"))
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Invite")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { if (it.length <= 64) query = it },
                label = { Text("${strings.handleLabel} / Phone / UID") },
                placeholder = { Text("@alex or +15550109999") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_contact_query_input")
            )

            Button(
                onClick = {
                    if (query.isNotBlank()) {
                        onSearchAndAdd(query)
                        query = ""
                    }
                },
                enabled = query.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("add_contact_submit_button")
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.addLabel)
            }

            if (savedUsers.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                Text(
                    text = "${strings.tabContacts} (${savedUsers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                savedUsers.forEach { user ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onDismiss()
                                onStartChat(user)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatarWithPresence(
                                name = user.displayName,
                                photoUrl = user.photoUrl,
                                avatarBase64 = user.avatarBase64,
                                presence = user.presenceEnum,
                                size = 40.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(user.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(user.handle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onToggleSaved(user.uid) }) {
                                Icon(Icons.Default.Star, contentDescription = strings.removeLabel, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleMessageSheet(
    scheduledItems: List<ScheduledMessageItem>,
    targetTitle: String?,
    initialMessage: String = "",
    onSchedule: ((text: String, scheduledAtMillis: Long) -> Unit)?,
    onSendNow: (ScheduledMessageItem) -> Unit,
    onReschedule: (id: String, newMillis: Long) -> Unit,
    onCancel: (id: String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var messageDraft by remember(initialMessage) { mutableStateOf(initialMessage) }
    var selectedTimestamp by remember {
        mutableLongStateOf(System.currentTimeMillis() + 60_000L * 5L)
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d • HH:mm:ss", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.ScheduleSend, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(strings.scheduleLabel, style = MaterialTheme.typography.titleLarge)
                    if (targetTitle != null) {
                        Text(
                            text = targetTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (onSchedule != null) {
                OutlinedTextField(
                    value = messageDraft,
                    onValueChange = { if (it.length <= 2000) messageDraft = it },
                    label = { Text(strings.messageInputHint) },
                    placeholder = { Text(strings.messageInputHint) },
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_message_text_input")
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "+1m" to 60_000L,
                        "+5m" to 300_000L,
                        "+30m" to 1_800_000L,
                        "+1h" to 3_600_000L
                    ).forEach { (label, offset) ->
                        FilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() + offset },
                            label = { Text(label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("schedule_pick_date_button")
                    ) {
                        Text(dateFmt.format(Date(selectedTimestamp)).substringBefore("•").trim())
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("schedule_pick_time_button")
                    ) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(dateFmt.format(Date(selectedTimestamp)).substringAfter("•").trim())
                    }
                }

                Button(
                    onClick = {
                        val targetTs = selectedTimestamp.coerceAtLeast(System.currentTimeMillis() + 5_000L)
                        onSchedule(messageDraft.trim(), targetTs)
                        messageDraft = ""
                    },
                    enabled = messageDraft.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("confirm_schedule_message_button")
                ) {
                    Icon(Icons.Default.ScheduleSend, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.scheduleLabel)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Text(
                text = "${strings.scheduleLabel} (${scheduledItems.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (scheduledItems.isEmpty()) {
                Text(
                    text = strings.disappearingMessagesOff,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                scheduledItems.forEach { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${item.targetTitle} • ${item.statusEnum.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when (item.statusEnum) {
                                        ScheduledMessageStatus.PENDING -> MaterialTheme.colorScheme.primary
                                        ScheduledMessageStatus.SENT -> MaterialTheme.colorScheme.secondary
                                        ScheduledMessageStatus.FAILED -> MaterialTheme.colorScheme.error
                                        ScheduledMessageStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Text(
                                    text = dateFmt.format(Date(item.scheduledAtMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!item.errorMessage.isNullOrBlank()) {
                                Text(
                                    text = item.errorMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (item.statusEnum == ScheduledMessageStatus.PENDING ||
                                    item.statusEnum == ScheduledMessageStatus.FAILED
                                ) {
                                    TextButton(onClick = { onSendNow(item) }) {
                                        Text(strings.sendButtonLabel)
                                    }
                                    TextButton(
                                        onClick = { onReschedule(item.id, System.currentTimeMillis() + 60_000L) }
                                    ) {
                                        Text("+1m")
                                    }
                                }
                                TextButton(onClick = { onCancel(item.id) }) {
                                    Text(strings.removeLabel, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedTimestamp)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedUtcMillis = datePickerState.selectedDateMillis
                        if (pickedUtcMillis != null) {
                            val utcCal = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = pickedUtcMillis
                            }
                            val localCal = Calendar.getInstance().apply {
                                timeInMillis = selectedTimestamp
                                set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                                set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                                set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                            }
                            selectedTimestamp = localCal.timeInMillis
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(strings.confirmLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(strings.cancelLabel) }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val initialCal = remember(selectedTimestamp) {
            Calendar.getInstance().apply { timeInMillis = selectedTimestamp }
        }
        val timePickerState = rememberTimePickerState(
            initialHour = initialCal.get(Calendar.HOUR_OF_DAY),
            initialMinute = initialCal.get(Calendar.MINUTE),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(strings.scheduleLabel) },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = Calendar.getInstance().apply {
                            timeInMillis = selectedTimestamp
                            set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                            set(Calendar.MINUTE, timePickerState.minute)
                            set(Calendar.SECOND, 0)
                        }
                        selectedTimestamp = updated.timeInMillis
                        showTimePicker = false
                    }
                ) {
                    Text(strings.confirmLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text(strings.cancelLabel) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardMessageSheet(
    conversations: List<ConversationListItemUi>,
    groups: List<GroupListItemUi>,
    previewLabel: String,
    onForwardToConv: (ConversationListItemUi) -> Unit,
    onForwardToGroup: (GroupListItemUi) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(strings.forwardLabel, style = MaterialTheme.typography.titleLarge)
            if (previewLabel.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = previewLabel,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            if (conversations.isEmpty() && groups.isEmpty()) {
                Text(
                    text = strings.noChatsYet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (conversations.isNotEmpty()) {
                    Text(strings.tabChats, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    conversations.forEach { conv ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onForwardToConv(conv)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatarWithPresence(
                                    name = conv.peerName,
                                    photoUrl = conv.peerPhotoUrl,
                                    avatarBase64 = conv.peerAvatarBase64,
                                    presence = conv.peerPresence,
                                    size = 38.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(conv.peerName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.forwardLabel, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                if (groups.isNotEmpty()) {
                    Text(strings.tabGroups, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    groups.forEach { group ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onForwardToGroup(group)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(group.group.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.forwardLabel, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyAndSecuritySheet(
    myProfile: DirectoryUser?,
    privateAccount: PrivateAccount?,
    securitySettings: SecuritySettings,
    hasOsNotificationPermission: Boolean,
    blockedUsers: List<DirectoryUser>,
    onSavePrivacy: (
        discoverable: Boolean,
        readReceipts: Boolean,
        lastSeenVisibility: PrivacyAudience,
        photoVisibility: PrivacyAudience,
        statusVisibility: PrivacyAudience
    ) -> Unit,
    onRequestSetPin: () -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onOpenOsNotificationSettings: () -> Unit,
    onUnblockUser: (String) -> Unit,
    isDeletingAccount: Boolean = false,
    onDeleteAccount: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val biometricSupported = remember(context) { BiometricAuthHelper.canAuthenticate(context) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    var discoverable by remember(myProfile) { mutableStateOf(myProfile?.discoverable ?: true) }
    var readReceipts by remember(privateAccount) { mutableStateOf(privateAccount?.readReceiptsEnabled ?: true) }
    var lastSeenVis by remember(myProfile) {
        mutableStateOf(myProfile?.lastSeenVisibilityEnum ?: PrivacyAudience.EVERYONE)
    }
    var photoVis by remember(myProfile) {
        mutableStateOf(myProfile?.photoVisibilityEnum ?: PrivacyAudience.EVERYONE)
    }
    var statusVis by remember(myProfile) {
        mutableStateOf(myProfile?.statusVisibilityEnum ?: PrivacyAudience.EVERYONE)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(strings.privacyBackupLabel, style = MaterialTheme.typography.titleLarge)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.lockAppLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = strings.lockAppLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = securitySettings.appLockEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable && !securitySettings.hasPinConfigured) {
                                    onRequestSetPin()
                                } else {
                                    onToggleAppLock(wantEnable)
                                }
                            },
                            modifier = Modifier.testTag("toggle_app_lock_switch")
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = strings.biometricLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = securitySettings.biometricEnabled,
                            enabled = biometricSupported,
                            onCheckedChange = onToggleBiometric,
                            modifier = Modifier.testTag("toggle_biometric_lock_switch")
                        )
                    }
                    OutlinedButton(
                        onClick = onRequestSetPin,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("configure_app_pin_button")
                    ) {
                        Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.pinCodeLabel)
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.notificationsLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = strings.notificationsLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = securitySettings.notificationsEnabled && hasOsNotificationPermission,
                            onCheckedChange = onToggleNotifications,
                            modifier = Modifier.testTag("toggle_notifications_switch")
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenOsNotificationSettings,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("request_notification_permission_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.settingsTitle)
                    }
                }
            }

            AudienceSelectorRow(
                label = strings.lastSeenLabel,
                selected = lastSeenVis,
                onSelect = { lastSeenVis = it }
            )
            AudienceSelectorRow(
                label = strings.viewProfilePhoto,
                selected = photoVis,
                onSelect = { photoVis = it }
            )
            AudienceSelectorRow(
                label = strings.tabStories,
                selected = statusVis,
                onSelect = { statusVis = it }
            )

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = strings.receiptsLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = readReceipts,
                    onCheckedChange = { readReceipts = it },
                    modifier = Modifier.testTag("privacy_read_receipts_switch")
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = strings.discoverableLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = discoverable,
                    onCheckedChange = { discoverable = it },
                    modifier = Modifier.testTag("privacy_discoverable_switch")
                )
            }

            Button(
                onClick = {
                    onSavePrivacy(discoverable, readReceipts, lastSeenVis, photoVis, statusVis)
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_privacy_controls_button")
            ) {
                Text(strings.saveLabel)
            }

            if (blockedUsers.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                Text("${strings.blockedLabel} (${blockedUsers.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                blockedUsers.forEach { user ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Text(user.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = { onUnblockUser(user.uid) }) {
                            Text(strings.unblockLabel)
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.about_privacy_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${stringResource(R.string.app_name)} v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.about_encryption_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedButton(
                onClick = { showDeleteAccountDialog = true },
                enabled = !isDeletingAccount,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("delete_account_button")
            ) {
                if (isDeletingAccount) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(R.string.delete_account_label),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.delete_account_confirm_title)) },
            text = { Text(stringResource(R.string.delete_account_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        onDeleteAccount()
                    },
                    modifier = Modifier.testTag("confirm_delete_account_button")
                ) {
                    Text(strings.deleteLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) {
                    Text(strings.cancelLabel)
                }
            }
        )
    }
}

@Composable
private fun AudienceSelectorRow(
    label: String,
    selected: PrivacyAudience,
    onSelect: (PrivacyAudience) -> Unit
) {
    val strings = LocalAppStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrivacyAudience.entries.forEach { audience ->
                val localized = when (audience) {
                    PrivacyAudience.EVERYONE -> strings.everyoneLabel
                    PrivacyAudience.CONTACTS -> strings.tabContacts
                    PrivacyAudience.NOBODY -> strings.nobodyLabel
                }
                FilterChip(
                    selected = selected == audience,
                    onClick = { onSelect(audience) },
                    label = { Text(localized) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataBackupSheet(
    savedContactsCount: Int,
    scheduledCount: Int,
    conversationsCount: Int,
    onExportLocalJson: () -> Unit,
    onImportLocalJson: () -> Unit,
    onCloudBackup: () -> Unit,
    onCloudRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(strings.backupLabel, style = MaterialTheme.typography.titleLarge)
            }
            Text(
                text = "${strings.tabChats}: $conversationsCount • ${strings.tabContacts}: $savedContactsCount • ${strings.scheduleLabel}: $scheduledCount",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.cloudLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = onCloudBackup,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cloud_backup_now_button")
                    ) {
                        Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.backupLabel)
                    }
                    OutlinedButton(
                        onClick = onCloudRestore,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cloud_restore_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.restoreLabel)
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.localLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = onExportLocalJson,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("export_local_backup_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.exportLabel)
                    }
                    OutlinedButton(
                        onClick = onImportLocalJson,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("import_local_backup_button")
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.importLabel)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun JoinCallLinkDialog(
    onJoinLink: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var linkInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Link, contentDescription = null) },
        title = { Text(strings.joinLabel) },
        text = {
            OutlinedTextField(
                value = linkInput,
                onValueChange = { linkInput = it },
                label = { Text(strings.linkLabel) },
                placeholder = { Text("toker://call?host=...") },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("join_call_link_input")
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onJoinLink(linkInput)
                    onDismiss()
                },
                enabled = linkInput.isNotBlank(),
                modifier = Modifier.testTag("confirm_join_call_link_button")
            ) {
                Text(strings.joinLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelLabel)
            }
        }
    )
}

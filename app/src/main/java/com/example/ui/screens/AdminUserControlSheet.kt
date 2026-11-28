package com.example.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AccountStatus
import com.example.data.DirectoryUser
import com.example.data.PrivacyAudience
import com.example.ui.components.UserAvatarWithPresence
import com.example.ui.components.formatLastSeen
import com.example.ui.components.formatRelativeTimestamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminUserControlSheet(
    user: DirectoryUser,
    isTargetAdmin: Boolean,
    isSelf: Boolean,
    onDismiss: () -> Unit,
    onToggleSuspend: (reason: String) -> Unit,
    onToggleVerified: () -> Unit,
    onToggleDiscoverable: () -> Unit,
    onForceOffline: () -> Unit,
    onSaveNote: (String) -> Unit,
    onToggleAdminRole: () -> Unit,
    onDeleteUser: () -> Unit
) {
    var noteDraft by remember(user.uid, user.adminNote) { mutableStateOf(user.adminNote) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isSuspended = user.accountStatusEnum == AccountStatus.SUSPENDED

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatarWithPresence(
                    name = user.displayName,
                    photoUrl = user.photoUrl,
                    presence = user.presenceEnum,
                    size = 54.dp,
                    avatarBase64 = user.avatarBase64
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = user.handle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("UID: ${user.uid}", style = MaterialTheme.typography.labelSmall)
                    Text("Key Fingerprint: ${user.keyFingerprint}", style = MaterialTheme.typography.labelSmall)
                    Text(
                        text = "Sign-ins: ${user.signInCount.coerceAtLeast(1)} • Last login: ${formatRelativeTimestamp(user.lastLoginAt ?: user.createdAt)}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = "Presence: ${user.presence} • ${
                            formatLastSeen(
                                lastSeenAt = user.lastSeenAt,
                                presence = user.presenceEnum,
                                visibility = PrivacyAudience.EVERYONE,
                                isSavedContact = true
                            )
                        }",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            OutlinedTextField(
                value = noteDraft,
                onValueChange = { if (it.length <= 300) noteDraft = it },
                label = { Text("Admin Note / Moderation Reason") },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_note_input")
            )

            Button(
                onClick = { onSaveNote(noteDraft) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("admin_save_note_button")
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save Admin Note")
            }

            HorizontalDivider()

            AdminActionButton(
                icon = if (isSuspended) Icons.Default.CheckCircle else Icons.Default.Block,
                label = if (isSuspended) "Reactivate Account" else "Suspend Account",
                tag = "admin_toggle_suspend_button",
                destructive = !isSuspended,
                enabled = !isSelf,
                onClick = { onToggleSuspend(noteDraft) }
            )

            AdminActionButton(
                icon = Icons.Default.VerifiedUser,
                label = if (user.verifiedBadge) "Remove Verified Badge" else "Grant Verified Badge",
                tag = "admin_toggle_verified_button",
                destructive = false,
                enabled = true,
                onClick = onToggleVerified
            )

            AdminActionButton(
                icon = if (user.discoverable) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                label = if (user.discoverable) "Hide From Public Directory" else "Show in Public Directory",
                tag = "admin_toggle_discoverable_button",
                destructive = false,
                enabled = true,
                onClick = onToggleDiscoverable
            )

            AdminActionButton(
                icon = Icons.Default.PersonOff,
                label = "Force Presence Offline",
                tag = "admin_force_offline_button",
                destructive = false,
                enabled = true,
                onClick = onForceOffline
            )

            AdminActionButton(
                icon = Icons.Default.AdminPanelSettings,
                label = if (isTargetAdmin) "Revoke Moderator Role" else "Grant Moderator Role",
                tag = "admin_toggle_role_button",
                destructive = isTargetAdmin,
                enabled = !isSelf,
                onClick = onToggleAdminRole
            )

            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                enabled = !isSelf,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("admin_delete_user_button")
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Remove Directory Profile")
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Remove ${user.displayName}?") },
            text = { Text("This removes the user's directory profile and records an audit log entry.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteUser()
                    }
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminActionButton(
    icon: ImageVector,
    label: String,
    tag: String,
    destructive: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = if (destructive) {
            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.outlinedButtonColors()
        },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label)
    }
}

package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.PermissionSnapshot
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SignalAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    permissions: PermissionSnapshot,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onPreviewOverlay: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onRequestCallPhonePermission: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenDndPolicySettings: () -> Unit,
    onStartMediaProjection: () -> Unit,
    onStopMediaProjection: () -> Unit,
    onOpenAppInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coreGranted = listOf(
        permissions.accessibilityEnabled,
        permissions.overlayEnabled,
        permissions.micGranted
    ).count { it }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.setup_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = InkPrimary
                )
            },
            actions = {
                TelemetryPill(
                    text = "$coreGranted/3 ready",
                    accent = if (coreGranted == 3) MintEmerald else SignalAmber,
                    backgroundColor = if (coreGranted == 3) EmeraldSoft else AmberSoft,
                    modifier = Modifier.padding(end = 12.dp)
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.setup_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.AccessibilityNew,
                        title = stringResource(R.string.setup_accessibility_title),
                        description = stringResource(R.string.setup_accessibility_desc),
                        isGranted = permissions.accessibilityEnabled,
                        isOptional = false,
                        actionLabel = stringResource(R.string.setup_action_open),
                        tag = "setup_accessibility_button",
                        onAction = onOpenAccessibilitySettings
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.Layers,
                        title = stringResource(R.string.setup_overlay_title),
                        description = stringResource(R.string.setup_overlay_desc),
                        isGranted = permissions.overlayEnabled,
                        isOptional = false,
                        actionLabel = stringResource(R.string.setup_action_open),
                        tag = "setup_overlay_button",
                        onAction = onOpenOverlaySettings,
                        secondaryActionLabel = if (permissions.overlayEnabled) {
                            stringResource(R.string.setup_overlay_test)
                        } else {
                            null
                        },
                        secondaryTag = "setup_overlay_preview_button",
                        onSecondaryAction = onPreviewOverlay
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.Mic,
                        title = stringResource(R.string.setup_mic_title),
                        description = stringResource(R.string.setup_mic_desc),
                        isGranted = permissions.micGranted,
                        isOptional = false,
                        actionLabel = stringResource(R.string.setup_action_grant),
                        tag = "setup_mic_button",
                        onAction = onRequestMicPermission
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    item {
                        ChecklistCard(
                            icon = Icons.Default.Notifications,
                            title = stringResource(R.string.setup_notifications_title),
                            description = stringResource(R.string.setup_notifications_desc),
                            isGranted = permissions.notificationsGranted,
                            isOptional = true,
                            actionLabel = stringResource(R.string.setup_action_grant),
                            tag = "setup_notifications_button",
                            onAction = onRequestNotificationsPermission
                        )
                    }
                }

                item {
                    Text(
                        text = stringResource(R.string.setup_copilot_section),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.Contacts,
                        title = stringResource(R.string.setup_contacts_title),
                        description = stringResource(R.string.setup_contacts_desc),
                        isGranted = permissions.contactsGranted,
                        isOptional = true,
                        actionLabel = stringResource(R.string.setup_action_grant),
                        tag = "setup_contacts_button",
                        onAction = onRequestContactsPermission
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.Call,
                        title = stringResource(R.string.setup_call_phone_title),
                        description = stringResource(R.string.setup_call_phone_desc),
                        isGranted = permissions.callPhoneGranted,
                        isOptional = true,
                        actionLabel = stringResource(R.string.setup_action_grant),
                        tag = "setup_call_phone_button",
                        onAction = onRequestCallPhonePermission
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.MarkChatUnread,
                        title = stringResource(R.string.setup_notif_listener_title),
                        description = stringResource(R.string.setup_notif_listener_desc),
                        isGranted = permissions.notificationListenerEnabled,
                        isOptional = true,
                        actionLabel = stringResource(R.string.setup_action_open),
                        tag = "setup_notif_listener_button",
                        onAction = onOpenNotificationListenerSettings
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.BrightnessMedium,
                        title = stringResource(R.string.setup_write_settings_title),
                        description = stringResource(R.string.setup_write_settings_desc),
                        isGranted = permissions.writeSettingsGranted,
                        isOptional = true,
                        actionLabel = stringResource(R.string.setup_action_open),
                        tag = "setup_write_settings_button",
                        onAction = onOpenWriteSettings
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.Default.DoNotDisturbOn,
                        title = stringResource(R.string.setup_dnd_title),
                        description = stringResource(R.string.setup_dnd_desc),
                        isGranted = permissions.dndAccessGranted,
                        isOptional = true,
                        actionLabel = stringResource(R.string.setup_action_open),
                        tag = "setup_dnd_button",
                        onAction = onOpenDndPolicySettings
                    )
                }

                item {
                    ChecklistCard(
                        icon = Icons.AutoMirrored.Filled.ScreenShare,
                        title = stringResource(R.string.setup_projection_title),
                        description = stringResource(R.string.setup_projection_desc),
                        isGranted = permissions.mediaProjectionReady,
                        isOptional = true,
                        actionLabel = if (permissions.mediaProjectionReady) {
                            stringResource(R.string.console_stop)
                        } else {
                            stringResource(R.string.setup_action_enable_capture)
                        },
                        tag = "setup_projection_button",
                        onAction = {
                            if (permissions.mediaProjectionReady) {
                                onStopMediaProjection()
                            } else {
                                onStartMediaProjection()
                            }
                        }
                    )
                }

                item {
                    RestrictedSettingsGuideCard(onOpenAppInfo = onOpenAppInfo)
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ChecklistCard(
    icon: ImageVector,
    title: String,
    description: String,
    isGranted: Boolean,
    isOptional: Boolean,
    actionLabel: String,
    tag: String,
    onAction: () -> Unit,
    secondaryActionLabel: String? = null,
    secondaryTag: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val (pillText, pillAccent, pillBg) = when {
        isGranted -> Triple(stringResource(R.string.setup_status_enabled), MintEmerald, EmeraldSoft)
        isOptional -> Triple(stringResource(R.string.setup_status_optional), BrandBlue, BrandBlueSoft)
        else -> Triple(stringResource(R.string.setup_status_needed), SignalAmber, AmberSoft)
    }

    StudioSectionCard(
        borderColor = if (isGranted) MintEmerald.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.outlineVariant
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isGranted) EmeraldSoft else BrandBlueSoft
            ) {
                Icon(
                    imageVector = if (isGranted) Icons.Default.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isGranted) MintEmerald else BrandBlue,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryPill(text = pillText, accent = pillAccent, backgroundColor = pillBg)
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
        ) {
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                FilledTonalButton(
                    onClick = onSecondaryAction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(secondaryTag.orEmpty())
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = BrandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = secondaryActionLabel, color = BrandBlue)
                }
            }
            if (isGranted) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Text(text = actionLabel, color = InkPrimary)
                }
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandBlue,
                        contentColor = PureWhite
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Text(text = actionLabel)
                }
            }
        }
    }
}

@Composable
private fun RestrictedSettingsGuideCard(onOpenAppInfo: () -> Unit) {
    val steps = listOf(
        stringResource(R.string.setup_restricted_step_1),
        stringResource(R.string.setup_restricted_step_2),
        stringResource(R.string.setup_restricted_step_3),
        stringResource(R.string.setup_restricted_step_4)
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("restricted_settings_guide_card"),
        shape = RoundedCornerShape(20.dp),
        color = AmberSoft,
        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AdminPanelSettings,
                    contentDescription = null,
                    tint = SignalAmber,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.setup_restricted_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = SignalAmber
                )
            }
            steps.forEachIndexed { index, stepText ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    TelemetryPill(
                        text = "${index + 1}",
                        accent = SignalAmber,
                        backgroundColor = PureWhite
                    )
                    Text(
                        text = stepText,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkPrimary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenAppInfo,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PureWhite,
                    contentColor = InkPrimary
                ),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("setup_app_info_button")
            ) {
                Text(text = stringResource(R.string.setup_action_app_info), color = InkPrimary)
            }
        }
    }
}

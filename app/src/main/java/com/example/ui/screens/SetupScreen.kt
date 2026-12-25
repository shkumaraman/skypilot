package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.PermissionSnapshot
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SignalAmber

private data class PermissionTileData(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val isGranted: Boolean,
    val isOptional: Boolean,
    val tag: String,
    val onAction: () -> Unit,
    val secondaryIcon: ImageVector? = null,
    val secondaryDesc: String? = null,
    val secondaryTag: String? = null,
    val onSecondaryAction: (() -> Unit)? = null
)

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
    onOpenAppInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coreGranted = listOf(
        permissions.accessibilityEnabled,
        permissions.overlayEnabled,
        permissions.micGranted
    ).count { it }

    val coreTiles = buildList {
        add(
            PermissionTileData(
                icon = Icons.Default.AccessibilityNew,
                title = stringResource(R.string.setup_accessibility_title),
                subtitle = stringResource(R.string.setup_accessibility_desc),
                isGranted = permissions.accessibilityEnabled,
                isOptional = false,
                tag = "setup_accessibility_button",
                onAction = onOpenAccessibilitySettings
            )
        )
        add(
            PermissionTileData(
                icon = Icons.Default.Layers,
                title = stringResource(R.string.setup_overlay_title),
                subtitle = stringResource(R.string.setup_overlay_desc),
                isGranted = permissions.overlayEnabled,
                isOptional = false,
                tag = "setup_overlay_button",
                onAction = onOpenOverlaySettings,
                secondaryIcon = if (permissions.overlayEnabled) Icons.Default.Visibility else null,
                secondaryDesc = if (permissions.overlayEnabled) stringResource(R.string.setup_overlay_test) else null,
                secondaryTag = "setup_overlay_preview_button",
                onSecondaryAction = if (permissions.overlayEnabled) onPreviewOverlay else null
            )
        )
        add(
            PermissionTileData(
                icon = Icons.Default.Mic,
                title = stringResource(R.string.setup_mic_title),
                subtitle = stringResource(R.string.setup_mic_desc),
                isGranted = permissions.micGranted,
                isOptional = false,
                tag = "setup_mic_button",
                onAction = onRequestMicPermission
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                PermissionTileData(
                    icon = Icons.Default.Notifications,
                    title = stringResource(R.string.setup_notifications_title),
                    subtitle = stringResource(R.string.setup_notifications_desc),
                    isGranted = permissions.notificationsGranted,
                    isOptional = true,
                    tag = "setup_notifications_button",
                    onAction = onRequestNotificationsPermission
                )
            )
        }
    }

    val optionalTiles = listOf(
        PermissionTileData(
            icon = Icons.Default.Contacts,
            title = stringResource(R.string.setup_contacts_title),
            subtitle = stringResource(R.string.setup_contacts_desc),
            isGranted = permissions.contactsGranted,
            isOptional = true,
            tag = "setup_contacts_button",
            onAction = onRequestContactsPermission
        ),
        PermissionTileData(
            icon = Icons.Default.Call,
            title = stringResource(R.string.setup_call_phone_title),
            subtitle = stringResource(R.string.setup_call_phone_desc),
            isGranted = permissions.callPhoneGranted,
            isOptional = true,
            tag = "setup_call_phone_button",
            onAction = onRequestCallPhonePermission
        ),
        PermissionTileData(
            icon = Icons.Default.MarkChatUnread,
            title = stringResource(R.string.setup_notif_listener_title),
            subtitle = stringResource(R.string.setup_notif_listener_desc),
            isGranted = permissions.notificationListenerEnabled,
            isOptional = true,
            tag = "setup_notif_listener_button",
            onAction = onOpenNotificationListenerSettings
        ),
        PermissionTileData(
            icon = Icons.Default.BrightnessMedium,
            title = stringResource(R.string.setup_write_settings_title),
            subtitle = stringResource(R.string.setup_write_settings_desc),
            isGranted = permissions.writeSettingsGranted,
            isOptional = true,
            tag = "setup_write_settings_button",
            onAction = onOpenWriteSettings
        ),
        PermissionTileData(
            icon = Icons.Default.DoNotDisturbOn,
            title = stringResource(R.string.setup_dnd_title),
            subtitle = stringResource(R.string.setup_dnd_desc),
            isGranted = permissions.dndAccessGranted,
            isOptional = true,
            tag = "setup_dnd_button",
            onAction = onOpenDndPolicySettings
        )
    )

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
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.setup_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }

                item {
                    PermissionGrid(tiles = coreTiles)
                }

                item {
                    Text(
                        text = stringResource(R.string.setup_copilot_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp, top = 4.dp)
                    )
                }

                item {
                    PermissionGrid(tiles = optionalTiles)
                }

                item {
                    RestrictedSettingsGuideCard(
                        initiallyExpanded = !permissions.accessibilityEnabled,
                        onOpenAppInfo = onOpenAppInfo
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionGrid(tiles: List<PermissionTileData>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { rowItems ->
            if (rowItems.size == 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PermissionGridTile(
                        tile = rowItems[0],
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    PermissionGridTile(
                        tile = rowItems[1],
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                // Span the single remaining item horizontally so no blank gap appears
                PermissionWideRowTile(tile = rowItems[0])
            }
        }
    }
}

@Composable
private fun PermissionGridTile(
    tile: PermissionTileData,
    modifier: Modifier = Modifier
) {
    val (statusText, statusAccent, statusBg) = statusVisuals(tile)
    val shape = RoundedCornerShape(16.dp)
    val borderColor = if (tile.isGranted) {
        MintEmerald.copy(alpha = 0.45f)
    } else if (!tile.isOptional) {
        SignalAmber.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(shape)
            .clickable(onClick = tile.onAction)
            .testTag(tile.tag),
        shape = shape,
        color = PureWhite,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (tile.isGranted) EmeraldSoft else BrandBlueSoft
                ) {
                    Icon(
                        imageVector = if (tile.isGranted) Icons.Default.CheckCircle else tile.icon,
                        contentDescription = null,
                        tint = if (tile.isGranted) MintEmerald else BrandBlue,
                        modifier = Modifier
                            .padding(7.dp)
                            .size(18.dp)
                    )
                }

                if (tile.secondaryIcon != null && tile.onSecondaryAction != null) {
                    IconButton(
                        onClick = tile.onSecondaryAction,
                        modifier = Modifier.testTag(tile.secondaryTag.orEmpty())
                    ) {
                        Icon(
                            imageVector = tile.secondaryIcon,
                            contentDescription = tile.secondaryDesc,
                            tint = BrandBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    TelemetryPill(
                        text = statusText,
                        accent = statusAccent,
                        backgroundColor = statusBg
                    )
                }
            }

            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PermissionWideRowTile(tile: PermissionTileData) {
    val (statusText, statusAccent, statusBg) = statusVisuals(tile)
    val shape = RoundedCornerShape(16.dp)
    val borderColor = if (tile.isGranted) {
        MintEmerald.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .clickable(onClick = tile.onAction)
            .testTag(tile.tag),
        shape = shape,
        color = PureWhite,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (tile.isGranted) EmeraldSoft else BrandBlueSoft
            ) {
                Icon(
                    imageVector = if (tile.isGranted) Icons.Default.CheckCircle else tile.icon,
                    contentDescription = null,
                    tint = if (tile.isGranted) MintEmerald else BrandBlue,
                    modifier = Modifier
                        .padding(7.dp)
                        .size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TelemetryPill(
                text = statusText,
                accent = statusAccent,
                backgroundColor = statusBg
            )
        }
    }
}

@Composable
private fun statusVisuals(tile: PermissionTileData) = when {
    tile.isGranted -> Triple(stringResource(R.string.setup_status_enabled), MintEmerald, EmeraldSoft)
    tile.isOptional -> Triple(stringResource(R.string.setup_status_optional), BrandBlue, BrandBlueSoft)
    else -> Triple(stringResource(R.string.setup_status_needed), SignalAmber, AmberSoft)
}

@Composable
private fun RestrictedSettingsGuideCard(
    initiallyExpanded: Boolean,
    onOpenAppInfo: () -> Unit
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val steps = listOf(
        stringResource(R.string.setup_restricted_step_1),
        stringResource(R.string.setup_restricted_step_2),
        stringResource(R.string.setup_restricted_step_3),
        stringResource(R.string.setup_restricted_step_4)
    )
    val shape = RoundedCornerShape(16.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("restricted_settings_guide_card"),
        shape = shape,
        color = AmberSoft,
        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AdminPanelSettings,
                    contentDescription = null,
                    tint = SignalAmber,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.setup_restricted_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = SignalAmber,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = SignalAmber,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    steps.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEachIndexed { colIdx, stepText ->
                                val num = rowIdx * 2 + colIdx + 1
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = PureWhite
                                    ) {
                                        Text(
                                            text = "$num",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = SignalAmber,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = stepText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenAppInfo,
                        shape = RoundedCornerShape(10.dp),
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            containerColor = PureWhite,
                            contentColor = InkPrimary
                        ),
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("setup_app_info_button")
                    ) {
                        Text(
                            text = stringResource(R.string.setup_action_app_info),
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary
                        )
                    }
                }
            }
        }
    }
}

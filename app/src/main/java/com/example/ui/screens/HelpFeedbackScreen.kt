package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.model.AgentConfig
import com.example.model.PermissionSnapshot
import com.example.ui.components.CompactScreenHeader
import com.example.ui.components.StudioSectionCard
import java.util.Locale

data class DiagnosticItem(
    val label: String,
    val value: String
)

fun buildDiagnosticsItems(
    context: Context,
    config: AgentConfig,
    permissions: PermissionSnapshot
): List<DiagnosticItem> {
    val metrics = context.resources.displayMetrics
    val manufacturer = Build.MANUFACTURER.orEmpty()
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    val model = Build.MODEL.orEmpty()
    val deviceName = if (model.startsWith(manufacturer, ignoreCase = true)) {
        model
    } else {
        "$manufacturer $model".trim()
    }.ifBlank { "Android Device" }

    val enabledPerms = buildList {
        if (permissions.accessibilityEnabled) add("Accessibility")
        if (permissions.overlayEnabled) add("Overlay")
        if (permissions.micGranted) add("Mic")
        if (permissions.notificationsGranted) add("Notifications")
        if (permissions.mediaProjectionReady) add("Screen Cast")
        if (permissions.contactsGranted) add("Contacts")
        if (permissions.callPhoneGranted) add("Phone")
        if (permissions.notificationListenerEnabled) add("Alert Access")
        if (permissions.writeSettingsGranted) add("Brightness")
        if (permissions.dndAccessGranted) add("DND")
    }

    return listOf(
        DiagnosticItem("Device", deviceName),
        DiagnosticItem("Hardware", "${Build.DEVICE.orEmpty()} (${Build.BOARD.orEmpty()})".trim().ifBlank { "—" }),
        DiagnosticItem("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
        DiagnosticItem("App Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"),
        DiagnosticItem("Screen", "${metrics.widthPixels} × ${metrics.heightPixels} px · ${metrics.densityDpi} dpi"),
        DiagnosticItem("Language", Locale.getDefault().toLanguageTag()),
        DiagnosticItem("Theme", "${config.themeMode.label}${if (config.dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) " (Dynamic)" else ""}"),
        DiagnosticItem("Perception", config.perceptionMode.label),
        DiagnosticItem("Voice Language", config.voiceLanguage.label),
        DiagnosticItem("API Endpoint", if (config.isReadyToRun()) "Verified" else "Not verified"),
        DiagnosticItem("Permissions On", if (enabledPerms.isEmpty()) "None" else enabledPerms.joinToString(", "))
    )
}

fun formatDiagnosticsEmailBody(items: List<DiagnosticItem>): String {
    return buildString {
        appendLine()
        appendLine()
        appendLine("--- Device & App Diagnostics ---")
        items.forEach { item ->
            appendLine("${item.label}: ${item.value}")
        }
    }
}

@Composable
fun HelpFeedbackScreen(
    config: AgentConfig,
    permissions: PermissionSnapshot,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val email = stringResource(R.string.settings_feedback_email)
    val subject = stringResource(R.string.settings_email_subject)
    val emailCopiedMsg = stringResource(R.string.settings_email_copied)
    val diagCopiedMsg = stringResource(R.string.help_diagnostics_copied)
    val noAppMsg = stringResource(R.string.settings_no_email_app)

    val diagnostics = remember(context, config, permissions) {
        buildDiagnosticsItems(context, config, permissions)
    }
    val diagnosticsBody = remember(diagnostics) {
        formatDiagnosticsEmailBody(diagnostics)
    }

    Column(modifier = modifier.fillMaxSize()) {
        CompactScreenHeader(
            title = stringResource(R.string.drawer_help_feedback),
            onBackClick = onBack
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    StudioSectionCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_help_group),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_help_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = email,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "feedback_email", email)
                                    Toast.makeText(context, emailCopiedMsg, Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("copy_feedback_email_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.settings_copy_email))
                            }
                            Button(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                                        data = Uri.parse("mailto:$email")
                                        putExtra(Intent.EXTRA_SUBJECT, subject)
                                        putExtra(Intent.EXTRA_TEXT, diagnosticsBody)
                                    }
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        copyToClipboard(context, "feedback_email", "$email\n$diagnosticsBody")
                                        Toast.makeText(context, noAppMsg, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("send_feedback_email_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Email,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.settings_send_email))
                            }
                        }
                    }
                }

                item {
                    StudioSectionCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BugReport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = stringResource(R.string.help_diagnostics_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = stringResource(R.string.help_diagnostics_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                diagnostics.forEachIndexed { index, item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.widthIn(min = 104.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = item.value,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.End,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (index < diagnostics.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = {
                                copyToClipboard(context, "skypilot_diagnostics", diagnosticsBody.trim())
                                Toast.makeText(context, diagCopiedMsg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("copy_diagnostics_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.help_copy_diagnostics))
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

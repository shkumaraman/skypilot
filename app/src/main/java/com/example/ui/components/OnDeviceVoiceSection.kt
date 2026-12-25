package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VoiceModelTier
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SignalAmber
import com.example.voice.VoiceModelDownloadState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OnDeviceVoiceSection(
    selectedTier: VoiceModelTier,
    downloadState: VoiceModelDownloadState,
    onTierSelected: (VoiceModelTier) -> Unit,
    onDownloadClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (statusText, statusAccent, statusBg) = when (downloadState) {
        is VoiceModelDownloadState.Ready -> Triple(
            stringResource(R.string.voice_model_status_ready),
            MintEmerald,
            EmeraldSoft
        )
        is VoiceModelDownloadState.Downloading -> Triple(
            "${(downloadState.progress * 100f).roundToInt()}%",
            BrandBlue,
            BrandBlueSoft
        )
        is VoiceModelDownloadState.Error -> Triple(
            stringResource(R.string.voice_model_status_error),
            CoralCrimson,
            CrimsonSoft
        )
        is VoiceModelDownloadState.NotDownloaded -> Triple(
            stringResource(R.string.voice_model_status_needed),
            SignalAmber,
            AmberSoft
        )
    }

    StudioSectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_on_device_voice_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
            }
            TelemetryPill(
                text = statusText,
                accent = statusAccent,
                backgroundColor = statusBg
            )
        }

        Text(
            text = stringResource(R.string.settings_on_device_voice_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = stringResource(R.string.settings_voice_model_size_label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SegmentedChoiceRow(
            options = VoiceModelTier.entries.map { it to it.label },
            selected = selectedTier,
            onSelect = onTierSelected,
            testTagPrefix = "voice_tier"
        )

        Text(
            text = selectedTier.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        when (downloadState) {
            is VoiceModelDownloadState.Downloading -> {
                val downloadedMb = downloadState.bytesDownloaded / (1024f * 1024f)
                val totalMb = downloadState.totalBytes / (1024f * 1024f)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { downloadState.progress.coerceIn(0f, 1f) },
                        color = BrandBlue,
                        trackColor = BrandBlueSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s · %.1f / %.0f MB",
                                downloadState.fileLabel,
                                downloadedMb,
                                totalMb
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary
                        )
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cancel_voice_model_download")
                        ) {
                            Text(
                                text = stringResource(R.string.overlay_cancel),
                                color = CoralCrimson
                            )
                        }
                    }
                }
            }

            is VoiceModelDownloadState.Ready -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldSoft,
                    border = BorderStroke(1.dp, MintEmerald.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MintEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Ready offline (%.0f MB)",
                                    downloadState.paths.totalSizeMb
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = InkPrimary
                            )
                        }
                        OutlinedButton(
                            onClick = onDeleteModel,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("delete_voice_model_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = CoralCrimson,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.voice_model_delete),
                                color = CoralCrimson
                            )
                        }
                    }
                }
            }

            is VoiceModelDownloadState.Error -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = CrimsonSoft,
                    border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = CoralCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary
                        )
                    }
                }
                Button(
                    onClick = onDownloadClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandBlue,
                        contentColor = PureWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("download_voice_model_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.voice_model_retry_download, selectedTier.approxSizeMb))
                }
            }

            is VoiceModelDownloadState.NotDownloaded -> {
                Button(
                    onClick = onDownloadClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandBlue,
                        contentColor = PureWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("download_voice_model_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.voice_model_download_cta, selectedTier.approxSizeMb))
                }
            }
        }
    }
}

@Composable
fun OnDeviceVoiceHomeBanner(
    selectedTier: VoiceModelTier,
    downloadState: VoiceModelDownloadState,
    onDownloadClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (downloadState is VoiceModelDownloadState.Ready) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = BrandBlueSoft,
        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.console_voice_model_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = when (downloadState) {
                    is VoiceModelDownloadState.Downloading -> {
                        val mb = downloadState.bytesDownloaded / (1024f * 1024f)
                        val tot = downloadState.totalBytes / (1024f * 1024f)
                        String.format(
                            Locale.US,
                            "Downloading %s (%.1f / %.0f MB · %d%%)…",
                            downloadState.fileLabel,
                            mb,
                            tot,
                            (downloadState.progress * 100f).roundToInt()
                        )
                    }
                    is VoiceModelDownloadState.Error -> downloadState.message
                    else -> stringResource(R.string.console_voice_model_banner_body, selectedTier.approxSizeMb)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (downloadState is VoiceModelDownloadState.Downloading) {
                LinearProgressIndicator(
                    progress = { downloadState.progress.coerceIn(0f, 1f) },
                    color = BrandBlue,
                    trackColor = PureWhite,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
                OutlinedButton(
                    onClick = onCancelDownload,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banner_cancel_voice_download")
                ) {
                    Text(text = stringResource(R.string.overlay_cancel), color = CoralCrimson)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDownloadClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandBlue,
                            contentColor = PureWhite
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("banner_download_voice_model")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.voice_model_download_short, selectedTier.approxSizeMb))
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("banner_voice_settings")
                    ) {
                        Text(text = stringResource(R.string.tab_settings), color = BrandBlue)
                    }
                }
            }
        }
    }
}

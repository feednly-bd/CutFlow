package com.example.ui.editor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.ui.theme.*
import com.example.viewmodel.ExportUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    state: ExportUiState,
    onDismiss: () -> Unit,
    onConfigChange: (ExportResolution, ExportFps) -> Unit,
    onStartExport: () -> Unit,
    /** null = no "Publish as Template" button (e.g. for a project made from a template). */
    onPublishTemplate: (() -> Unit)? = null
) {
    if (!state.isDialogVisible) return
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioPanel,
        contentColor = StudioTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Export MP4", style = MaterialTheme.typography.headlineSmall, color = StudioTextPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = StudioTextSecondary)
                }
            }

            if (state.isExporting) {
                Text(
                    "Exporting MP4 (${state.progress}%)",
                    style = MaterialTheme.typography.titleSmall,
                    color = CyanPrimary
                )
                LinearProgressIndicator(
                    progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = CyanPrimary,
                    trackColor = StudioPanelElevated
                )
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cancel Export", color = CoralDanger)
                }
            } else if (state.exportedUri != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldTrack, modifier = Modifier.size(28.dp))
                    Column {
                        Text("Export Complete!", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        Text("Saved MP4 to Movies/CutFlow", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                    }
                }
                state.notice?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(state.exportedUri), "video/mp4")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = StudioBg),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play MP4", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, Uri.parse(state.exportedUri))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share Video")) }
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = StudioTextPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("Share", color = StudioTextPrimary)
                    }
                }
                if (onPublishTemplate != null) {
                    OutlinedButton(
                        onClick = onPublishTemplate,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Publish as Template", color = CyanPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Text("Resolution", style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportResolution.entries.forEach { res ->
                        FilterChip(
                            selected = state.resolution == res,
                            onClick = { onConfigChange(res, state.fps) },
                            label = { Text(res.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanContainer,
                                selectedLabelColor = CyanPrimary
                            )
                        )
                    }
                }

                Text("Frame Rate", style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFps.entries.forEach { fps ->
                        FilterChip(
                            selected = state.fps == fps,
                            onClick = { onConfigChange(state.resolution, fps) },
                            label = { Text("${fps.fps} fps") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanContainer,
                                selectedLabelColor = CyanPrimary
                            )
                        )
                    }
                }

                if (state.error != null) {
                    Text(state.error, color = CoralDanger, style = MaterialTheme.typography.bodySmall)
                }

                Button(
                    onClick = onStartExport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("confirm_export_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = StudioBg),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Export MP4", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

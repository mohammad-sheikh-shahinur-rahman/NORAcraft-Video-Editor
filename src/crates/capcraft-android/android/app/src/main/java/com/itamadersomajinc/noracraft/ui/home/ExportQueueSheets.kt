package com.itamadersomajinc.noracraft.ui.home

import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.itamadersomajinc.noracraft.core.ProjectSummary
import com.itamadersomajinc.noracraft.core.exportSize
import com.itamadersomajinc.noracraft.core.suggestedBitrateKbps
import com.itamadersomajinc.noracraft.engine.ExportQueue
import com.itamadersomajinc.noracraft.engine.QueuedExportWorker
import com.itamadersomajinc.noracraft.ui.Glyph
import com.itamadersomajinc.noracraft.ui.LucideIcons
import com.itamadersomajinc.noracraft.ui.Palette
import com.itamadersomajinc.noracraft.ui.Type
import java.util.Locale

@Composable
fun QueueExportSheet(
    project: ProjectSummary,
    onDismiss: () -> Unit,
    onQueue: (Int) -> Unit,
) {
    val context = LocalContext.current
    var resolution by remember(project.path) { mutableIntStateOf(1080) }
    val fps = 30
    val size = exportSize(project.width, project.height, resolution.toUInt())
    val bitrate = suggestedBitrateKbps(size[0], size[1], fps.toUInt()).toLong()
    val duration = project.durationUs.coerceAtLeast(0L)
    val bytes = (bitrate * duration / 8_000L * 12L / 10L).coerceAtLeast(0L)
    val available = StatFs(context.cacheDir.absolutePath).availableBytes
    val hasSpace = duration > 0 && bytes <= available
    val estimateSeconds = (duration / 1_000_000.0 * when (resolution) {
        720 -> 2.5
        2160 -> 9.0
        else -> 4.0
    }).toLong()

    Scrim(onDismiss, Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(Palette.EditorTop).navigationBarsPadding().padding(bottom = 14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A3654)))
            Text("Add to export queue", style = queueInk(18f, FontWeight.Bold), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Text(project.name.ifBlank { "Untitled project" }, style = queueInk(14f, color = Palette.TextSecondary), modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Resolution", style = queueInk(14f))
                Spacer(Modifier.weight(1f))
                listOf(720, 1080, 2160).forEach { value ->
                    Text(
                        if (value == 2160) "4K" else "${value}p",
                        style = queueInk(13f, color = if (value == resolution) Palette.Accent else Palette.TextSecondary),
                        modifier = Modifier.clickable { resolution = value }.padding(horizontal = 7.dp, vertical = 10.dp),
                    )
                }
            }
            Text(
                "30 fps · H.264 · about ${formatDuration(estimateSeconds)} · ${formatBytes(bytes)}",
                style = queueInk(13f, color = Palette.TextSecondary),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "Time is approximate and depends on the device. Free cache space: ${formatBytes(available)}.",
                style = queueInk(12f, color = if (hasSpace) Palette.TextSecondary else Color(0xFFFF8A80)),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (hasSpace) Palette.Accent else Color(0xFF3A3A3A))
                    .clickable(enabled = hasSpace) {
                        onQueue(resolution)
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (hasSpace) "Queue export" else "Not enough storage", style = Type.BodyStrong.copy(color = Color.White))
            }
        }
    }
}

@Composable
fun ExportQueueSheet(
    onDismiss: () -> Unit,
    onCancel: (WorkInfo) -> Unit,
    onRetry: (WorkInfo) -> Unit,
) {
    val context = LocalContext.current
    val infos by remember {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ExportQueue.UNIQUE_NAME)
    }.collectAsState(initial = emptyList())
    val ordered = infos.sortedWith(
        compareBy<WorkInfo> { it.state == WorkInfo.State.SUCCEEDED }
            .thenByDescending { it.runAttemptCount },
    )
    Scrim(onDismiss, Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(Palette.EditorTop).navigationBarsPadding().padding(bottom = 12.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A3654)))
            Text("Export queue", style = queueInk(18f, FontWeight.Bold), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (ordered.isEmpty()) {
                Text("No exports queued", style = queueInk(14f, color = Palette.TextSecondary), modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp))
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(ordered, key = { it.id.toString() }) { work ->
                        val name = "Export ${work.id.toString().take(8)}"
                        val status = when (work.state) {
                            WorkInfo.State.ENQUEUED -> "Waiting"
                            WorkInfo.State.BLOCKED -> "Queued"
                            WorkInfo.State.RUNNING -> "Exporting ${(work.progress.getFloat("fraction", 0f) * 100).toInt()}%"
                            WorkInfo.State.SUCCEEDED -> "Saved to Movies"
                            WorkInfo.State.CANCELLED -> "Cancelled"
                            WorkInfo.State.FAILED -> work.outputData.getString("error") ?: "Export failed"
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(name, style = queueInk(14f, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(status, style = queueInk(12f, color = Palette.TextSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                when (work.state) {
                                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING ->
                                        queueAction("Cancel") { onCancel(work) }
                                    WorkInfo.State.FAILED ->
                                        queueAction("Retry from start") { onRetry(work) }
                                    else -> Unit
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(1.dp).background(Palette.Chip))
                        }
                    }
                }
            }
        }
    }
}

private fun queueInk(size: Float, weight: FontWeight = FontWeight.Normal, color: Color = Palette.Text) =
    Type.Body.copy(fontSize = size.sp, fontWeight = weight, color = color)

@Composable
private fun queueAction(label: String, onClick: () -> Unit) {
    Row(
        Modifier.clickable(onClick = onClick).padding(top = 6.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(LucideIcons.RotateCcw, Palette.Accent, size = 14.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, style = Type.Tiny.copy(color = Palette.Accent, fontSize = 12.sp))
    }
}

private fun formatDuration(seconds: Long): String {
    val minutes = (seconds / 60).coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60}h ${minutes % 60}m"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(Locale.US, bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(Locale.US, bytes / (1L shl 20).toDouble())
    else -> "${bytes / (1L shl 10)} KB"
}

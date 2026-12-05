package com.itamadersomajinc.noracraft.ui.home

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itamadersomajinc.noracraft.core.SpeechListener
import com.itamadersomajinc.noracraft.core.TimelineView
import com.itamadersomajinc.noracraft.engine.ModelManager
import com.itamadersomajinc.noracraft.engine.ModelSpec
import com.itamadersomajinc.noracraft.ui.Palette
import com.itamadersomajinc.noracraft.ui.Type
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class OfflineModelState(
    val ready: Boolean = false,
    val progress: Float? = null,
    val error: String? = null,
)

@Composable
fun OfflineModelsSheet(
    context: Context,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val states = remember { mutableStateMapOf<String, OfflineModelState>() }
    var downloadingId by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var deleteId by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val ready = withContext(Dispatchers.IO) {
            ModelManager.reconcile(context)
            ModelManager.SPECS.associate { it.id to ModelManager.isReady(it.id) }
        }
        ready.forEach { (id, isReady) -> states[id] = OfflineModelState(ready = isReady) }
    }

    fun download(spec: ModelSpec) {
        if (downloadingId != null) return
        downloadingId = spec.id
        states[spec.id] = OfflineModelState(progress = 0f)
        val listener = object : SpeechListener {
            override fun onProgress(fraction: Float, stage: String) {
                scope.launch(Dispatchers.Main) {
                    states[spec.id] = OfflineModelState(progress = fraction.coerceIn(0f, 1f))
                }
            }

            override fun onDone(result: TimelineView?) {
                scope.launch(Dispatchers.Main) {
                    states[spec.id] = OfflineModelState(ready = true)
                    downloadingId = null
                    onMessage("${spec.label} is ready for offline use.")
                }
            }

            override fun onFailed(message: String) {
                scope.launch(Dispatchers.Main) {
                    states[spec.id] = OfflineModelState(error = message)
                    downloadingId = null
                }
            }
        }
        scope.launch {
            ModelManager.download(spec.id, listener, context)
        }
    }

    fun delete(spec: ModelSpec) {
        scope.launch {
            downloadingId = spec.id
            val result = ModelManager.delete(spec.id, context)
            result.onSuccess {
                states[spec.id] = OfflineModelState()
                onMessage("${spec.label} was removed from this device.")
            }.onFailure {
                states[spec.id] = OfflineModelState(ready = ModelManager.isReady(spec.id), error = it.message)
            }
            downloadingId = null
        }
    }

    Scrim(onDismiss, Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(Palette.EditorTop)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .padding(vertical = 8.dp)
                    .height(4.dp)
                    .fillMaxWidth(0.1f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF3A3654)),
            )
            Text(
                "Offline models",
                style = offlineInk(18f, FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Text(
                "Download once to use on this device. Remove models whenever you need the storage.",
                style = offlineInk(13f, color = Palette.TextSecondary),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.heightIn(max = 540.dp)) {
                ModelManager.SPECS.groupBy { it.family }.forEach { (family, specs) ->
                    item(key = "header-$family") {
                        Text(
                            family.replaceFirstChar { it.uppercase() },
                            style = offlineInk(14f, FontWeight.SemiBold, Palette.Accent),
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(specs, key = { it.id }) { spec ->
                        val state = states[spec.id] ?: OfflineModelState()
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        spec.label,
                                        style = offlineInk(14f, FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (state.ready) "Downloaded · ${modelBytes(spec.approxBytes)}"
                                        else modelBytes(spec.approxBytes),
                                        style = offlineInk(12f, color = Palette.TextSecondary),
                                    )
                                }
                                if (state.progress != null) {
                                    Text("Downloading", style = offlineInk(12f, color = Palette.TextSecondary))
                                } else {
                                    Text(
                                        if (state.ready) "Delete" else "Download",
                                        style = offlineInk(13f, FontWeight.SemiBold, Palette.Accent),
                                        modifier = Modifier.clickable(enabled = downloadingId == null) {
                                            if (state.ready) deleteId = spec.id else download(spec)
                                        }.padding(10.dp),
                                    )
                                }
                            }
                            state.progress?.let { progress ->
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                                    color = Palette.Accent,
                                )
                                Text(
                                    "${(progress * 100).toInt()}% downloading",
                                    style = offlineInk(11f, color = Palette.TextSecondary),
                                )
                            }
                            state.error?.let {
                                Text(it, style = offlineInk(12f, color = Color(0xFFFF8A80)))
                            }
                        }
                    }
                }
            }
        }
    }

    deleteId?.let { id ->
        val spec = ModelManager.specFor(id)
        if (spec != null) {
            AlertDialog(
                onDismissRequest = { deleteId = null },
                title = { Text("Delete offline model?") },
                text = { Text("${spec.label} will be removed. You can download it again later.") },
                confirmButton = {
                    TextButton(onClick = { deleteId = null; delete(spec) }) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { deleteId = null }) { Text("Keep") }
                },
            )
        }
    }
}

private fun offlineInk(size: Float, weight: FontWeight = FontWeight.Normal, color: Color = Palette.Text) =
    Type.Body.copy(fontSize = size.sp, fontWeight = weight, color = color)

private fun modelBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(Locale.US, bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(Locale.US, bytes / (1L shl 20).toDouble())
    else -> "${bytes / (1L shl 10)} KB"
}

package com.itamadersomajinc.noracraft.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.itamadersomajinc.noracraft.NORAcraftApplication
import com.itamadersomajinc.noracraft.core.ExportListener
import com.itamadersomajinc.noracraft.core.ExportSettings
import com.itamadersomajinc.noracraft.core.MobileSession
import com.itamadersomajinc.noracraft.core.cancelExport
import com.itamadersomajinc.noracraft.core.exportSize
import com.itamadersomajinc.noracraft.core.startExport
import com.itamadersomajinc.noracraft.core.suggestedBitrateKbps
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Durable, serial export jobs backed by WorkManager's persistent queue. */
object ExportQueue {
    const val TAG = "noracraft-export-queue"
    const val UNIQUE_NAME = "noracraft-export-queue"

    fun enqueue(context: Context, projectPath: String, settings: ExportSettings): UUID {
        val request = request(input(projectPath, settings))
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
        return request.id
    }

    fun retry(context: Context, input: Data): UUID {
        val request = request(input)
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
        return request.id
    }

    fun cancel(context: Context, id: UUID) {
        WorkManager.getInstance(context).cancelWorkById(id)
    }

    private fun request(input: Data): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<QueuedExportWorker>()
            .setInputData(input)
            .addTag(TAG)
            .build()

    private fun input(projectPath: String, settings: ExportSettings): Data =
        Data.Builder()
            .putString(QueuedExportWorker.PROJECT_PATH, projectPath)
            .putInt(QueuedExportWorker.RESOLUTION, settings.resolution.toInt())
            .putInt(QueuedExportWorker.FPS, settings.fps.toInt())
            .putInt(QueuedExportWorker.BITRATE, settings.bitrateKbps.toInt())
            .putBoolean(QueuedExportWorker.HEVC, settings.hevc)
            .putString(QueuedExportWorker.OUTPUT, settings.output)
            .build()
}

class QueuedExportWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    @Volatile
    private var exportStarted = false

    private sealed interface Outcome {
        data class Done(val path: String) : Outcome
        data class Failed(val message: String, val cancelled: Boolean) : Outcome
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val projectPath = inputData.getString(PROJECT_PATH)
            ?: return@withContext failure("The queued project path is missing.")
        val output = inputData.getString(OUTPUT)
            ?: return@withContext failure("The queued output path is missing.")
        val settings = ExportSettings(
            resolution = inputData.getInt(RESOLUTION, 1080).toUInt(),
            fps = inputData.getInt(FPS, 30).toUInt(),
            bitrateKbps = inputData.getInt(BITRATE, 0).coerceAtLeast(0).toUInt(),
            hevc = inputData.getBoolean(HEVC, false),
            output = output,
        )

        try {
            setForeground(foregroundInfo(0f))
        } catch (error: Exception) {
            return@withContext failure("Could not start the export notification: ${error.message}")
        }

        val app = applicationContext as NORAcraftApplication
        val engineReady = app.engine.await()
        if (engineReady.isFailure) {
            return@withContext failure(
                "The video engine could not start: ${engineReady.exceptionOrNull()?.message ?: "unknown error"}",
            )
        }
        val session = try {
            MobileSession.open(projectPath)
        } catch (error: Exception) {
            return@withContext failure("Could not open the queued project: ${error.message}")
        }
        val view = session.view()
        if (view.durationUs <= 0L) {
            return@withContext failure("The queued project has no video to export.")
        }
        val size = exportSize(view.width, view.height, settings.resolution)
        val bitrate = if (settings.bitrateKbps > 0u) {
            settings.bitrateKbps
        } else {
            suggestedBitrateKbps(size[0], size[1], settings.fps)
        }.toLong()
        val estimate = bitrate * view.durationUs / 8_000L * 12L / 10L
        val outputDirectory = File(output).absoluteFile.parentFile
            ?: return@withContext failure("The queued output folder is invalid.")
        val available = StatFs(outputDirectory.absolutePath).availableBytes
        if (available < estimate) {
            return@withContext failure(
                "Not enough free storage. The export needs about ${estimate / (1L shl 20)} MB; " +
                    "${available / (1L shl 20)} MB are available.",
            )
        }

        val result = try {
            awaitExport(session, settings)
        } catch (cancelled: CancellationException) {
            File(output).delete()
            throw cancelled
        }
        exportStarted = false
        if (isStopped) {
            File(output).delete()
            return@withContext Result.failure()
        }

        when (result) {
            is Outcome.Done -> {
                try {
                    val uri = publishVideo(File(result.path))
                    File(result.path).delete()
                    Result.success(Data.Builder().putString("uri", uri.toString()).build())
                } catch (error: Exception) {
                    File(result.path).delete()
                    failure("The export finished but could not be saved to Movies: ${error.message}")
                }
            }
            is Outcome.Failed -> {
                File(output).delete()
                if (result.cancelled) Result.failure() else failure(result.message)
            }
        }
    }

    private suspend fun awaitExport(
        session: MobileSession,
        settings: ExportSettings,
    ): Outcome = suspendCancellableCoroutine { continuation ->
        val completed = AtomicBoolean(false)
        fun complete(outcome: Outcome) {
            if (completed.compareAndSet(false, true)) continuation.resume(outcome)
        }
        val listener = object : ExportListener {
            override fun onProgress(fraction: Float) {
                val value = fraction.coerceIn(0f, 1f)
                try {
                    runBlocking(Dispatchers.IO) {
                        setProgress(Data.Builder().putFloat("fraction", value).build())
                        setForeground(foregroundInfo(value))
                    }
                } catch (error: Exception) {
                    Log.w(LOG_TAG, "Could not update queued export progress", error)
                }
            }

            override fun onDone(path: String) = complete(Outcome.Done(path))

            override fun onFailed(message: String, cancelled: Boolean) =
                complete(Outcome.Failed(message, cancelled))
        }
        exportStarted = true
        continuation.invokeOnCancellation {
            if (completed.compareAndSet(false, true) && exportStarted) {
                exportStarted = false
                cancelExport()
            }
        }
        try {
            startExport(session, settings, listener)
        } catch (error: Exception) {
            exportStarted = false
            complete(Outcome.Failed("Could not start the queued export: ${error.message}", false))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0f)

    private fun failure(message: String): Result =
        Result.failure(
            Data.Builder()
                .putAll(inputData)
                .putString("error", message.take(8_000))
                .build(),
        )

    private fun foregroundInfo(fraction: Float): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Export queue", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val launch = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.let { intent ->
                PendingIntent.getActivity(
                    applicationContext,
                    51,
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        val cancel = PendingIntent.getBroadcast(
            applicationContext,
            id.hashCode(),
            Intent(applicationContext, CancelQueuedExportReceiver::class.java)
                .setAction(CancelQueuedExportReceiver.ACTION)
                .putExtra(CancelQueuedExportReceiver.WORK_ID, id.toString()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Export queue")
            .setContentText("Exporting ${(fraction * 100).toInt()}%")
            .setProgress(100, (fraction * 100).toInt(), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launch)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel this export", cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun publishVideo(file: File): android.net.Uri {
        if (!file.isFile || file.length() == 0L) {
            throw IOException("The rendered video is missing or empty.")
        }
        val resolver = applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/NORAcraft")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            values,
        ) ?: throw IOException("Android could not create the Movies entry.")
        try {
            val output = resolver.openOutputStream(uri, "w")
                ?: throw IOException("Android could not open the Movies entry.")
            output.use { stream ->
                FileInputStream(file).use { input -> input.copyTo(stream) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            if (resolver.update(uri, values, null, null) == 0) {
                throw IOException("Android could not finish saving the video.")
            }
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    companion object {
        const val PROJECT_PATH = "project_path"
        const val RESOLUTION = "resolution"
        const val FPS = "fps"
        const val BITRATE = "bitrate"
        const val HEVC = "hevc"
        const val OUTPUT = "output"
        private const val LOG_TAG = "NORAcraft.ExportQueue"
        private const val CHANNEL = "export_queue"
        private const val NOTIFICATION_ID = 4_105
    }
}

class CancelQueuedExportReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION) return
        val rawId = intent.getStringExtra(WORK_ID) ?: return
        val id = runCatching { UUID.fromString(rawId) }.getOrElse {
            Log.e(LOG_TAG, "Invalid export work id in cancellation action", it)
            return
        }
        ExportQueue.cancel(context, id)
    }

    companion object {
        const val ACTION = "com.itamadersomajinc.noracraft.CANCEL_QUEUED_EXPORT"
        const val WORK_ID = "work_id"
        private const val LOG_TAG = "NORAcraft.ExportQueue"
    }
}

private const val LOG_TAG = "NORAcraft.ExportQueue"

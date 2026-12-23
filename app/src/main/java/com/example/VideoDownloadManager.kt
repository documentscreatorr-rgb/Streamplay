package com.example

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class DownloadItem(
    val id: String,
    val videoId: String,
    val title: String,
    val channel: String,
    val quality: String,
    val sourceUrl: String,
    val localPath: String,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val createdAt: Long = System.currentTimeMillis(),
    val errorMessage: String? = null
) {
    val progressPercent: Int
        get() = if (totalBytes > 0L) ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

class VideoDownloadManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = PrefsManager.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    companion object {
        @Volatile
        private var instance: VideoDownloadManager? = null

        fun getInstance(context: Context): VideoDownloadManager {
            return instance ?: synchronized(this) {
                instance ?: VideoDownloadManager(context).also { instance = it }
            }
        }
    }

    init {
        loadFromPrefs()
    }

    fun getDownloadDirectory(): File {
        val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "StreamPlayOffline")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun enqueueDownload(
        videoId: String,
        title: String,
        channel: String,
        quality: String,
        sourceUrl: String
    ): DownloadItem {
        val safeName = title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48).ifBlank { "video" }
        val fileName = "${safeName}_${quality}_${System.currentTimeMillis()}.mp4"
        val destFile = File(getDownloadDirectory(), fileName)

        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            videoId = videoId,
            title = title.ifBlank { "Offline Video" },
            channel = channel.ifBlank { "YouTube" },
            quality = quality,
            sourceUrl = sourceUrl,
            localPath = destFile.absolutePath,
            status = DownloadStatus.QUEUED
        )

        updateList { list -> listOf(item) + list }
        startDownloadJob(item.id)
        return item
    }

    fun pauseDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        updateItem(id) { it.copy(status = DownloadStatus.PAUSED, errorMessage = null) }
    }

    fun resumeDownload(id: String) {
        val item = _downloads.value.find { it.id == id } ?: return
        if (item.status == DownloadStatus.COMPLETED) return
        updateItem(id) { it.copy(status = DownloadStatus.QUEUED, errorMessage = null) }
        startDownloadJob(id)
    }

    fun deleteDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        val existing = _downloads.value.find { it.id == id }
        if (existing != null && existing.localPath.isNotBlank()) {
            try {
                File(existing.localPath).delete()
            } catch (_: Exception) {
            }
        }
        updateList { list -> list.filterNot { it.id == id } }
    }

    fun getTotalStorageBytes(): Long {
        return _downloads.value.sumOf { item ->
            val file = File(item.localPath)
            if (file.exists()) file.length() else item.bytesDownloaded
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun startDownloadJob(id: String) {
        if (activeJobs.containsKey(id)) return

        val job = scope.launch {
            val initial = _downloads.value.find { it.id == id } ?: return@launch

            if (prefs.downloadWifiOnly && !isOnWifi()) {
                updateItem(id) {
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        errorMessage = appContext.getString(R.string.download_waiting_wifi)
                    )
                }
                activeJobs.remove(id)
                return@launch
            }

            if (!initial.sourceUrl.startsWith("http://") && !initial.sourceUrl.startsWith("https://")) {
                updateItem(id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = appContext.getString(R.string.download_requires_direct_stream)
                    )
                }
                activeJobs.remove(id)
                return@launch
            }

            startForegroundNotification(initial.title, 0)
            updateItem(id) { it.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null) }

            var connection: HttpURLConnection? = null
            try {
                val destFile = File(initial.localPath)
                destFile.parentFile?.mkdirs()
                val existingBytes = if (destFile.exists()) destFile.length() else 0L

                val url = URL(initial.sourceUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                connection.connect()

                val code = connection.responseCode
                if (code !in 200..299) {
                    updateItem(id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = "HTTP $code: Unable to fetch authorized stream"
                        )
                    }
                    activeJobs.remove(id)
                    stopForegroundIfIdle()
                    return@launch
                }

                val isResumed = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L)
                val contentLength = connection.contentLengthLong
                val totalBytes = when {
                    isResumed && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> initial.totalBytes
                }

                var downloaded = if (isResumed) existingBytes else 0L
                val buffer = ByteArray(16 * 1024)
                var lastUiUpdate = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(destFile, isResumed).use { output ->
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate > 350L) {
                                lastUiUpdate = now
                                val snapshotDownloaded = downloaded
                                updateItem(id) {
                                    it.copy(
                                        bytesDownloaded = snapshotDownloaded,
                                        totalBytes = totalBytes,
                                        status = DownloadStatus.DOWNLOADING
                                    )
                                }
                                val pct = if (totalBytes > 0L) ((snapshotDownloaded * 100L) / totalBytes).toInt() else 0
                                startForegroundNotification(initial.title, pct)
                            }
                        }
                    }
                }

                if (isActive) {
                    updateItem(id) {
                        it.copy(
                            bytesDownloaded = downloaded,
                            totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                            status = DownloadStatus.COMPLETED,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    updateItem(id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = e.localizedMessage ?: "Download interrupted"
                        )
                    }
                }
            } finally {
                connection?.disconnect()
                activeJobs.remove(id)
                stopForegroundIfIdle()
            }
        }
        activeJobs[id] = job
    }

    private fun startForegroundNotification(title: String, progress: Int) {
        try {
            val intent = Intent(appContext, DownloadForegroundService::class.java).apply {
                action = DownloadForegroundService.ACTION_UPDATE
                putExtra(DownloadForegroundService.EXTRA_TITLE, title)
                putExtra(DownloadForegroundService.EXTRA_PROGRESS, progress)
            }
            appContext.startForegroundService(intent)
        } catch (_: Exception) {
        }
    }

    private fun stopForegroundIfIdle() {
        if (activeJobs.isEmpty()) {
            try {
                val intent = Intent(appContext, DownloadForegroundService::class.java).apply {
                    action = DownloadForegroundService.ACTION_STOP
                }
                appContext.startService(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun updateItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        updateList { list ->
            list.map { item -> if (item.id == id) transform(item) else item }
        }
    }

    private fun updateList(transform: (List<DownloadItem>) -> List<DownloadItem>) {
        synchronized(this) {
            val updated = transform(_downloads.value)
            _downloads.value = updated
            persistToPrefs(updated)
        }
    }

    private fun persistToPrefs(items: List<DownloadItem>) {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("videoId", item.videoId)
                put("title", item.title)
                put("channel", item.channel)
                put("quality", item.quality)
                put("sourceUrl", item.sourceUrl)
                put("localPath", item.localPath)
                put("bytesDownloaded", item.bytesDownloaded)
                put("totalBytes", item.totalBytes)
                put("status", item.status.name)
                put("createdAt", item.createdAt)
                put("errorMessage", item.errorMessage ?: "")
            }
            arr.put(obj)
        }
        prefs.downloadsJson = arr.toString()
    }

    private fun loadFromPrefs() {
        val raw = prefs.downloadsJson
        try {
            val arr = JSONArray(raw)
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val statusRaw = obj.optString("status", DownloadStatus.PAUSED.name)
                    val parsedStatus = runCatching { DownloadStatus.valueOf(statusRaw) }
                        .getOrDefault(DownloadStatus.PAUSED)
                    val restoredStatus = if (parsedStatus == DownloadStatus.DOWNLOADING || parsedStatus == DownloadStatus.QUEUED) {
                        DownloadStatus.PAUSED
                    } else {
                        parsedStatus
                    }
                    add(
                        DownloadItem(
                            id = obj.optString("id"),
                            videoId = obj.optString("videoId"),
                            title = obj.optString("title"),
                            channel = obj.optString("channel"),
                            quality = obj.optString("quality", "720p"),
                            sourceUrl = obj.optString("sourceUrl"),
                            localPath = obj.optString("localPath"),
                            bytesDownloaded = obj.optLong("bytesDownloaded", 0L),
                            totalBytes = obj.optLong("totalBytes", 0L),
                            status = restoredStatus,
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            _downloads.value = list
        } catch (_: Exception) {
            _downloads.value = emptyList()
        }
    }
}

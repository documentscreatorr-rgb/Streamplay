package com.example

import android.content.res.Configuration
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.databinding.ActivityDownloadsBinding
import com.example.databinding.ItemDownloadBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class DownloadsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDownloadsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var downloadManager: VideoDownloadManager
    private lateinit var adapter: DownloadsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = PrefsManager.getInstance(this)
        prefs.applyThemeMode()
        super.onCreate(savedInstanceState)

        binding = ActivityDownloadsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        downloadManager = VideoDownloadManager.getInstance(this)

        setupEdgeToEdge()
        setupControls()
        setupList()
        observeDownloads()
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.downloadsRoot) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = sysBars.top, bottom = sysBars.bottom)
            insets
        }
    }

    private fun setupControls() {
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.chipQuality.text = "${getString(R.string.download_quality)}: ${prefs.downloadQuality}"
        binding.chipQuality.setOnClickListener {
            val options = arrayOf("360p", "720p", "1080p")
            val idx = options.indexOf(prefs.downloadQuality).coerceAtLeast(1)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_quality)
                .setSingleChoiceItems(options, idx) { dialog, which ->
                    prefs.downloadQuality = options[which]
                    binding.chipQuality.text = "${getString(R.string.download_quality)}: ${prefs.downloadQuality}"
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        binding.switchWifiOnly.isChecked = prefs.downloadWifiOnly
        binding.switchWifiOnly.setOnCheckedChangeListener { _, isChecked ->
            prefs.downloadWifiOnly = isChecked
        }

        binding.btnAddAuthorizedUrl.setOnClickListener {
            showAddAuthorizedUrlDialog()
        }
    }

    private fun setupList() {
        adapter = DownloadsAdapter(
            onPauseResume = { item ->
                if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                    downloadManager.pauseDownload(item.id)
                } else if (item.status != DownloadStatus.COMPLETED) {
                    downloadManager.resumeDownload(item.id)
                }
            },
            onDelete = { item ->
                downloadManager.deleteDownload(item.id)
            }
        )
        binding.recyclerDownloads.layoutManager = LinearLayoutManager(this)
        binding.recyclerDownloads.adapter = adapter
    }

    private fun observeDownloads() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                downloadManager.downloads.collect { items ->
                    adapter.submitList(items)
                    binding.emptyState.isVisible = items.isEmpty()
                    val storageFormatted = Formatter.formatFileSize(
                        this@DownloadsActivity,
                        downloadManager.getTotalStorageBytes()
                    )
                    binding.tvStorageInfo.text = getString(R.string.download_storage_format, storageFormatted)
                }
            }
        }
    }

    private fun showAddAuthorizedUrlDialog() {
        val pad = (18 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val titleInput = EditText(this).apply {
            hint = "Video title"
        }
        val urlInput = EditText(this).apply {
            hint = getString(R.string.download_direct_url_hint)
        }
        container.addView(titleInput)
        container.addView(urlInput)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_add_url)
            .setView(container)
            .setPositiveButton(R.string.download_video) { _, _ ->
                val url = urlInput.text?.toString()?.trim().orEmpty()
                val title = titleInput.text?.toString()?.trim().orEmpty().ifBlank { "Offline Video" }
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    downloadManager.enqueueDownload(
                        videoId = "",
                        title = title,
                        channel = "Authorized Offline",
                        quality = prefs.downloadQuality,
                        sourceUrl = url
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private class DownloadsAdapter(
        private val onPauseResume: (DownloadItem) -> Unit,
        private val onDelete: (DownloadItem) -> Unit
    ) : ListAdapter<DownloadItem, DownloadsAdapter.ViewHolder>(DiffCallback) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemDownloadBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class ViewHolder(private val itemBinding: ItemDownloadBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: DownloadItem) {
                val ctx = itemBinding.root.context
                itemBinding.tvTitle.text = item.title
                val sizeStr = Formatter.formatFileSize(ctx, item.bytesDownloaded)
                val totalStr = if (item.totalBytes > 0L) {
                    " / ${Formatter.formatFileSize(ctx, item.totalBytes)}"
                } else {
                    ""
                }
                itemBinding.tvMeta.text = "${item.channel} • ${item.quality} • $sizeStr$totalStr"

                itemBinding.progressBar.isVisible = item.status != DownloadStatus.COMPLETED
                itemBinding.progressBar.progress = item.progressPercent

                itemBinding.tvStatus.text = when (item.status) {
                    DownloadStatus.QUEUED -> "Queued"
                    DownloadStatus.DOWNLOADING -> ctx.getString(R.string.download_progress_format, item.progressPercent)
                    DownloadStatus.PAUSED -> item.errorMessage ?: "Paused"
                    DownloadStatus.COMPLETED -> "Saved offline"
                    DownloadStatus.FAILED -> item.errorMessage ?: "Failed"
                }

                val isDownloading = item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED
                itemBinding.btnPauseResume.isVisible = item.status != DownloadStatus.COMPLETED
                itemBinding.btnPauseResume.setImageResource(
                    if (isDownloading) R.drawable.ic_pause else R.drawable.ic_play
                )
                itemBinding.btnPauseResume.contentDescription = ctx.getString(
                    if (isDownloading) R.string.download_pause else R.string.download_resume
                )
                itemBinding.btnPauseResume.setOnClickListener { onPauseResume(item) }
                itemBinding.btnDelete.setOnClickListener { onDelete(item) }
            }
        }

        private object DiffCallback : DiffUtil.ItemCallback<DownloadItem>() {
            override fun areItemsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem == newItem
        }
    }
}

package com.example

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.example.databinding.ActivitySettingsBinding
import com.example.databinding.ItemSettingsHeaderBinding
import com.example.databinding.ItemSettingsRowBinding
import com.example.databinding.ItemSettingsSwitchBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var downloadManager: VideoDownloadManager

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = PrefsManager.getInstance(this)
        prefs.applyThemeMode()
        super.onCreate(savedInstanceState)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        downloadManager = VideoDownloadManager.getInstance(this)

        setupEdgeToEdge()
        binding.toolbar.setNavigationOnClickListener { finish() }
        buildSettingsRows()
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = sysBars.top, bottom = sysBars.bottom)
            insets
        }
    }

    private fun buildSettingsRows() {
        binding.settingsListContainer.removeAllViews()

        // 1. General
        addSectionHeader(getString(R.string.settings_section_general))
        addClickRow(
            iconRes = R.drawable.ic_tune,
            title = getString(R.string.settings_theme),
            subtitle = when (prefs.themeMode) {
                PrefsManager.THEME_DARK -> "Dark (#0F0F0F)"
                PrefsManager.THEME_LIGHT -> "Light (#FFFFFF)"
                else -> "System default"
            }
        ) { showThemeDialog() }

        addSwitchRow(
            iconRes = R.drawable.ic_play,
            title = getString(R.string.settings_autoplay),
            subtitle = getString(R.string.settings_autoplay_sub),
            initialChecked = prefs.autoPlay
        ) { checked -> prefs.autoPlay = checked }

        addClickRow(
            iconRes = R.drawable.ic_tune,
            title = getString(R.string.settings_default_quality),
            subtitle = prefs.defaultQuality
        ) { showDefaultQualityDialog() }

        addClickRow(
            iconRes = R.drawable.ic_forward_10,
            title = getString(R.string.settings_playback_speed),
            subtitle = "${prefs.playbackSpeed}x"
        ) { showPlaybackSpeedDialog() }

        // 2. Customization
        addSectionHeader(getString(R.string.settings_section_customization))
        addSwitchRow(
            iconRes = R.drawable.ic_shorts,
            title = getString(R.string.settings_hide_shorts),
            subtitle = getString(R.string.settings_hide_shorts_sub),
            initialChecked = prefs.hideShorts
        ) { checked -> prefs.hideShorts = checked }

        addSwitchRow(
            iconRes = R.drawable.ic_subscriptions,
            title = getString(R.string.settings_subs_center),
            subtitle = getString(R.string.settings_subs_center_sub),
            initialChecked = prefs.subscriptionsInCenterNav
        ) { checked -> prefs.subscriptionsInCenterNav = checked }

        // 3. Player
        addSectionHeader(getString(R.string.settings_section_player))
        addClickRow(
            iconRes = R.drawable.ic_zoom_fill,
            title = getString(R.string.settings_default_zoom),
            subtitle = if (prefs.defaultZoomMode == PrefsManager.ZOOM_FILL) {
                getString(R.string.zoom_fill)
            } else {
                getString(R.string.zoom_fit)
            }
        ) { showDefaultZoomDialog() }

        addClickRow(
            iconRes = R.drawable.ic_zoom_fit,
            title = getString(R.string.settings_max_zoom),
            subtitle = "${prefs.maxZoomPercent}%"
        ) { showMaxZoomDialog() }

        addClickRow(
            iconRes = R.drawable.ic_volume_boost,
            title = getString(R.string.settings_volume_boost),
            subtitle = "${prefs.volumeBoostPercent}%"
        ) { showVolumeBoostDialog() }

        addSwitchRow(
            iconRes = R.drawable.ic_pip,
            title = getString(R.string.settings_auto_pip),
            subtitle = getString(R.string.settings_auto_pip_sub),
            initialChecked = prefs.autoPip
        ) { checked -> prefs.autoPip = checked }

        // 4. Ad Blocking
        addSectionHeader(getString(R.string.settings_section_adblock))
        addSwitchRow(
            iconRes = R.drawable.ic_shield,
            title = getString(R.string.settings_adblock_toggle),
            subtitle = getString(R.string.settings_adblock_sub, prefs.blockedAdsCount),
            initialChecked = prefs.adBlockEnabled
        ) { checked -> prefs.adBlockEnabled = checked }

        addSwitchRow(
            iconRes = R.drawable.ic_shield,
            title = getString(R.string.settings_cosmetic_filter),
            subtitle = getString(R.string.settings_cosmetic_filter_sub),
            initialChecked = prefs.cosmeticFilteringEnabled
        ) { checked -> prefs.cosmeticFilteringEnabled = checked }

        addClickRow(
            iconRes = R.drawable.ic_tune,
            title = getString(R.string.settings_custom_rules),
            subtitle = getString(R.string.settings_custom_rules_sub)
        ) { showCustomRulesDialog() }

        // 5. Downloads
        addSectionHeader(getString(R.string.settings_section_downloads))
        addClickRow(
            iconRes = R.drawable.ic_download,
            title = getString(R.string.settings_dl_quality),
            subtitle = prefs.downloadQuality
        ) { showDownloadQualityDialog() }

        addSwitchRow(
            iconRes = R.drawable.ic_download,
            title = getString(R.string.settings_dl_wifi),
            subtitle = getString(R.string.settings_dl_wifi_sub),
            initialChecked = prefs.downloadWifiOnly
        ) { checked -> prefs.downloadWifiOnly = checked }

        val storageFormatted = Formatter.formatFileSize(this, downloadManager.getTotalStorageBytes())
        addClickRow(
            iconRes = R.drawable.ic_download,
            title = getString(R.string.settings_dl_manage),
            subtitle = getString(R.string.download_storage_format, storageFormatted)
        ) {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }

        // 6. Privacy & History
        addSectionHeader(getString(R.string.settings_section_privacy))
        addClickRow(
            iconRes = R.drawable.ic_delete,
            title = getString(R.string.settings_erase_search),
            subtitle = getString(R.string.settings_erase_search_sub)
        ) { confirmEraseSearchHistory() }

        addClickRow(
            iconRes = R.drawable.ic_history,
            title = getString(R.string.settings_clear_cache),
            subtitle = getString(R.string.settings_clear_cache_sub)
        ) { showClearCacheDialog() }

        addClickRow(
            iconRes = R.drawable.ic_account,
            title = getString(R.string.settings_google_history),
            subtitle = getString(R.string.settings_google_history_sub)
        ) { openInMainWebView("https://myactivity.google.com/product/youtube/search") }

        // 7. YouTube Native Settings
        addSectionHeader(getString(R.string.settings_section_yt_native))
        addClickRow(
            iconRes = R.drawable.ic_account,
            title = getString(R.string.settings_yt_account),
            subtitle = getString(R.string.settings_yt_account_sub)
        ) { openInMainWebView("https://m.youtube.com/account") }

        addClickRow(
            iconRes = R.drawable.ic_settings,
            title = getString(R.string.settings_yt_web_prefs),
            subtitle = getString(R.string.settings_yt_web_prefs_sub)
        ) { openInMainWebView("https://m.youtube.com/select_site") }
    }

    private fun addSectionHeader(title: String) {
        val header = ItemSettingsHeaderBinding.inflate(
            LayoutInflater.from(this),
            binding.settingsListContainer,
            false
        )
        header.tvSectionTitle.text = title
        binding.settingsListContainer.addView(header.root)
    }

    private fun addClickRow(iconRes: Int, title: String, subtitle: String, onClick: () -> Unit) {
        val row = ItemSettingsRowBinding.inflate(
            LayoutInflater.from(this),
            binding.settingsListContainer,
            false
        )
        row.ivRowIcon.setImageResource(iconRes)
        row.tvRowTitle.text = title
        row.tvRowSubtitle.text = subtitle
        row.root.setOnClickListener { onClick() }
        binding.settingsListContainer.addView(row.root)
    }

    private fun addSwitchRow(
        iconRes: Int,
        title: String,
        subtitle: String,
        initialChecked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val row = ItemSettingsSwitchBinding.inflate(
            LayoutInflater.from(this),
            binding.settingsListContainer,
            false
        )
        row.ivSwitchIcon.setImageResource(iconRes)
        row.tvSwitchTitle.text = title
        row.tvSwitchSubtitle.text = subtitle
        row.switchControl.isChecked = initialChecked
        row.switchControl.setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        row.root.setOnClickListener {
            row.switchControl.isChecked = !row.switchControl.isChecked
        }
        binding.settingsListContainer.addView(row.root)
    }

    private fun showThemeDialog() {
        val labels = arrayOf("System default", "Dark (#0F0F0F)", "Light (#FFFFFF)")
        val values = arrayOf(PrefsManager.THEME_SYSTEM, PrefsManager.THEME_DARK, PrefsManager.THEME_LIGHT)
        val currentIdx = values.indexOf(prefs.themeMode).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_theme)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.themeMode = values[which]
                prefs.applyThemeMode()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDefaultQualityDialog() {
        val options = arrayOf("Auto", "360p", "480p", "720p", "1080p")
        val currentIdx = options.indexOf(prefs.defaultQuality).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_default_quality)
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                prefs.defaultQuality = options[which]
                dialog.dismiss()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPlaybackSpeedDialog() {
        val labels = arrayOf("0.5x", "0.75x", "1.0x (Normal)", "1.25x", "1.5x", "2.0x")
        val values = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val currentIdx = values.indexOfFirst { it == prefs.playbackSpeed }.coerceAtLeast(2)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_playback_speed)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.playbackSpeed = values[which]
                dialog.dismiss()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDefaultZoomDialog() {
        val labels = arrayOf(getString(R.string.zoom_fit), getString(R.string.zoom_fill))
        val values = arrayOf(PrefsManager.ZOOM_FIT, PrefsManager.ZOOM_FILL)
        val currentIdx = values.indexOf(prefs.defaultZoomMode).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_default_zoom)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.defaultZoomMode = values[which]
                dialog.dismiss()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showMaxZoomDialog() {
        val labels = arrayOf("150%", "200%", "300%")
        val values = intArrayOf(150, 200, 300)
        val currentIdx = values.indexOfFirst { it == prefs.maxZoomPercent }.coerceAtLeast(2)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_max_zoom)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.maxZoomPercent = values[which]
                dialog.dismiss()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showVolumeBoostDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }
        val slider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 200f
            stepSize = 5f
            value = prefs.volumeBoostPercent.toFloat().coerceIn(0f, 200f)
        }
        container.addView(slider)

        MaterialAlertDialogBuilder(this)
            .setTitle("${getString(R.string.settings_volume_boost)} (0%–200%)")
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.volumeBoostPercent = slider.value.toInt()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showCustomRulesDialog() {
        val input = EditText(this).apply {
            setText(prefs.customBlockRules)
            hint = "ads.example.com\n/tracking\\.js$/"
            minLines = 4
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_custom_rules)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.customBlockRules = input.text?.toString().orEmpty()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDownloadQualityDialog() {
        val options = arrayOf("360p", "720p", "1080p")
        val currentIdx = options.indexOf(prefs.downloadQuality).coerceAtLeast(1)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_dl_quality)
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                prefs.downloadQuality = options[which]
                dialog.dismiss()
                buildSettingsRows()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmEraseSearchHistory() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.erase_search_confirm_title)
            .setMessage(R.string.erase_search_confirm_msg)
            .setPositiveButton(R.string.erase_confirm_btn) { _, _ ->
                prefs.clearSearchHistory()
                @Suppress("DEPRECATION")
                WebViewDatabase.getInstance(this).clearFormData()
                Toast.makeText(this, R.string.search_history_erased, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.open_google_history_btn) { _, _ ->
                openInMainWebView("https://myactivity.google.com/product/youtube/search")
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showClearCacheDialog() {
        val options = arrayOf("Clear WebView Cache only", "Clear Cache & Sign-out Cookies")
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_clear_cache)
            .setItems(options) { _, which ->
                WebView(this).apply {
                    clearCache(true)
                    clearHistory()
                    destroy()
                }
                if (which == 1) {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
                Toast.makeText(this, R.string.ok, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openInMainWebView(url: String) {
        val data = Intent().putExtra(MainActivity.EXTRA_LOAD_URL, url)
        setResult(RESULT_OK, data)
        finish()
    }
}

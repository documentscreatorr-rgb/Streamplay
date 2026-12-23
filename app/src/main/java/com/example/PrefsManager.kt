package com.example

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "streamplay_prefs")

class PrefsManager(context: Context) {
    private val appContext = context.applicationContext
    private val syncPrefs = appContext.getSharedPreferences("streamplay_sync_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_DARK = "dark"
        const val THEME_LIGHT = "light"

        const val ZOOM_FIT = "fit"
        const val ZOOM_FILL = "fill"

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AUTO_PLAY = booleanPreferencesKey("auto_play")
        private val KEY_DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        private val KEY_PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        private val KEY_HIDE_SHORTS = booleanPreferencesKey("hide_shorts")
        private val KEY_SUBS_CENTER = booleanPreferencesKey("subs_center")
        private val KEY_DEFAULT_ZOOM = stringPreferencesKey("default_zoom")
        private val KEY_MAX_ZOOM = intPreferencesKey("max_zoom")
        private val KEY_VOLUME_BOOST = intPreferencesKey("volume_boost")
        private val KEY_AUTO_PIP = booleanPreferencesKey("auto_pip")
        private val KEY_ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
        private val KEY_COSMETIC_FILTER = booleanPreferencesKey("cosmetic_filter")
        private val KEY_CUSTOM_RULES = stringPreferencesKey("custom_rules")
        private val KEY_DL_QUALITY = stringPreferencesKey("dl_quality")
        private val KEY_DL_WIFI_ONLY = booleanPreferencesKey("dl_wifi_only")
        private val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history")
        private val KEY_DOWNLOADS_JSON = stringPreferencesKey("downloads_json")
        private val KEY_BLOCKED_ADS = intPreferencesKey("blocked_ads")

        @Volatile
        private var instance: PrefsManager? = null

        fun getInstance(context: Context): PrefsManager {
            return instance ?: synchronized(this) {
                instance ?: PrefsManager(context).also { instance = it }
            }
        }
    }

    var themeMode: String
        get() = syncPrefs.getString("theme_mode", THEME_DARK) ?: THEME_DARK
        set(value) {
            syncPrefs.edit().putString("theme_mode", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_THEME_MODE] = value } }
        }

    var autoPlay: Boolean
        get() = syncPrefs.getBoolean("auto_play", true)
        set(value) {
            syncPrefs.edit().putBoolean("auto_play", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_AUTO_PLAY] = value } }
        }

    var defaultQuality: String
        get() = syncPrefs.getString("default_quality", "720p") ?: "720p"
        set(value) {
            syncPrefs.edit().putString("default_quality", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_DEFAULT_QUALITY] = value } }
        }

    var playbackSpeed: Float
        get() = syncPrefs.getFloat("playback_speed", 1.0f)
        set(value) {
            syncPrefs.edit().putFloat("playback_speed", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_PLAYBACK_SPEED] = value } }
        }

    var hideShorts: Boolean
        get() = syncPrefs.getBoolean("hide_shorts", false)
        set(value) {
            syncPrefs.edit().putBoolean("hide_shorts", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_HIDE_SHORTS] = value } }
        }

    var subscriptionsInCenterNav: Boolean
        get() = syncPrefs.getBoolean("subs_center", true)
        set(value) {
            syncPrefs.edit().putBoolean("subs_center", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_SUBS_CENTER] = value } }
        }

    var defaultZoomMode: String
        get() = syncPrefs.getString("default_zoom", ZOOM_FIT) ?: ZOOM_FIT
        set(value) {
            syncPrefs.edit().putString("default_zoom", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_DEFAULT_ZOOM] = value } }
        }

    var maxZoomPercent: Int
        get() = syncPrefs.getInt("max_zoom", 300)
        set(value) {
            val clamped = value.coerceIn(150, 300)
            syncPrefs.edit().putInt("max_zoom", clamped).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_MAX_ZOOM] = clamped } }
        }

    var volumeBoostPercent: Int
        get() = syncPrefs.getInt("volume_boost", 100)
        set(value) {
            val clamped = value.coerceIn(0, 200)
            syncPrefs.edit().putInt("volume_boost", clamped).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_VOLUME_BOOST] = clamped } }
        }

    var autoPip: Boolean
        get() = syncPrefs.getBoolean("auto_pip", true)
        set(value) {
            syncPrefs.edit().putBoolean("auto_pip", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_AUTO_PIP] = value } }
        }

    var adBlockEnabled: Boolean
        get() = syncPrefs.getBoolean("adblock_enabled", true)
        set(value) {
            syncPrefs.edit().putBoolean("adblock_enabled", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_ADBLOCK_ENABLED] = value } }
        }

    var cosmeticFilteringEnabled: Boolean
        get() = syncPrefs.getBoolean("cosmetic_filter", true)
        set(value) {
            syncPrefs.edit().putBoolean("cosmetic_filter", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_COSMETIC_FILTER] = value } }
        }

    var customBlockRules: String
        get() = syncPrefs.getString("custom_rules", "") ?: ""
        set(value) {
            syncPrefs.edit().putString("custom_rules", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_CUSTOM_RULES] = value } }
        }

    var downloadQuality: String
        get() = syncPrefs.getString("dl_quality", "720p") ?: "720p"
        set(value) {
            syncPrefs.edit().putString("dl_quality", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_DL_QUALITY] = value } }
        }

    var downloadWifiOnly: Boolean
        get() = syncPrefs.getBoolean("dl_wifi_only", true)
        set(value) {
            syncPrefs.edit().putBoolean("dl_wifi_only", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_DL_WIFI_ONLY] = value } }
        }

    var blockedAdsCount: Int
        get() = syncPrefs.getInt("blocked_ads", 0)
        set(value) {
            syncPrefs.edit().putInt("blocked_ads", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_BLOCKED_ADS] = value } }
        }

    fun incrementBlockedAdsCount() {
        val next = blockedAdsCount + 1
        syncPrefs.edit().putInt("blocked_ads", next).apply()
    }

    fun getSearchHistory(): List<String> {
        val raw = syncPrefs.getString("search_history", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i)
                    if (item.isNotBlank()) add(item)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addSearchQuery(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val current = getSearchHistory().toMutableList()
        current.removeAll { it.equals(cleaned, ignoreCase = true) }
        current.add(0, cleaned)
        val trimmed = current.take(15)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        val json = arr.toString()
        syncPrefs.edit().putString("search_history", json).apply()
        scope.launch { appContext.dataStore.edit { it[KEY_SEARCH_HISTORY] = json } }
    }

    fun clearSearchHistory() {
        syncPrefs.edit().putString("search_history", "[]").apply()
        scope.launch { appContext.dataStore.edit { it[KEY_SEARCH_HISTORY] = "[]" } }
    }

    var downloadsJson: String
        get() = syncPrefs.getString("downloads_json", "[]") ?: "[]"
        set(value) {
            syncPrefs.edit().putString("downloads_json", value).apply()
            scope.launch { appContext.dataStore.edit { it[KEY_DOWNLOADS_JSON] = value } }
        }

    val themeFlow: Flow<String> = appContext.dataStore.data.map { it[KEY_THEME_MODE] ?: themeMode }

    fun applyThemeMode() {
        when (themeMode) {
            THEME_DARK -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            THEME_LIGHT -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }
}

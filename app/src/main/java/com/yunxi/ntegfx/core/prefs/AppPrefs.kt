package com.yunxi.ntegfx.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.AzurResolutionOptions
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.PetitResolutionOptions
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeStyle { MD3, AURORA }

/** 强调色：DEFAULT 表示跟随主题自身的品牌色（极光紫）。 */
enum class AccentColor { DEFAULT, BLUE, GREEN, PURPLE, ORANGE }

enum class DarkMode { SYSTEM, LIGHT, DARK }

enum class Language { SYSTEM, ZH, EN }

const val DEFAULT_API_BASE_URL = ""

data class AppSettings(
    val themeStyle: ThemeStyle = ThemeStyle.AURORA,
    val accentColor: AccentColor = AccentColor.DEFAULT,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val language: Language = Language.SYSTEM,
    val skipCountdown: Boolean = false,
    val lastUpdateCheck: Long = 0L,
    val selectedChannel: Channel = Channel.OFFICIAL,
    val endfieldRegion: EndfieldRegion = EndfieldRegion.OFFICIAL,
    val azurRegion: AzurRegion = AzurRegion.OFFICIAL,
    val azurFps: Int = AzurFpsOptions.DEFAULT,
    /** 蓝色星原帧率总开关；关闭时模块完全不碰帧率。 */
    val azurFpsEnabled: Boolean = false,
    /** 蓝色星原渲染分辨率增强开关。 */
    val azurResolutionBoost: Boolean = false,
    /** 蓝色星原目标渲染高度：1080 / 1440 / 2160。 */
    val azurResolutionHeight: Int = AzurResolutionOptions.DEFAULT,
    val petitRegion: PetitRegion = PetitRegion.OFFICIAL,
    val petitFps: Int = PetitFpsOptions.DEFAULT,
    /** 星布谷地帧率总开关；关闭时不写帧率，模块恢复原帧率。 */
    val petitFpsEnabled: Boolean = false,
    /** 选了 60 帧但游戏当时在运行：下次启动/游戏退出后补写 PlayerPrefs。 */
    val petitPending60: Boolean = false,
    /** 星布谷地渲染分辨率增强开关。 */
    val petitResolutionBoost: Boolean = false,
    /** 星布谷地渲染目标高度：1080 / 1440 / 2160 / 0=设备原生。 */
    val petitResolutionHeight: Int = PetitResolutionOptions.DEFAULT,
    val apiBaseUrl: String = DEFAULT_API_BASE_URL,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nte_gfx_settings")

class AppPrefs(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_style")
        val ACCENT = stringPreferencesKey("accent_color")
        val DARK = stringPreferencesKey("dark_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val LANGUAGE = stringPreferencesKey("language")

        /** 看完引导时记录的版本号，用于「指定版本强制重看」。 */
            val SKIP_COUNTDOWN = booleanPreferencesKey("skip_countdown")
        val LAST_UPDATE = longPreferencesKey("last_update_check")
        val CHANNEL = stringPreferencesKey("selected_channel")
        val ENDFIELD_REGION = stringPreferencesKey("endfield_region")
        val AZUR_REGION = stringPreferencesKey("azur_region")
        val AZUR_FPS = stringPreferencesKey("azur_fps")
        val AZUR_FPS_ENABLED = booleanPreferencesKey("azur_fps_enabled")
        val AZUR_RESOLUTION_BOOST = booleanPreferencesKey("azur_resolution_boost")
        val AZUR_RESOLUTION_HEIGHT = stringPreferencesKey("azur_resolution_height")
        val PETIT_REGION = stringPreferencesKey("petit_region")
        val PETIT_FPS = stringPreferencesKey("petit_fps")
        val PETIT_FPS_ENABLED = booleanPreferencesKey("petit_fps_enabled")
        val PETIT_PENDING60 = booleanPreferencesKey("petit_pending60")
        val PETIT_RESOLUTION_BOOST = booleanPreferencesKey("petit_resolution_boost")
        val PETIT_RESOLUTION_HEIGHT = stringPreferencesKey("petit_resolution_height")
        val API = stringPreferencesKey("api_base_url")
        val DEVICE_UID = stringPreferencesKey("device_uid")
        val SEEN_ANNOUNCEMENT = stringPreferencesKey("seen_announcement_id")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            themeStyle = runCatching { ThemeStyle.valueOf(prefs[Keys.THEME] ?: "") }.getOrDefault(ThemeStyle.AURORA),
            accentColor = runCatching { AccentColor.valueOf(prefs[Keys.ACCENT] ?: "") }.getOrDefault(AccentColor.DEFAULT),
            darkMode = runCatching { DarkMode.valueOf(prefs[Keys.DARK] ?: "") }.getOrDefault(DarkMode.SYSTEM),
            dynamicColor = prefs[Keys.DYNAMIC] ?: true,
            language = runCatching { Language.valueOf(prefs[Keys.LANGUAGE] ?: "") }.getOrDefault(Language.SYSTEM),
            skipCountdown = prefs[Keys.SKIP_COUNTDOWN] ?: false,
            lastUpdateCheck = prefs[Keys.LAST_UPDATE] ?: 0L,
            selectedChannel = runCatching { Channel.valueOf(prefs[Keys.CHANNEL] ?: "") }.getOrDefault(Channel.OFFICIAL),
            endfieldRegion = EndfieldRegion.entries.firstOrNull { it.name == prefs[Keys.ENDFIELD_REGION] }
                ?: EndfieldRegion.OFFICIAL,
            azurRegion = runCatching { AzurRegion.valueOf(prefs[Keys.AZUR_REGION] ?: "") }
                .getOrDefault(AzurRegion.OFFICIAL),
            azurFps = prefs[Keys.AZUR_FPS]?.toIntOrNull()
                .takeIf { AzurFpsOptions.isValid(it) } ?: AzurFpsOptions.DEFAULT,
            azurFpsEnabled = prefs[Keys.AZUR_FPS_ENABLED] ?: false,
            azurResolutionBoost = prefs[Keys.AZUR_RESOLUTION_BOOST] ?: false,
            azurResolutionHeight = prefs[Keys.AZUR_RESOLUTION_HEIGHT]?.toIntOrNull()
                .takeIf { AzurResolutionOptions.isValid(it) } ?: AzurResolutionOptions.DEFAULT,
            petitRegion = runCatching { PetitRegion.valueOf(prefs[Keys.PETIT_REGION] ?: "") }
                .getOrDefault(PetitRegion.OFFICIAL),
            petitFps = prefs[Keys.PETIT_FPS]?.toIntOrNull()
                .takeIf { PetitFpsOptions.isValid(it) } ?: PetitFpsOptions.DEFAULT,
            petitFpsEnabled = prefs[Keys.PETIT_FPS_ENABLED] ?: false,
            petitPending60 = prefs[Keys.PETIT_PENDING60] ?: false,
            petitResolutionBoost = prefs[Keys.PETIT_RESOLUTION_BOOST] ?: false,
            petitResolutionHeight = prefs[Keys.PETIT_RESOLUTION_HEIGHT]?.toIntOrNull()
                .takeIf { PetitResolutionOptions.isValid(it) } ?: PetitResolutionOptions.DEFAULT,
            apiBaseUrl = prefs[Keys.API]?.takeIf { it.isNotBlank() } ?: DEFAULT_API_BASE_URL,
        )
    }

    suspend fun setTheme(style: ThemeStyle) = edit { it[Keys.THEME] = style.name }

    suspend fun setAccent(accent: AccentColor) = edit { it[Keys.ACCENT] = accent.name }

    suspend fun setDarkMode(mode: DarkMode) = edit { it[Keys.DARK] = mode.name }

    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC] = enabled }

    suspend fun setLanguage(language: Language) = edit { it[Keys.LANGUAGE] = language.name }


    /** 引导看完时记录版本号；配合 [BuildConfig] 实现「只有某个版本强制重看」。 */


    suspend fun setSkipCountdown(skip: Boolean) = edit { it[Keys.SKIP_COUNTDOWN] = skip }

    suspend fun setLastUpdateCheck(time: Long) = edit { it[Keys.LAST_UPDATE] = time }

    suspend fun setChannel(channel: Channel) = edit { it[Keys.CHANNEL] = channel.name }

    suspend fun selectEndfield(region: EndfieldRegion) = edit {
        it[Keys.CHANNEL] = Channel.ENDFIELD.name
        it[Keys.ENDFIELD_REGION] = region.name
    }

    suspend fun setAzurRegion(region: AzurRegion) = edit { it[Keys.AZUR_REGION] = region.name }

    suspend fun setAzurFps(fps: Int) = edit { it[Keys.AZUR_FPS] = fps.toString() }

    suspend fun setAzurFpsEnabled(enabled: Boolean) = edit { it[Keys.AZUR_FPS_ENABLED] = enabled }

    suspend fun setAzurResolutionBoost(enabled: Boolean) =
        edit { it[Keys.AZUR_RESOLUTION_BOOST] = enabled }

    suspend fun setAzurResolutionHeight(height: Int) =
        edit { it[Keys.AZUR_RESOLUTION_HEIGHT] = height.toString() }

    suspend fun setPetitRegion(region: PetitRegion) = edit { it[Keys.PETIT_REGION] = region.name }

    suspend fun setPetitFps(fps: Int) = edit { it[Keys.PETIT_FPS] = fps.toString() }

    suspend fun setPetitFpsEnabled(enabled: Boolean) =
        edit { it[Keys.PETIT_FPS_ENABLED] = enabled }

    suspend fun setPetitPending60(pending: Boolean) = edit { it[Keys.PETIT_PENDING60] = pending }

    suspend fun setPetitResolutionBoost(enabled: Boolean) =
        edit { it[Keys.PETIT_RESOLUTION_BOOST] = enabled }

    suspend fun setPetitResolutionHeight(height: Int) =
        edit { it[Keys.PETIT_RESOLUTION_HEIGHT] = height.toString() }

    suspend fun setApiBaseUrl(url: String) = edit { it[Keys.API] = url }

    /** 稳定设备标识：首次生成后持久化，用于公告送达回执与匿名遥测去重。 */
    /**
     * 设备标识。
     *
     * 用 ANDROID_ID 派生而非随机 UUID：随机值存在 DataStore 里，卸载即丢失，
     * 导致同一台设备在后台被算成两台。ANDROID_ID 在 Android 8+ 按
     * 「设备 + 应用签名 + 用户」生成，卸载重装、覆盖升级都不变。
     *
     * 不上报原始值，只上报 SHA-256 前 32 位十六进制，并加固定前缀做域隔离。
     * 取不到时退回随机 UUID（仅作兜底，这类设备的活跃统计仍会断层）。
     */
    @Volatile
    private var cachedUid: String? = null

    suspend fun deviceUid(): String {
        cachedUid?.let { return it }
        val result = resolveUid()
        cachedUid = result
        return result
    }

    private suspend fun resolveUid(): String {
        val androidId = runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull()
        // 9774d56d682e549c 是旧版系统的已知错误常量，不能当标识用
        if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            return digestUid("ntegfx:$androidId")
        }
        context.dataStore.data.first()[Keys.DEVICE_UID]?.let { if (it.isNotBlank()) return it }
        val fresh = UUID.randomUUID().toString()
        edit { it[Keys.DEVICE_UID] = fresh }
        return fresh
    }

    /** 已读公告 ID：持久化后同一条公告只弹一次，重启不再打扰。 */
    suspend fun seenAnnouncementId(): String? =
        context.dataStore.data.first()[Keys.SEEN_ANNOUNCEMENT]

    suspend fun markAnnouncementSeen(id: String) {
        edit { it[Keys.SEEN_ANNOUNCEMENT] = id }
    }

    private fun digestUid(raw: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}

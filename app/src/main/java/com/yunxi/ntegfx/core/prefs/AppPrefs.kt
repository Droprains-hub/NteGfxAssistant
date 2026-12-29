package com.yunxi.ntegfx.core.prefs

import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.ZenlessRegion
import com.yunxi.ntegfx.data.StarRailRegion
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.AzurResolutionOptions
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.PetitResolutionOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeStyle { MD3, AURORA }

/** 强调色：DEFAULT 表示跟随主题自身的品牌色（极光紫）。 */
enum class AccentColor { DEFAULT, BLUE, GREEN, PURPLE, ORANGE }

enum class DarkMode { SYSTEM, LIGHT, DARK }

enum class Language { SYSTEM, ZH, EN, KAOMOJI }

data class AppSettings(
    val themeStyle: ThemeStyle = ThemeStyle.AURORA,
    val accentColor: AccentColor = AccentColor.DEFAULT,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val language: Language = Language.SYSTEM,
    val skipCountdown: Boolean = false,
    val gameServers: Map<ChannelKind, String> = emptyMap(),
    val azurFps: Int = AzurFpsOptions.DEFAULT,
    /** 蓝色星原帧率总开关；关闭时模块完全不碰帧率。 */
    val azurFpsEnabled: Boolean = false,
    /** 蓝色星原渲染分辨率增强开关。 */
    val azurResolutionBoost: Boolean = false,
    /** 蓝色星原目标渲染高度：1080 / 1440 / 2160。 */
    val azurResolutionHeight: Int = AzurResolutionOptions.DEFAULT,
    val petitFps: Int = PetitFpsOptions.DEFAULT,
    /** 星布谷地帧率总开关；关闭时不写帧率，模块恢复原帧率。 */
    val petitFpsEnabled: Boolean = false,
    /** 选了 60 帧但游戏当时在运行：下次启动/游戏退出后补写 PlayerPrefs。 */
    val petitPending60: Boolean = false,
    /** 星布谷地渲染分辨率增强开关。 */
    val petitResolutionBoost: Boolean = false,
    /** 星布谷地渲染目标高度：1080 / 1440 / 2160 / 0=设备原生。 */
    val petitResolutionHeight: Int = PetitResolutionOptions.DEFAULT,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nte_gfx_settings")

class AppPrefs(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_style")
        val ACCENT = stringPreferencesKey("accent_color")
        val DARK = stringPreferencesKey("dark_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val LANGUAGE = stringPreferencesKey("language")

        val SKIP_COUNTDOWN = booleanPreferencesKey("skip_countdown")
        val READ_RELEASE = intPreferencesKey("read_release")
        val CHANNEL = stringPreferencesKey("selected_channel")
        val NTE_SERVER = stringPreferencesKey("nte_server")
        val GENSHIN_REGION = stringPreferencesKey("genshin_region")
        val STAR_RAIL_REGION = stringPreferencesKey("star_rail_region")
        val ZZZ_REGION = stringPreferencesKey("zenless_region")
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
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            themeStyle = runCatching { ThemeStyle.valueOf(prefs[Keys.THEME] ?: "") }.getOrDefault(ThemeStyle.AURORA),
            accentColor = runCatching { AccentColor.valueOf(prefs[Keys.ACCENT] ?: "") }.getOrDefault(AccentColor.DEFAULT),
            darkMode = runCatching { DarkMode.valueOf(prefs[Keys.DARK] ?: "") }.getOrDefault(DarkMode.SYSTEM),
            dynamicColor = prefs[Keys.DYNAMIC] ?: true,
            language = runCatching { Language.valueOf(prefs[Keys.LANGUAGE] ?: "") }.getOrDefault(Language.SYSTEM),
            skipCountdown = prefs[Keys.SKIP_COUNTDOWN] ?: false,
            gameServers = readGameServers(prefs),
            azurFps = prefs[Keys.AZUR_FPS]?.toIntOrNull()
                .takeIf { AzurFpsOptions.isValid(it) } ?: AzurFpsOptions.DEFAULT,
            azurFpsEnabled = prefs[Keys.AZUR_FPS_ENABLED] ?: false,
            azurResolutionBoost = prefs[Keys.AZUR_RESOLUTION_BOOST] ?: false,
            azurResolutionHeight = prefs[Keys.AZUR_RESOLUTION_HEIGHT]?.toIntOrNull()
                .takeIf { AzurResolutionOptions.isValid(it) } ?: AzurResolutionOptions.DEFAULT,
            petitFps = prefs[Keys.PETIT_FPS]?.toIntOrNull()
                .takeIf { PetitFpsOptions.isValid(it) } ?: PetitFpsOptions.DEFAULT,
            petitFpsEnabled = prefs[Keys.PETIT_FPS_ENABLED] ?: false,
            petitPending60 = prefs[Keys.PETIT_PENDING60] ?: false,
            petitResolutionBoost = prefs[Keys.PETIT_RESOLUTION_BOOST] ?: false,
            petitResolutionHeight = prefs[Keys.PETIT_RESOLUTION_HEIGHT]?.toIntOrNull()
                .takeIf { PetitResolutionOptions.isValid(it) } ?: PetitResolutionOptions.DEFAULT,
        )
    }

    suspend fun setTheme(style: ThemeStyle) = edit { it[Keys.THEME] = style.name }

    suspend fun setAccent(accent: AccentColor) = edit { it[Keys.ACCENT] = accent.name }

    suspend fun setDarkMode(mode: DarkMode) = edit { it[Keys.DARK] = mode.name }

    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC] = enabled }

    suspend fun setLanguage(language: Language) = edit { it[Keys.LANGUAGE] = language.name }

    suspend fun setSkipCountdown(skip: Boolean) = edit { it[Keys.SKIP_COUNTDOWN] = skip }

    suspend fun readReleaseCode() = context.dataStore.data.first()[Keys.READ_RELEASE]

    suspend fun markReleaseRead(code: Int) = edit { it[Keys.READ_RELEASE] = code }

    private fun readGameServers(prefs: Preferences): Map<ChannelKind, String> = buildMap {
        val nte = prefs[Keys.NTE_SERVER] ?: prefs[Keys.CHANNEL]
        Channel.entries.firstOrNull { it.supportedNte && it.name == nte }?.let { put(it.kind, it.pkg) }
        AzurRegion.entries.firstOrNull { it.name == prefs[Keys.AZUR_REGION] }
            ?.let { put(ChannelKind.UNITY_FPS, it.pkg) }
        PetitRegion.entries.firstOrNull { it.name == prefs[Keys.PETIT_REGION] }
            ?.let { put(ChannelKind.UNITY_PREFS, it.pkg) }
        GenshinRegion.saved(prefs[Keys.GENSHIN_REGION])?.let { put(ChannelKind.GENSHIN, it.pkg) }
        StarRailRegion.saved(prefs[Keys.STAR_RAIL_REGION])?.let { put(ChannelKind.STAR_RAIL, it.pkg) }
        if (prefs[Keys.ZZZ_REGION] == ZenlessRegion.pkg) put(ChannelKind.ZZZ, ZenlessRegion.pkg)
        EndfieldRegion.entries.firstOrNull { it.name == prefs[Keys.ENDFIELD_REGION] }
            ?.let { put(ChannelKind.ENDFIELD, it.pkg) }
    }

    suspend fun rememberGameServer(kind: ChannelKind, serverName: String) = edit {
        val key = when (kind) {
            ChannelKind.UE_INI -> Keys.NTE_SERVER
            ChannelKind.UNITY_FPS -> Keys.AZUR_REGION
            ChannelKind.UNITY_PREFS -> Keys.PETIT_REGION
            ChannelKind.ENDFIELD -> Keys.ENDFIELD_REGION
            ChannelKind.GENSHIN -> Keys.GENSHIN_REGION
            ChannelKind.STAR_RAIL -> Keys.STAR_RAIL_REGION
            ChannelKind.ZZZ -> Keys.ZZZ_REGION
        }
        it[key] = serverName
    }


    suspend fun setAzurFps(fps: Int) = edit { it[Keys.AZUR_FPS] = fps.toString() }

    suspend fun setAzurFpsEnabled(enabled: Boolean) = edit { it[Keys.AZUR_FPS_ENABLED] = enabled }

    suspend fun setAzurResolutionBoost(enabled: Boolean) =
        edit { it[Keys.AZUR_RESOLUTION_BOOST] = enabled }

    suspend fun setAzurResolutionHeight(height: Int) =
        edit { it[Keys.AZUR_RESOLUTION_HEIGHT] = height.toString() }


    suspend fun setPetitFps(fps: Int) = edit { it[Keys.PETIT_FPS] = fps.toString() }

    suspend fun setPetitFpsEnabled(enabled: Boolean) =
        edit { it[Keys.PETIT_FPS_ENABLED] = enabled }

    suspend fun setPetitPending60(pending: Boolean) = edit { it[Keys.PETIT_PENDING60] = pending }

    suspend fun setPetitResolutionBoost(enabled: Boolean) =
        edit { it[Keys.PETIT_RESOLUTION_BOOST] = enabled }

    suspend fun setPetitResolutionHeight(height: Int) =
        edit { it[Keys.PETIT_RESOLUTION_HEIGHT] = height.toString() }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}

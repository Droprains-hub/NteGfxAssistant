package com.yunxi.ntegfx.wuwa

import com.yunxi.ntegfx.data.GameVersionNotice
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.*

internal data class WuwaOptions(
    // The persisted "force" switch controls only Group.ADVANCED.
    val force: Boolean = false,
    val limit: Boolean = false,
    val frameOverride: Boolean = false,
    val fps: Int = 120,
    val antiFade: Boolean = false,
    val values: Map<String, String> = emptyMap(),
    val hideUid: Boolean = false,
    val loginMusicEnabled: Boolean = false,
    val loginTrack: LoginMusic.Track = LoginMusic.Track.SAVING_LIGHT,
    val customId: String? = null,
    val loginRoles: Boolean = false,
    val loadingBackground: String? = null,
    val firstPerson: Boolean = false,
    val iunoMod: Boolean = false,
    val pc: List<PcSelection> = emptyList(),
    val menu120: Boolean = false,
    val qualityMenu: Boolean = false,
    val resolutionBoost: Int = 0,
    val plotEnabled: Boolean = false,
    val plotUnlimited: Boolean = false,
    val effectEnabled: Boolean = false,
    val effectUnlimited: Boolean = false,
) {
    init {
        require(!menu120 || !frameOverride) { "Conflicting frame rate modes" }
    }

    val precisionAvailable get() = resolutionBoost != 0
    val reflectionTier: Int get() = tierFor(QualityParameter.COMBINED_REFLECTION)
    fun tierFor(selector: String): Int = when (values[selector]) {
        "1" -> 1
        "2" -> 2
        "3" -> 3
        else -> 0
    }
    val detailLevels: String get() = QualityParameter.DETAIL_SELECTORS.joinToString("") { tierFor(it).toString() }

    // A return from the game updates only unedited rows. Keep other draft changes
    // intact, including a pending selection made before the first full Apply.
    fun withDetailLevels(levels: String?, baseline: WuwaOptions = this, edited: Int = -1): WuwaOptions {
        if (levels == null || !WuwaDetails.valid(levels)) return this
        val next = values.toMutableMap()
        QualityParameter.DETAIL_SELECTORS.forEachIndexed { slot, key ->
            if (slot == edited || values[key] == baseline.values[key]) {
                if (levels[slot] == '0') next.remove(key) else next[key] = levels[slot].toString()
            }
        }
        return copy(values = next)
    }

    // Both former strengths enable the in-game control. Preserve the old value
    // until the game can use it as its initial selection on first launch.
    val distanceSelected get() = when (values[QualityParameter.RENDER_DISTANCE]) {
        "1", "2" -> true
        else -> false
    }
    val distanceEnabled get() = force && distanceSelected
    val legacyHighest get() = values[QualityParameter.RENDER_DISTANCE] == "2"
    val plotFps: Int? get() = when {
        !plotEnabled -> null
        plotUnlimited -> 0
        else -> 60
    }
    val effectFps: Int? get() = when {
        !effectEnabled -> null
        effectUnlimited -> 0
        else -> 60
    }
    val active get() = needsPayload
    val needsPayload get() = force || resolutionBoost != 0 || frameOverride || menu120 || qualityMenu || plotEnabled || effectEnabled || antiFade ||
        hideUid || loginMusicEnabled || loginRoles || loadingBackground != null || firstPerson ||
        (GameServer.MODS_AVAILABLE && iunoMod) || (values.isNotEmpty() && appliedGraphics().isNotEmpty())
    val effectiveAntiFade get() = antiFade && !firstPerson
    // Keep the legacy integer key compatible with previously saved configurations.
    val storedFade get() = if (antiFade) 2 else 0

    companion object {
        private val independentKeys = QualityParameter.ENTRIES
            .filter { it.group == QualityParameter.Group.PERFORMANCE || it.group == QualityParameter.Group.PICTURE }
            .flatMapTo(mutableSetOf()) { it.cvarKeys.asIterable() }

        fun antiFadeFromStored(mode: Int) = mode == 1 || mode == 2
    }
    val selectedMusic get() = loginTrack.takeIf { loginMusicEnabled }


    // The world camera can refresh effects without any advanced choices.
    // Starting the module or disabling its last feature still needs a full apply.
    fun onlyEffectRateChanged(previous: WuwaOptions, applied: Boolean) =
        applied && previous.needsPayload && needsPayload && this != previous &&
            copy(effectEnabled = previous.effectEnabled, effectUnlimited = previous.effectUnlimited) == previous

    fun withFrameMenu(on: Boolean) = copy(menu120 = on, frameOverride = !on && frameOverride)
    fun withFrameOverride(on: Boolean) = copy(frameOverride = on, menu120 = !on && menu120)

    // Off keeps the saved preference so trying either rate and returning to Off clears the draft.
    fun withPlotFps(fps: Int?, saved: WuwaOptions) = copy(
        plotEnabled = fps != null, plotUnlimited = if (fps == null) saved.plotUnlimited else fps == 0)
    fun withEffectFps(fps: Int?, saved: WuwaOptions) = copy(
        effectEnabled = fps != null, effectUnlimited = if (fps == null) saved.effectUnlimited else fps == 0)

    // Frame generation applies independently of both frame rate modes.
    fun appliedGraphics(renderDistanceSupported: Boolean = true): Map<String, String> {
        // Preserve hidden choices in preferences, never publish them when the section is off.
        val graphics = values.toMutableMap()
        if (!force) graphics.keys.retainAll(independentKeys)
        // Legacy presets store both values. Only the UE command line owns MCSF now.
        graphics.remove("r.MobileContentScaleFactor")
        // Preserve the original tier tuple for preference matching. Reflection quality
        // must not select the hardware ray tracing path, override all materials or
        // switch the global illumination pass and its render target size.
        graphics.remove("r.Water.SingleLayer.RTR")
        graphics.remove("r.Roughness.Max")
        graphics.remove("r.SSGI.Enable")
        graphics.remove("r.SSGI.HalfRes")
        if (!precisionAvailable) graphics.remove("r.ScreenPercentage")
        if (!force) return graphics
        if (renderDistanceSupported) graphics.remove("r.ViewDistanceScale")
        if (!renderDistanceSupported || !distanceEnabled)
            graphics.remove(QualityParameter.RENDER_DISTANCE)
        for (key in QualityParameter.DETAIL_SELECTORS) {
            if (!renderDistanceSupported || tierFor(key) == 0) graphics.remove(key)
        }
        // These integrations are specific to the same official Android 4.0 runtime.
        // Keep the two independent choices in the saved draft, never publish two
        // owners for the same CVar. Disabling the group restores the old choices.
        if (renderDistanceSupported && reflectionTier > 0) {
            for (key in listOf("reflection_quality", "terrain_reflection")) {
                QualityParameter.find(key).cvarKeys.forEach { graphics.remove(it) }
            }
            graphics.remove("r.SSR.Quality")
        } else {
            graphics.remove(QualityParameter.COMBINED_REFLECTION)
        }
        return graphics
    }

    fun update(entry: QualityParameter.Entry, replacement: Map<String, String>) =
        copy(values = (values - entry.cvarKeys.toSet()) + replacement)
}

internal class WuwaViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = QualityParameterStore(app.getSharedPreferences("wuwa_presets", Context.MODE_PRIVATE))
    private val permissions = PrivilegeManager(app)
    private val repo = ConfigRepository(app, permissions)
    private val library = LoginMusicLibrary(app.noBackupFilesDir.resolve("wuwa-login-music"))
    private val backgrounds get() = LoadingBackground(app, current)
    private var current = GameServer.CHINA_OFFICIAL
    private val settings get() = app.getSharedPreferences(current.settingsName, Context.MODE_PRIVATE)
    private val imports = GameServer.values().associateWith { PcImport(app, it) }
    private val pcFiles get() = imports.getValue(current)
    private var mods by mutableStateOf(PcModProfile(settings))
    var pcEffect by mutableStateOf<PcFx?>(null)
        private set
    var pcSource by mutableStateOf<PcSource?>(null)
        private set
    var songs by mutableStateOf(emptyList<ImportedSong>())
        private set
    private val drafts = mutableMapOf<GameServer, WuwaOptions>()
    var access by mutableStateOf(permissions.state)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    var english = false
    private fun t(zh: String, en: String) = if (english) en else zh
    var characters by mutableStateOf(emptyList<String>())
        private set
    val pcLibrary get() = mods.library
    private fun loadOptions() = WuwaOptions(
        settings.getBoolean("force", false), settings.getBoolean("limit", false),
        settings.getBoolean("fps_on", false), settings.getInt("fps", 120),
        WuwaOptions.antiFadeFromStored(settings.getInt("fade", 0)), store.load(current),
        settings.getBoolean("hide_uid", false),
        supportsLoginMedia(current) && settings.getBoolean("login_music_enabled",
            settings.getBoolean("saving_light", false)),
        LoginMusic.Track.fromCode(settings.getInt("login_track", 1)) ?: LoginMusic.Track.SAVING_LIGHT,
        settings.getString("login_custom_id", null),
        supportsLoginCustomization(current) && settings.getBoolean("login_roles", false),
        if (supportsLoginMedia(current)) settings.getString("loading_background", null) else null,
        supportsLoginCustomization(current) && settings.getBoolean("first_person", false),
        mods.enabled, mods.selection(),
        !settings.getBoolean("fps_on", false) && settings.getBoolean("menu120", false) && supportsFrameMenu(),
        settings.getBoolean("menu_quality", false) && supportsQualityMenu(),
        settings.getInt("resolution_boost_level", if (settings.getBoolean("resolution_boost", false)) 3 else 0).coerceIn(0, 3),
        plotEnabled = settings.getBoolean("plot_enabled", false) && supportsPlotFrameRate(),
        plotUnlimited = settings.getBoolean("plot_unlimited", false),
        effectEnabled = settings.getBoolean("effect_enabled", false) && supportsEffectFrameRate(),
        effectUnlimited = settings.getBoolean("effect_unlimited", false),
    )
    private var saved by mutableStateOf(loadOptions())
    var originals by mutableStateOf(pcFiles.originals.installed())
        private set
    fun removeOriginal(item:PcPgr.Edition)=operation(localImport=true) {
        check(item != PcPgr.Edition.LUCIA || !pcInUse(PcMods.lucia))
        withContext(Dispatchers.IO) { pcFiles.originals.remove(item) }
        originals=pcFiles.originals.installed()
        ""
    }
    var modsOpen by mutableStateOf(mods.open)
        private set
    fun pcCheck(item: PcSelection) = mods.checkFor(item)

    fun removePc(item: PcSelection) = operation {
        check(!pcInUse(item))
        mods.remove(item)
        withContext(Dispatchers.IO) { pcFiles.retain(*pcLibrary.map { it.id }.toTypedArray()) }
        ""
    }
    var applied by mutableStateOf(settings.getBoolean("module_applied", false))
        private set
    private fun markApplied(value: Boolean) {
        applied = value
        settings.edit().putBoolean("module_applied", value).apply()
    }
    var options by mutableStateOf(saved)
    fun selectPlotFps(fps: Int?) { options = options.withPlotFps(fps, saved) }
    fun selectEffectFps(fps: Int?) { options = options.withEffectFps(fps, saved) }
    var distanceLevels by mutableStateOf(WuwaDistances.decode(null, saved.legacyHighest))
        private set
    private var distanceRevision = 0
    val dirty by derivedStateOf { options != saved }
    val pcDirty get() = options.pc != saved.pc || options.iunoMod != saved.iunoMod
    val otherDirty get() = dirty && options.copy(pc = saved.pc, iunoMod = saved.iunoMod) != saved
    val pcSaved get() = saved.pc.takeIf { saved.iunoMod }.orEmpty()
    val pcConflict get() = if (options.iunoMod) PcMods.conflict(options.pc) else null
    fun pcInUse(item: PcSelection) = item in saved.pc || item in options.pc

    init {
        permissions.setListener { access = it }
        initializeMods()
        viewModelScope.launch {
            val initial = withContext(Dispatchers.IO) { library.songs() }
            if (songs.isEmpty()) songs = initial
        }
    }

    private fun initializeMods() {
        if (!GameServer.MODS_AVAILABLE && (settings.getBoolean("mods_open", false) || settings.getBoolean("iuno_mod", false))) {
            // Retain the last selection, including the original single-item format.
            val editor = settings.edit().putBoolean("mods_open", false).putBoolean("iuno_mod", false)
            if (!settings.contains(PcMods.KEY)) editor.putString(PcMods.KEY, PcMods.encode(saved.pc))
            editor.apply()
        }
        val source = pcFiles.originals
        if (GameServer.MODS_AVAILABLE && PcPgr.Edition.LUCIA in originals) viewModelScope.launch(Dispatchers.IO) {
            try { source.upgradeLucia() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { android.util.Log.w("PcPgr","XLR1: "+e.javaClass.simpleName) }
        }
    }

    val pcImportNotice: String
        get() = t("正在开发中，敬请期待", "In development. Stay tuned!")

    fun importPc(uri: Uri) = operation(localImport = true) {
        if (!PcMods.IMPORT_ENABLED) return@operation pcImportNotice
        if (!modsOpen) return@operation ""
        try {
            pcEffect = null
            if (access.isRootAvailable) {
                val known=withContext(Dispatchers.IO) {
                    runCatching { repo.readCharacterList(current).lines() }.getOrDefault(emptyList())
                }
                characters=(characters + known.map { it.trim() }).distinct()
            }
            val roles=PcTarget.roles(characters)
            val source = withContext(Dispatchers.IO) { pcFiles.open(uri,roles) }
            source.prepared?.let { return@operation acceptPc(source, it) }
            if(source.sea) {
                try {
                    val selection=withContext(Dispatchers.IO) { pcFiles.sea(source) }
                    return@operation acceptPc(source,selection)
                } finally { source.zip.delete() }
            }
            val full=source.pgr
            if (full!=null) {
                try {
                    withContext(Dispatchers.IO) { pcFiles.originals.retain(source.zip,full) }
                    originals=pcFiles.originals.installed()
                    return@operation ""
                } finally { source.zip.delete() }
            }
            val identity=source.identity
            val auto=tryAuto(source,roles)
            if (auto!=null) {
                acceptPc(source,auto)
            } else if (identity?.face!=null && identity.role!=null) {
                try {
                    val selection=withContext(Dispatchers.IO) {
                        pcFiles.textureOnly(source,identity.role,"Face",identity.face)
                    }
                    acceptPc(source,selection)
                } finally { source.zip.delete() }
            } else if (source.angel || source.cross) {
                try {
                    finishPc(source,PcSlot.OUTFIT,PcAxes.IUNO_CM,emptyMap())
                } finally { source.zip.delete() }
            } else {
                pcSource=source
                ""
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            PcCheck.failure(e,english)
        }
    }

    private suspend fun tryAuto(source:PcSource,roles:List<String>): PcSelection? {
        if (source.angel || source.cross || source.identity?.face!=null) return null
        return withContext(Dispatchers.IO) {
            try {
                if (source.identity?.asset?.weapon==true && source.parts.isNotEmpty())
                    return@withContext pcFiles.weapon(source)
                val outfit=PcAuto.outfit(source)
                if (outfit!=null) {
                    val target=requireNotNull(source.identity?.role)
                    return@withContext pcFiles.convert(source,PcSlot.OUTFIT,PcAxes.IUNO_CM,outfit,target=target)
                }
                PcAuto.pair(source,roles)?.let { return@withContext pcFiles.texturePair(source,it) }
                PcAuto.single(source,roles)?.let { pcFiles.textureOnly(source,it.role,it.part,it.path) }
            } catch (e: CancellationException) { throw e }
              catch (_: IllegalArgumentException) { null } // Keep the source available for manual selection.
              catch (_: IllegalStateException) { null }
        }
    }

    fun selectPcModel(ini: String) = operation(localImport = true) {
        val source=pcSource ?: return@operation ""
        val selected=withContext(Dispatchers.IO) { pcFiles.select(source,ini,PcIdentity.inspect(source.zip,ini,PcTarget.roles(characters))) }
        if (selected.angel || selected.cross)
            return@operation finishPc(selected,PcSlot.OUTFIT,PcAxes.IUNO_CM,emptyMap())
        val auto=tryAuto(selected,PcTarget.roles(characters))
        if (auto!=null) acceptPc(selected,auto)
        else { pcSource=selected; "" }
    }

    fun convertTexture(target: String, part: String, path: String) = operation(localImport = true) {
        val source=pcSource ?: return@operation ""
        check(modsOpen)
        val selection=withContext(Dispatchers.IO) { pcFiles.textureOnly(source,target,part,path) }
        acceptPc(source,selection,textureOnly=true)
    }

    fun choosePcEffect(uri: Uri?) = operation(localImport = true) {
        if (pcSource==null) return@operation ""
        pcEffect=null
        try {
            if (uri!=null) pcEffect=withContext(Dispatchers.IO) { pcFiles.effect(uri) }
            ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            t("需要含单个 ColorSetting.ini 的 ZIP（≤8 MB，Brightness=1）",
                "Expected ZIP with one ColorSetting.ini (≤8 MB, Brightness=1)")
        }
    }

    fun dismissPc() {
        if (busy) return
        val source = pcSource ?: return
        pcSource = null
        pcEffect = null
        source.zip.delete()
    }

    fun convertPc(slot: PcSlot, axis: PcAxes, materials: Map<Int,String?>, target: String) = operation(localImport = true) {
        val source = pcSource ?: return@operation ""
        finishPc(source,slot,axis,materials,target)
    }

    private suspend fun finishPc(source: PcSource, slot: PcSlot, axis: PcAxes, materials: Map<Int,String?>, target: String="Younuo"): String {
        check(modsOpen)
        val selection = withContext(Dispatchers.IO) {
            pcFiles.convert(source,slot,axis,materials,pcEffect.takeIf { slot==PcSlot.PARTICLES },target)
        }
        return acceptPc(source,selection)
    }

    private suspend fun acceptPc(source: PcSource,selection: PcSelection,textureOnly:Boolean=false): String {
        val result=PcCheck.inspect(source,converted=true,textureOnly=textureOnly ||
            source.prepared==null && source.parts.isEmpty() && !source.angel && !source.cross)
        mods.add(selection, result)
        pcEffect = null
        pcSource = null
        withContext(Dispatchers.IO) {
            source.zip.delete()
            pcFiles.retain(*pcLibrary.map { it.id }.toTypedArray())
        }
        if (source.prepared != null && PcWinter.find(selection.id) != null)
            return t("已内置，请勾选后保存", "Already built in. Select it and save.")
        if (source.prepared != null) return t("已导入 ${selection.title}，请勾选后保存", "Imported ${selection.title}. Select it and save.")
        return ""
    }

    fun togglePc(item: PcSelection) {
        if (busy || refreshing || !modsOpen) return
        val selected = PcMods.toggle(options.pc.takeIf { options.iunoMod }.orEmpty(), item)
        options = options.copy(pc = selected, iunoMod = selected.isNotEmpty())
        message = ""
    }

    fun clearPcSelection() {
        if (!busy && !refreshing && modsOpen) {
            options = options.copy(pc = emptyList(), iunoMod = false)
            message = ""
        }
    }

    fun discardPc() {
        options = options.copy(pc = saved.pc, iunoMod = saved.iunoMod)
        message = ""
    }

    fun setMods(open: Boolean) = operation {
        if (!GameServer.MODS_AVAILABLE) return@operation GameVersionNotice.text(english)
        check(supportsAdvanced(current) && access.isRootAvailable)
        if (open == modsOpen || pcDirty) return@operation ""
        if (!open && saved.iunoMod) return@operation applyPc(saved.pc, enabled = false, open = false)
        // Leave the library accessible if an old import can no longer be restored.
        modsOpen = open
        settings.edit().putBoolean("mods_open", open).apply()
        if (open && saved.pc.isNotEmpty()) applyPc(saved.pc, enabled = true) else ""
    }

    fun savePc() = operation {
        check(modsOpen)
        if (!pcDirty) return@operation ""
        applyPc(options.pc, options.iunoMod)
    }

    private suspend fun preparePc(draft: WuwaOptions): File? {
        if (!GameServer.MODS_AVAILABLE || !draft.iunoMod) return null
        PcMods.conflict(draft.pc)?.let { error(t(it.zh, it.en)) }
        check(draft.pc.isNotEmpty()) { t("请重新勾选 MOD", "Select your MODs again.") }
        val files = pcFiles
        return withContext(Dispatchers.IO) {
            try {
                files.prepare(draft.pc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val conflict = PcMods.Conflict.IMPORT
                if (e.message == "pc-conflict") error(t(conflict.zh, conflict.en))
                error(t("无法读取所选 MOD，请检查导入文件或重新勾选", "Check the selected files or select your MODs again."))
            }
        }
    }

    // Resolve all meshes and textures before changing the live selection.
    // This action leaves the game running and preserves unrelated graphics edits.
    private suspend fun applyPc(items: List<PcSelection>, enabled: Boolean, open: Boolean = true): String {
        check(GameServer.MODS_AVAILABLE) { GameVersionNotice.text(english) }
        check(supportsAdvanced(current) && access.isRootAvailable) {
            t("需要 Root 授权", "Root required")
        }
        val updated = saved.copy(pc = items, iunoMod = enabled)
        val garment = preparePc(updated)
        withContext(Dispatchers.IO) {
            repo.setIunoMod(current, enabled, garment)
            repo.publishModule(current, updated.needsPayload)
        }
        saved = updated
        options = options.copy(pc = items, iunoMod = enabled)
        modsOpen = open
        mods.save(items, enabled, open)
        markApplied(updated.active)
        return ""
    }

    fun importMusic(uri: Uri) = operation(localImport = true) {
        if (!supportsLoginMedia(current)) return@operation ""
        val imported = try {
            withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    ?: uri.lastPathSegment?.substringAfterLast('/') ?: error("Missing filename")
                val selected = checkNotNull(resolver.openInputStream(uri)).use { library.add(name, it) }
                selected to library.songs()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@operation t("音乐导入失败", "Could not import audio")
        }
        songs = imported.second
        options = options.copy(loginMusicEnabled = true, loginTrack = LoginMusic.Track.CUSTOM,
            customId = imported.first.id)
        ""
    }

    fun importBackground(uri: Uri) = operation(localImport = true) {
        if (!supportsLoginMedia(current)) return@operation ""
        val id = try {
            withContext(Dispatchers.IO) {
                val prepared = backgrounds.prepare(uri)
                backgrounds.retain(saved.loadingBackground, prepared)
                prepared
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@operation t("导入失败", "Import failed")
        }
        options = options.copy(loadingBackground = id)
        ""
    }

    suspend fun backgroundPreview(id: String) = withContext(Dispatchers.IO) {
        backgrounds.preview(id)
    }

    fun select(server: GameServer) {
        if (busy || pcSource != null || current == server) return
        drafts[current] = options
        current = server
        mods = PcModProfile(settings)
        modsOpen = mods.open
        originals = pcFiles.originals.installed()
        saved = loadOptions()
        initializeMods()
        options = drafts.remove(server) ?: saved
        distanceRevision++
        distanceLevels = WuwaDistances.decode(null, options.legacyHighest)
        applied = settings.getBoolean("module_applied", false)
        characters = emptyList()
        message = ""
    }

    fun authorize() = permissions.requestAuthorization()
    fun refresh() { if (!busy) permissions.refresh() }
    fun discard() { options = saved }

    fun supportsVersion4Music() = supportsManaged40()

    private fun supportsManaged40(server: GameServer = current) = runCatching {
        val game = app.packageManager.getPackageInfo(server.packageName, 0)
        GameServer.supportsModule(game.packageName, game.versionName)
    }.getOrDefault(false)

    private fun supportsLoginMedia(server: GameServer) = supportsLoginCustomization(server) &&
        runCatching {
            val game = app.packageManager.getPackageInfo(server.packageName, 0)
            GameServer.supportsLoginMedia(game.packageName, game.versionName)
        }.getOrDefault(false)

    private fun supportsLoginCustomization(server: GameServer) =
        GameServer.supportsLoginCustomization(server.packageName)

    fun supportsLoginTextures(server: GameServer) = supportsLoginCustomization(server) &&
        runCatching {
            val game = app.packageManager.getPackageInfo(server.packageName, 0)
            GameServer.supportsLoginTextures(game.packageName, game.versionName)
        }.getOrDefault(false)

    fun loginTextureStatus(): List<String> {
        check(supportsLoginTextures(current) && access.isRootAvailable)
        return repo.loginTextureStatus(current)
    }

    fun setLoginTexture(slot: LoginTexture, bitmap: Bitmap?) {
        check(supportsLoginTextures(current) && access.isRootAvailable)
        if (bitmap == null) {
            repo.setLoginTexture(current, slot, null)
            return
        }
        check(supportsLoginTextures(current))
        val png = File.createTempFile("login-texture-", ".png", app.cacheDir)
        try {
            LoginTextureEncoder.write(bitmap, png)
            repo.setLoginTexture(current, slot, png)
        } finally {
            png.delete()
        }
    }

    suspend fun syncSpecialFeatures(server: GameServer) {
        if (server != current || busy || refreshing || !access.isRootAvailable) return
        refreshing = true
        try {
            // A regular preset or an external edit may have replaced the startup file.
            val boost = withContext(Dispatchers.IO) { repo.resolutionBoostLevel(server) }
            if (server != current) return
            if (saved.resolutionBoost != boost) rememberResolutionBoost(boost)
            // Upgrade applied character-only profiles once, without publishing other draft edits.
            val profile = settings
            if (profile.getInt("fade", 0) == 1 || profile.contains("character")) {
                val previous = saved
                if (applied && profile.getInt("fade", 0) == 1) {
                    withContext(Dispatchers.IO) { repo.setAntiFade(server, previous.effectiveAntiFade) }
                }
                profile.edit().putInt("fade", previous.storedFade).remove("character").apply()
                if (server != current) return
            }
            if (GameServer.MODS_AVAILABLE && supportsAdvanced(server)) {
                val stored = profile.getString(PcMods.KEY, null)
                val migrate = stored == null
                val ids = stored?.split(',') ?: listOfNotNull(profile.getString("pc_id", null),
                    profile.getString("mods_last", null))
                val promoted = ids.any { it == PcWinter.LYNAE_ID || it == PcWinter.ROVER_ID }
                val obsolete = ids.any { PcMods.retired(it) || it == PcMods.oldSea.id }
                val (active, marker) = withContext(Dispatchers.IO) {
                    val active = repo.isIunoModEnabled(server)
                    active to if (active && (migrate || obsolete)) repo.readModMarker(server) else ""
                }
                if (server != current) return
                val rows = if (migrate && active) {
                    PcMods.migrate(marker, saved.pc.ifEmpty { listOf(PcMods.peach) })
                } else saved.pc
                val replace = active && (PcMods.oldMarker(marker) || promoted && rows.isNotEmpty())
                val enabled = if (replace) rows.isNotEmpty() else active
                if (replace) {
                    // Migrate a retired standalone accessory to off, or reinstall the retained
                    // garments without it. Commit preferences only after the file update succeeds.
                    val garment = preparePc(saved.copy(iunoMod = enabled, pc = rows))
                    if (server != current) return
                    withContext(Dispatchers.IO) { repo.setIunoMod(server, enabled, garment) }
                    if (server != current) return
                }
                if (!pcDirty) options = options.copy(iunoMod = enabled, pc = rows)
                saved = saved.copy(iunoMod = enabled, pc = rows)
                if (enabled) modsOpen = true
                mods.sync(enabled, rows.takeIf { migrate || obsolete || promoted })
            }
            if (!supportsLoginMedia(server)) return
            val music = withContext(Dispatchers.IO) { repo.getLoginMusic(server) }
            if (server == current && saved.selectedMusic != music) {
                val track = music ?: saved.loginTrack
                val customId = saved.customId.takeIf { track == LoginMusic.Track.CUSTOM }
                if (options.loginMusicEnabled == saved.loginMusicEnabled &&
                    options.loginTrack == saved.loginTrack && options.customId == saved.customId) {
                    options = options.copy(loginMusicEnabled = music != null, loginTrack = track, customId = customId)
                }
                saved = saved.copy(loginMusicEnabled = music != null, loginTrack = track, customId = customId)
                settings.edit().putBoolean("login_music_enabled", music != null)
                    .putString("login_custom_id", customId)
                    .putInt("login_track", track.code).remove("saving_light").apply()
            }
        } catch (e: OperationException) {
            if (server == current) message = t("无法读取鸣潮功能设置", "Could not read game feature settings")
        } finally {
            refreshing = false
        }
    }

    fun compatible(server: GameServer) = android.os.Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a" &&
        runCatching {
            val game = app.packageManager.getPackageInfo(server.packageName, 0)
            GameServer.supportsConfiguration(game.packageName, game.versionName)
        }.getOrDefault(false)

    fun supportsQualityMenu() = supportsManaged40()
    fun supportsRenderDistance(server: GameServer = current) = supportsManaged40(server)

    private fun acceptDetails(levels: String?, edited: Int = -1) {
        val previous = saved
        val updated = previous.withDetailLevels(levels)
        options = options.withDetailLevels(levels, previous, edited)
        if (updated != previous) {
            saved = updated
            store.save(current, updated.values)
        }
    }

    suspend fun syncGameChoices(server: GameServer) {
        if (current != server || busy || !access.isRootAvailable || !supportsRenderDistance(server)) return
        val revision = ++distanceRevision
        val highest = options.legacyHighest
        try {
            val levels = withContext(Dispatchers.IO) { repo.readDistances(server, highest) }
            if (current != server || revision != distanceRevision || busy) return
            distanceLevels = levels
            if (applied && saved.force) {
                val details = withContext(Dispatchers.IO) { repo.readDetails(server) }
                if (current == server && revision == distanceRevision && !busy && applied && saved.force)
                    acceptDetails(details)
            }
        } catch (e: OperationException) {
            if (current == server && revision == distanceRevision) message = e.message.orEmpty()
        }
    }

    fun setDetail(entry: QualityParameter.Entry, level: Int) {
        val slot = QualityParameter.DETAIL_SELECTORS.indexOf(entry.cvarKeys.singleOrNull() ?: return)
        if (slot < 0 || level !in 0..3 || !options.force || !supportsRenderDistance() ||
            !access.isRootAvailable || busy || refreshing) return
        if (!applied || !saved.force) {
            options = options.update(entry, entry.valuesOf(level))
            return
        }
        operation {
            val server = current
            val fallback = saved.detailLevels
            distanceRevision++
            val record = withContext(Dispatchers.IO) { repo.setDetail(server, slot, level, fallback) }
            if (current == server) acceptDetails(record, slot)
            ""
        }
    }

    // Update only the selected distance. Keep other unsaved edits in the draft
    // and never stop a running game just to change a distance.
    fun setDistance(slot: Int, level: Int) = operation {
        val server = current
        if (!options.distanceEnabled || !supportsRenderDistance(server) || !access.isRootAvailable ||
            slot !in 0 until WuwaDistances.COUNT || level !in 1..3) return@operation ""
        distanceRevision++
        val highest = options.legacyHighest
        distanceLevels = withContext(Dispatchers.IO) { repo.setDistance(server, slot, level, highest) }
        ""
    }
    fun supportsPlotFrameRate() = supportsManaged40()
    fun supportsEffectFrameRate() = supportsManaged40()

    fun supportsFrameMenu() = runCatching {
        val info = app.packageManager.getPackageInfo(current.packageName, 0)
        GameServer.supportsFrameMenu(current.packageName, info.versionName) &&
            ConfigRepository.frameRateForDisplay(app, 90) >= 90
    }.getOrDefault(false)

    fun supportsAdvanced(server: GameServer) =
        compatible(server) && supportsManaged40(server)

    private fun operation(localImport: Boolean = false, task: suspend () -> String) {
        // A picker result can arrive during a read-only refresh on activity resume.
        if (busy || (refreshing && !localImport)) return
        busy = true
        message = ""
        viewModelScope.launch {
            try {
                message = task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = if (localImport && pcSource!=null &&
                    (e is IllegalArgumentException || e is java.util.zip.ZipException || e is IllegalStateException))
                    PcCheck.failure(e,english) else e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    var refreshing by mutableStateOf(false)
        private set
    private fun rememberResolutionBoost(level: Int) {
        saved = saved.copy(resolutionBoost = level)
        options = options.copy(resolutionBoost = level)
        settings.edit().putInt("resolution_boost_level", level).apply()
    }

    // This selection takes effect immediately on disk. Do not publish pending slider or FPS edits.
    fun setResolutionBoost(level: Int) = operation {
        check(supportsAdvanced(current) && access.isRootAvailable) { t("需要 Root 授权", "Root required") }
        val server = current
        val supportsDistance = supportsRenderDistance()
        val profile = saved
        val previous = profile.appliedGraphics(supportsDistance)
        val next = profile.copy(resolutionBoost = level).appliedGraphics(supportsDistance)
        val refreshParams = applied && previous != next
        withContext(Dispatchers.IO) {
            fun publish(values: Map<String, String>) {
                repo.writeQualityParameters(server, values)
                if (profile.force || values.isNotEmpty()) repo.writeQualityActiveConfig(server, values)
                else repo.clearQualityActiveConfig(server)
            }
            try {
                if (refreshParams) publish(next)
                repo.setResolutionBoost(server, level)
            } catch (failure: OperationException) {
                if (refreshParams) runCatching { publish(previous) }.onFailure { failure.addSuppressed(it) }
                throw failure
            }
        }
        rememberResolutionBoost(level)
        ""
    }

    fun applyAdvanced() = operation {
        var draft = options
        if (GameServer.MODS_AVAILABLE && pcDirty && !otherDirty)
            return@operation applyPc(draft.pc, draft.iunoMod)
        check(supportsAdvanced(current) && access.isRootAvailable) {
            t("需要 Root 授权并激活画质助手模块", "Requires root access and an active graphics module")
        }
        if (supportsEffectFrameRate() && draft.onlyEffectRateChanged(saved, applied)) {
            withContext(Dispatchers.IO) { repo.setEffectFrameRate(current, draft.effectFps) }
            settings.edit().putBoolean("effect_enabled", draft.effectEnabled)
                .putBoolean("effect_unlimited", draft.effectUnlimited).apply()
            saved = draft
            return@operation ""
        }
        if ((draft.loginMusicEnabled || draft.loadingBackground != null) && !supportsLoginMedia(current)) {
            return@operation GameVersionNotice.text(english)
        }
        if (draft.selectedMusic == LoginMusic.Track.VERSION_4 && !supportsVersion4Music()) {
            return@operation t("请重新选择当前版本的登录音乐", "Select a track available for this game version")
        }
        val custom = if (draft.selectedMusic == LoginMusic.Track.CUSTOM) {
            val song = songs.firstOrNull { it.id == draft.customId }
            withContext(Dispatchers.IO) {
                checkNotNull(runCatching { song?.checkedFile() }.getOrNull()) {
                    t("请重新导入音乐", "Please import the audio again")
                }
            }
        } else null
        val background = draft.loadingBackground?.let { id ->
            withContext(Dispatchers.IO) {
                backgrounds.file(id).also { check(it.isFile && it.length() > 0) { t("导入失败", "Import failed") } }
            }
        }
        val garment = preparePc(draft)
        val supportsDetails = supportsRenderDistance()
        val mergeDetails = supportsDetails && applied && saved.force
        val baseline = saved
        distanceRevision++
        markApplied(false)
        withContext(Dispatchers.IO) {
            repo.forceStop(current)
            if (mergeDetails) draft = draft.withDetailLevels(repo.readDetails(current), baseline)
            repo.publishModule(current, false)
            repo.clearQualityActiveConfig(current)
            repo.setForceQualityHookEnabled(current, draft.force)
            repo.setForceQualityHookMode(current, if (draft.limit) "limit" else "extreme")
            repo.setGraphicsMenuSettings(current, draft.frameOverride, draft.fps, draft.menu120,
                draft.qualityMenu, draft.plotFps, draft.effectFps)
            if (draft.frameOverride) repo.setGameFrameRateLimit(current, draft.fps)
            repo.setAntiFade(current, draft.effectiveAntiFade)
            repo.setUidDisplay(current, draft.hideUid)
            val values = draft.appliedGraphics(supportsRenderDistance())
            repo.writeQualityParameters(current, values)
            if (supportsDetails) repo.publishDetails(current, draft.detailLevels.takeIf { draft.force })
            repo.setGameUiSpoofEnabled(current, listOf("perf_frame_interpolation", "perf_vulkan")
                .any { QualityParameter.find(it).tierOf(values) >= 0 })
            if (draft.force || values.isNotEmpty()) repo.writeQualityActiveConfig(current, values)
            repo.setResolutionBoost(current, draft.resolutionBoost)
            repo.setLoginMusic(current, draft.selectedMusic, custom)
            repo.setLoginRoles(current, draft.loginRoles)
            if (GameServer.MODS_AVAILABLE) repo.setIunoMod(current, draft.iunoMod, garment)
            repo.setFirstPerson(current, draft.firstPerson)
            repo.setLoadingBackground(current, background)
            repo.setStartupVulkan(current, QualityParameter.find("perf_vulkan").tierOf(values) >= 0)
            repo.publishModule(current, draft.needsPayload)
            store.save(current, draft.values)
            settings.edit().putBoolean("force", draft.force).putBoolean("limit", draft.limit)
                .putBoolean("menu_quality", draft.qualityMenu)
                .putBoolean("plot_enabled", draft.plotEnabled).putBoolean("plot_unlimited", draft.plotUnlimited)
                .putBoolean("effect_enabled", draft.effectEnabled).putBoolean("effect_unlimited", draft.effectUnlimited)
                .putBoolean("menu120", draft.menu120).putBoolean("fps_on", draft.frameOverride).putInt("fps", draft.fps)
                .putInt("fade", draft.storedFade).remove("character")
                .putBoolean("hide_uid", draft.hideUid).putBoolean("login_music_enabled", draft.loginMusicEnabled)
                .putInt("login_track", draft.loginTrack.code).remove("saving_light")
                .putString("login_custom_id", draft.customId)
                .putBoolean("login_roles", draft.loginRoles)
                .putInt("resolution_boost_level", draft.resolutionBoost)
                .apply { if (GameServer.MODS_AVAILABLE) writePc(draft.pc, draft.iunoMod) }
                .putBoolean("first_person", draft.firstPerson)
                .putString("loading_background", draft.loadingBackground)
                .remove("uid_text").apply()
            backgrounds.retain(draft.loadingBackground, null)
            if (GameServer.MODS_AVAILABLE) pcFiles.retain(*pcLibrary.map { it.id }.toTypedArray())
        }
        markApplied(draft.active)
        saved = draft
        options = draft
        ""
    }

    @Suppress("UNUSED_PARAMETER")
    fun preset(
        server: GameServer,
        tier: QualityPreset,
        resolution: PresetResolution,
        launch: Boolean,
    ) = operation {
        t("公开版未提供内置画质预设", "Built-in presets are unavailable in this edition.")
    }

    fun clearChanges(server: GameServer) = operation {
        check(current == server)
        withContext(Dispatchers.IO) {
            repo.forceStop(server)
            repo.publishModule(server, false)
        }
        markApplied(false)
        withContext(Dispatchers.IO) {
            repo.deleteModifiedFiles(server)
            backgrounds.retain(null, null)
            pcFiles.retain()
            pcFiles.originals.installed().forEach { pcFiles.originals.remove(it) }
        }
        mods.clear()
        originals = emptyList()
        modsOpen = false
        store.clear(server)
        settings.edit().remove("resolution_boost_level").remove("resolution_boost").remove("force").remove("limit").remove("fps_on").remove("fps").remove("menu120").remove("menu_quality")
            .remove("plot_enabled").remove("plot_unlimited")
            .remove("effect_enabled").remove("effect_unlimited")
            .remove("fade").remove("character").remove("hide_uid").remove("uid_text")
            .remove("saving_light").remove("login_music_enabled").remove("login_track")
            .remove("login_custom_id").remove("login_roles").remove("loading_background")
            .remove("first_person").apply()
        saved = loadOptions()
        options = saved
        distanceRevision++
        distanceLevels = WuwaDistances.decode(null, false)
        ""
    }

    private fun launchIntent(server: GameServer) =
        checkNotNull(app.packageManager.getLaunchIntentForPackage(server.packageName)) { t("找不到启动入口", "Cannot find the game launcher") }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchAdvanced() = operation {
        check(applied && compatible(current)) { t("请先应用高级方案", "Apply advanced settings first") }
        app.startActivity(launchIntent(current))
        ""
    }

    override fun onCleared() {
        permissions.setListener(null)
        permissions.close()
    }
}

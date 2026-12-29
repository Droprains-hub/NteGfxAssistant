package com.yunxi.ntegfx.wuwa

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

internal data class PcSource(val zip: File, val title: String, val parts: List<String>,
                             val textures: List<String>, val iuno: Boolean,
                             val suggested: Map<Int,Int>, val customShader: Boolean,
                             val angel: Boolean = false, val ini: String? = null,
                             val models: List<String> = emptyList(), val choice: Boolean = false,
                             val clothing: Set<Int> = emptySet(), val identity: PcIdentity? = null,
                             val cross: Boolean = false, val pgr:PcPgr.FullModel? = null, val missing:Boolean = false, val sea:Boolean=false,
                             val prepared: PcSelection? = null)
internal data class PcSelection(val id: String, val title: String)

internal object PcBuiltIns {
    fun find(id:String?):PcSelection? = when(id) {
        PcSea.IMPORT_ID, PcSea.selection.id -> PcSea.selection
        PcMods.oldSea.id -> PcSea.selection
        PcFrost.IMPORT_ID, PcFrost.selection.id -> PcFrost.selection
        else -> PcWinter.find(id)
    }
    fun restore(id:String?, imports:List<PcSelection>) =
        if (PcMods.retired(id)) null else find(id) ?: imports.firstOrNull { it.id==id }

    fun imports(items:List<PcSelection>) = items.filter { find(it.id)==null && !PcMods.retired(it.id) }.distinctBy { it.id }

}

internal object PcFiles {
    const val BODY = "NtePeachBody.bin"
    const val BODY_TEX = "NtePeachBodyTex.png"
    const val EXTRA = "NtePeachExtras.bin"
    const val EXTRA_TEX = "NtePeachExtrasTex.png"
    private val idPattern = Regex("[a-f0-9]{64}")

    fun fingerprint(folder: File): String {
        val files = when {
            folder.resolve(PcTarget.FILE).isFile -> PcTarget.files(folder)
            folder.list()?.toSet()==setOf(BODY,BODY_TEX,EXTRA_TEX) -> {
                folder.resolve(BODY).inputStream().use {
                    check(it.read()==80 && it.read()==66 && it.read()==68 && it.read()==52)
                }
                listOf(BODY,BODY_TEX,EXTRA_TEX)
            }
            folder.list()?.toSet()==setOf(BODY,BODY_TEX) -> {
                folder.resolve(BODY).inputStream().use {
                    check(it.read()==80 && it.read()==66 && it.read()==68 && it.read()==51)
                }
                listOf(BODY,BODY_TEX)
            }
            folder.resolve(BODY).exists() -> listOf(BODY,BODY_TEX,EXTRA)
            else -> listOf(EXTRA,EXTRA_TEX)
        }
        check(folder.list()?.toSet() == files.toSet()) { "pc-files" }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        for (name in files) {
            val f = folder.resolve(name)
            check(f.isFile && f.length() in 1..24000000L) { "pc-size" }
            digest.update((name + "/" + f.length() + "/").toByteArray())
            f.inputStream().use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer,0,n)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun checked(root: File, id: String): File {
        require(idPattern.matches(id))
        return root.resolve(id).also { check(fingerprint(it)==id) { "pc-integrity" } }
    }

    fun retain(root: File, vararg ids: String?) {
        root.listFiles()?.filter { idPattern.matches(it.name) && it.name !in ids }
            ?.forEach { it.deleteRecursively() }
    }
}

internal class PcImport(private val app: Context, server: GameServer) {
    private val root = app.noBackupFilesDir.resolve(server.modStorageName("wuwa-pc-v1"))
    val originals = PcPgr.Originals(app.noBackupFilesDir.resolve(server.modStorageName("wuwa-originals")))
    private val incoming = app.cacheDir.resolve(server.modStorageName("wuwa-pc-v1"))
    private val library = WwmiLibrary(incoming)
    private fun read(zip: File,ini: String?) = WwmiMeshReader.Mesh().apply {
        load(zip,ini)
        require(draws.size <= 256) { "draw-budget" }
    }
    fun open(uri: Uri, roles: List<String>): PcSource {
        incoming.deleteRecursively()
        val resolver = app.contentResolver
        val title = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "WWMI.zip"
        var prepared: PcSelection? = null
        val zip = checkNotNull(resolver.openInputStream(uri)).use { input ->
            library.importZip(title, input) { file, item ->
                prepared = save(item.title) { stage -> PcWinter.prepare(file, stage, item) }
            }
        }
        try {
            prepared?.let { item ->
                return PcSource(zip, item.title, emptyList(), emptyList(), false, emptyMap(), false, prepared = item)
            }
            val index=library.inspect(zip)
            val models=PcTarget.models(zip,index)
            if (models.size==1) PcAngel.edition(zip,models)?.let { edition ->
                return PcSource(zip,if(edition.angel) "Golden Angel Iuno" else "Iuno Cross Edit 1.01",
                    emptyList(),edition.textures,true,emptyMap(),false,angel=edition.angel,
                    ini=edition.ini,cross=!edition.angel)
            }
            require(models.isNotEmpty() || index.textures.isNotEmpty()) { "no-model-or-dds" }
            require(index.textures.size <= 256) { "texture-budget" }
            val src=PcSource(zip,zip.nameWithoutExtension.drop(65),emptyList(),index.textures,false,
                emptyMap(),false,models=models,choice=true,missing=index.missing.isNotEmpty())
            PcSea.detect(src)?.let { return it }
            PcPgr.match(zip,index.configs)?.let {
                return src.copy(pgr=it,ini=it.ini,choice=false)
            }
            val ini=models.singleOrNull() ?: index.configs.singleOrNull() ?: return src
            val identity=PcIdentity.inspect(zip,ini,roles)
            if (identity.face!=null || models.isEmpty()) return src.copy(identity=identity,ini=ini)
            return try { select(src,ini,identity) }
            catch (e: IllegalArgumentException) {
                if (index.textures.isEmpty()) throw e
                src.copy(identity=identity,ini=ini,models=emptyList(),missing=true)
            }
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
    }

    fun select(source: PcSource, ini: String, identity: PcIdentity): PcSource {
        require(source.pgr==null && ini in source.models)
        if (source.models.size>1) PcAngel.edition(source.zip,listOf(ini))?.let { edition ->
            return source.copy(ini=ini,choice=false,angel=edition.angel,cross=!edition.angel,
                textures=edition.textures,identity=identity)
        }
        val zip=source.zip
        val mesh=read(zip,ini)
        val textures=source.textures
        val labels = mesh.draws.mapIndexed { i,d ->
            "#" + (i+1) + "  " + mesh.labels[i] + "  ·  " + d[0]/3 + " △"
        }
        val suggested=ZipFile(zip).use { z ->
            val partFile=z.getEntry(ini.dropLastWhile { it!='/' && it!='\\' }+"parts.txt")
            val hints=mutableMapOf<Int,Int>()
            if (partFile!=null && partFile.size in 1..32768L) {
                val lines=WwmiMeshReader.read(z,partFile,32768,"parts").array().decodeToString().lines()
                for ((i,line) in lines.withIndex()) {
                    val fields=line.trim().split(Regex("\\s+"))
                    val range=mesh.draws.getOrNull(i) ?: break
                    if (fields.size!=4 || fields[1].toIntOrNull()!=range[0] ||
                        fields[2].toIntOrNull()!=range[1]) continue
                    val match=textures.indices.singleOrNull { t ->
                        textures[t].substringAfterLast('/').equals(fields[3]+".dds",true)
                    }
                    if (match!=null) hints[i]=match+1
                }
            }
            hints
        }
        val profileHints=identity.profile?.takeIf { textures.isNotEmpty() }?.let {
            PcAuto.hints(mesh,it,PcAuto.read(source,ini),textures)
        }.orEmpty()
        val combined=(profileHints+suggested).filterKeys { draw ->
            draw !in suggested || draw !in profileHints || suggested[draw]==profileHints[draw]
        }
        val name=source.title
        val cm=listOf(name,ini).any { it.contains("iuno",true) || it.contains("尤诺") } &&
            (0 until mesh.count).maxOf { mesh.buf[1].getFloat(12*it+8) } in 115f..205f
        return source.copy(parts=labels,iuno=cm,suggested=combined,customShader=mesh.hlsl>0,
            ini=ini,choice=false,clothing=PcTarget.outfit(mesh),identity=identity)
    }

    fun effect(uri: Uri): PcFx {
        val tmp=File.createTempFile("wwmi-fx-", ".zip",app.cacheDir)
        try {
            checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { out ->
                    val buffer=ByteArray(65536)
                    var bytes=0
                    while (true) {
                        val n=input.read(buffer)
                        if (n<0) break
                        bytes+=n
                        require(n>0 && bytes<=8*1024*1024)
                        out.write(buffer,0,n)
                    }
                }
            }
            return PcFx.read(tmp)
        } finally { tmp.delete() }
    }

    fun checked(id: String):File {
        if (id == PcMods.lucia.id) return PcFiles.checked(root, luciaTrial().id)
        val item=PcBuiltIns.find(id) ?: return PcFiles.checked(root,id)
        val built=save(item.title) { stage ->
            if (item==PcSea.selection) PcSea.prepare(stage) { app.assets.open(it) }
            else if (item==PcFrost.selection) PcFrost.prepare(stage) { app.assets.open(it) }
            else PcWinter.prepareBuiltIn(item,stage) { app.assets.open(it) }
        }
        return PcFiles.checked(root,built.id)
    }
    fun retain(vararg ids: String?) = PcFiles.retain(root,*ids)

    private fun texture(source: PcSource, path: String): Bitmap {
        require(path in source.textures)
        val data = ZipFile(source.zip).use { zip ->
            val entry = requireNotNull(zip.getEntry(path))
            require(entry.size in 128..100663296L)
            zip.getInputStream(entry).use { DdsTexture.read(it) }
        }
        require(data.format !in listOf(DdsFormat.BC4,DdsFormat.BC5)) { "select-color-dds" }
        return DdsDecoder.preview(data)
    }

    private fun angelTexture(file: File, source: PcSource, lower: Boolean) {
        val image=texture(source,source.textures[if(lower) 1 else 2])
        try {
            check(image.width==4096 && image.height==2048)
            val mask=if(lower) texture(source,source.textures[0]) else null
            try {
                val row=IntArray(image.width)
                val glow=IntArray(image.width/2)
                for(y in 0 until image.height) {
                    image.getPixels(row,0,row.size,0,y,row.size,1)
                    mask?.getPixels(glow,0,glow.size,0,y,glow.size,1)
                    for(i in row.indices) {
                        val wing=lower && i<glow.size
                        row[i]=PcAngel.pixel(row[i],if(wing) glow[i] else 0,wing)
                    }
                    image.setPixels(row,0,row.size,0,y,row.size,1)
                }
            } finally { mask?.recycle() }
            file.outputStream().buffered().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { image.recycle() }
    }

    private fun diffuse(file: File, source: PcSource, path: String, makeup: Boolean=false) {
        val pixels=texture(source,path)
        try {
            if (makeup) check(pixels.width==2048 && pixels.height==2048)
            val row=IntArray(pixels.width)
            for (y in 0 until pixels.height) {
                pixels.getPixels(row,0,row.size,0,y,row.size,1)
                for (i in row.indices) {
                    val p=row[i]
                    row[i]=(p and 0xff00ff00.toInt()) or ((p and 255) shl 16) or ((p ushr 16) and 255)
                }
                pixels.setPixels(row,0,row.size,0,y,row.size,1)
            }
            file.outputStream().buffered().use { check(pixels.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { pixels.recycle() }
    }

    private fun atlas(file: File, source: PcSource, materials: PcMaterials, result: PcGarment.Result) {
        val full = result.body != null
        val size = if (full) 2048 else 1024
        val image = Bitmap.createBitmap(2048,size,Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            if (!full) {
                val base = app.assets.open(HanfuPreset.assetPath(PcFiles.EXTRA_TEX)).use {
                    checkNotNull(BitmapFactory.decodeStream(it))
                }
                try { canvas.drawBitmap(base,null,Rect(0,0,1024,size),paint) }
                finally { base.recycle() }
            }
            val bgr=ColorMatrixColorFilter(floatArrayOf(
                0f,0f,1f,0f,0f, 0f,1f,0f,0f,0f, 1f,0f,0f,0f,0f, 0f,0f,0f,0f,255f))
            for ((tile,path) in materials.paths.withIndex()) {
                val x=materials.left(tile)
                val y=materials.top(tile)
                val rect=Rect(x,y,x+materials.edge,y+materials.edge)
                if (path==null) {
                    val c = result.color
                    paint.colorFilter=null
                    paint.color=Color.rgb(c and 255,(c shr 8) and 255,c shr 16)
                    canvas.drawRect(rect,paint)
                } else {
                    val dds=texture(source,path)
                    try {
                        paint.colorFilter=bgr
                        val nx=materials.copies(tile,0)
                        val ny=materials.copies(tile,1)
                        for (row in 0 until ny) for (col in 0 until nx) {
                            rect.set(x+col*materials.edge/nx,y+row*materials.edge/ny,
                                x+(col+1)*materials.edge/nx,y+(row+1)*materials.edge/ny)
                            canvas.drawBitmap(dds,null,rect,paint)
                        }
                    } finally { dds.recycle() }
                }
            }
            materials.effect?.let { fx ->
                val pixels=IntArray(512*512)
                image.getPixels(pixels,0,512,1024,0,512,512)
                for (i in pixels.indices) pixels[i]=fx.shadeBgr(pixels[i])
                image.setPixels(pixels,0,512,1024,512,512,512)
            }
            file.outputStream().buffered().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { image.recycle() }
    }

    fun convert(source: PcSource, slot: PcSlot, axis: PcAxes, selection: Map<Int,String?>,
                effect: PcFx? = null, target: String = "Younuo"): PcSelection {
        require(source.pgr==null) { "full-model" }
        val routed=target!="Younuo" || (slot==PcSlot.OUTFIT && !source.angel && !source.cross)
        if (routed) require(slot==PcSlot.OUTFIT && !source.angel && !source.cross)
        val base = app.assets.open(HanfuPreset.assetPath(PcFiles.EXTRA)).use { it.readBytes() }
        val original=source.angel || source.cross
        val mesh=read(source.zip,source.ini)
        val stock=target=="Aogusita" && source.identity?.asset?.objectName=="Augusta" &&
            slot==PcSlot.OUTFIT && axis==PcAxes.IUNO_CM && selection.keys==setOf(3,4,5,6) &&
            selection.values.all { it==null } && mesh.count==61093 &&
            mesh.draws.map { it[0] }==listOf(13245,43653,12510,99186,55356,18912,7800,1524)
        // PBD3 stores four section IDs. The renderer resolves their actual slots
        // against the target character before touching any original material.
        val materials=if(original) null else PcMaterials(selection.keys,selection,slot==PcSlot.OUTFIT,effect,
            gameSlots=if (stock) intArrayOf(3,4,5,7) else null)
        val result = when {
            source.angel -> PcAngel.convert(mesh,base)
            materials==null -> PcIuno.convert(mesh,base)
            else -> PcGarment.convert(mesh,base,slot,axis,selection.keys,materials)
        }
        return save(PcTarget.label(target)+" · "+source.title+" · "+result.triangles+" △") { stage ->
            if (routed) stage.resolve(PcTarget.FILE).writeText(PcTarget.encode(target,"Body"))
            result.body?.let { stage.resolve(PcFiles.BODY).writeBytes(it) }
            if (materials!=null) {
                if (!routed) stage.resolve(PcFiles.EXTRA).writeBytes(result.extras)
                val tex = if (result.body==null) PcFiles.EXTRA_TEX else PcFiles.BODY_TEX
                atlas(stage.resolve(tex),source,materials,result)
            } else if (source.angel) {
                angelTexture(stage.resolve(PcFiles.BODY_TEX),source,false)
                angelTexture(stage.resolve(PcFiles.EXTRA_TEX),source,true)
            } else diffuse(stage.resolve(PcFiles.BODY_TEX),source,PcIuno.makeup(source.textures),true)
        }
    }

    fun sea(source:PcSource):PcSelection {
        val materials=PcSea.materials(source)
        val base=app.assets.open(HanfuPreset.assetPath(PcFiles.EXTRA)).use { it.readBytes() }
        val result=PcSea.convert(source,base,materials)
        return save(PcSea.TITLE) { stage ->
            stage.resolve(PcTarget.FILE).writeText(PcSea.MARKER)
            stage.resolve(PcFiles.BODY).writeBytes(checkNotNull(result.body))
            atlas(stage.resolve(PcFiles.BODY_TEX),source,materials,result)
        }
    }

    fun luciaTrial():PcSelection {
        val trial=originals.luciaTrial()
        val base=app.assets.open(HanfuPreset.assetPath(PcFiles.EXTRA)).use { it.readBytes() }
        val result=trial.garment(base)
        return save("尤诺 · 露西亚衣装（测试）") { stage ->
            stage.resolve(PcTarget.FILE).writeText(PcTarget.encode("Younuo","Body"))
            stage.resolve(PcFiles.BODY).writeBytes(checkNotNull(result.body))
            atlas(stage.resolve(PcFiles.BODY_TEX),trial.source,trial.materials,result)
        }
    }

    fun weapon(source: PcSource): PcSelection {
        val asset=requireNotNull(source.identity?.asset)
        require(asset.weapon && source.ini!=null)
        val mesh=read(source.zip,source.ini)
        val path=source.textures.filter {
            val name=it.substringAfterLast('/').lowercase()
            "diffuse" in name || "albedo" in name || name.endsWith("_d.dds")
        }.singleOrNull() ?: source.textures.singleOrNull()
        val effect=ZipFile(source.zip).use { z ->
            if (z.entries().asSequence().any { it.name.replace('\\','/').substringAfterLast('/').equals("ColorSetting.ini",true) })
                PcFx.read(source.zip) else PcFx(32f,1.15f,1.4f)
        }
        val result=PcWeapon.convert(mesh,asset.objectName,path!=null)
        return save(PcTarget.label(asset.key)+" · "+source.title+" · 武器挂件") { stage ->
            stage.resolve(PcTarget.FILE).writeText(PcTarget.encode(asset.key,"Weapon"))
            stage.resolve(PcFiles.BODY).writeBytes(result)
            val atlas=Bitmap.createBitmap(1024,2048,Bitmap.Config.ARGB_8888)
            try {
                atlas.eraseColor(0xffefc952.toInt())
                if (path!=null) {
                    val img=texture(source,path)
                    try {
                        val paint=Paint(Paint.FILTER_BITMAP_FLAG)
                        paint.colorFilter=ColorMatrixColorFilter(floatArrayOf(
                            0f,0f,1f,0f,0f, 0f,1f,0f,0f,0f, 1f,0f,0f,0f,0f, 0f,0f,0f,0f,255f))
                        Canvas(atlas).drawBitmap(img,null,Rect(0,0,1024,1024),paint)
                    } finally { img.recycle() }
                }
                val row=IntArray(1024)
                for(y in 0 until 1024) {
                    atlas.getPixels(row,0,1024,0,y,1024,1)
                    for(i in row.indices) row[i]=effect.shadeBgr(row[i])
                    atlas.setPixels(row,0,1024,0,y+1024,1024,1)
                }
                Canvas(atlas).drawRect(1016f,2040f,1024f,2048f,Paint().apply { color=0xffffed94.toInt() })
                stage.resolve(PcFiles.BODY_TEX).outputStream().buffered().use {
                    check(atlas.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            } finally { atlas.recycle() }
        }
    }

    private fun combine(a:PcSelection,b:PcSelection):PcSelection? {
        val first=checked(a.id)
        val second=checked(b.id)
        return try {
            save(a.title.take(56)+" + "+b.title.take(56)) { stage ->
                if (!PcTarget.combine(first,second,stage)) throw IncompatiblePair()
            }
        } catch (_:IncompatiblePair) { null }
    }
    private class IncompatiblePair:Exception()

    fun prepare(items: List<PcSelection>): File? {
        if (items == listOf(PcMods.peach)) return null
        val packed = PcMods.pack(items, ::combine) ?: throw IllegalArgumentException("pc-conflict")
        return checked(packed.id)
    }

    fun texturePair(source:PcSource, colors:List<PcAuto.Color>):PcSelection {
        require(colors.size==2 && colors[0].role==colors[1].role)
        val (a,b)=colors
        val marker=PcTarget.encodePair(a.role,a.part,b.part)
        return save(PcTarget.label(a.role)+" · "+(source.identity?.title ?: source.title)+" · "+a.part+"+"+b.part) { stage ->
            stage.resolve(PcTarget.FILE).writeText(marker)
            diffuse(stage.resolve(PcFiles.BODY_TEX),source,a.path)
            diffuse(stage.resolve(PcFiles.EXTRA_TEX),source,b.path)
        }
    }

    fun textureOnly(source: PcSource, target: String, part: String, path: String): PcSelection {
        require(part!="Body" && part!="Weapon")
        return save(PcTarget.label(target)+" · "+(source.identity?.title ?: source.title)+" · "+part) { stage ->
            stage.resolve(PcTarget.FILE).writeText(PcTarget.encode(target,part))
            diffuse(stage.resolve(PcFiles.BODY_TEX),source,path)
        }
    }

    private fun save(title: String, write: (File)->Unit): PcSelection {
        check(root.mkdirs() || root.isDirectory)
        val stage = root.resolve("stage")
        stage.deleteRecursively()
        check(stage.mkdir())
        try {
            write(stage)
            val id = PcFiles.fingerprint(stage)
            val dest = root.resolve(id)
            if (dest.exists() && runCatching { PcFiles.checked(root,id) }.isFailure) dest.deleteRecursively()
            check(dest.exists() || stage.renameTo(dest))
            PcFiles.checked(root,id)
            return PcSelection(id,title)
        } finally { stage.deleteRecursively() }
    }
}

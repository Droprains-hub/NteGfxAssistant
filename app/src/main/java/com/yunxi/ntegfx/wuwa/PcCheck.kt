package com.yunxi.ntegfx.wuwa

/** Describes the resources the converter could actually use. Never claims
 * the target character was seen on the device. */
internal enum class PcCheck(val zh:String,val en:String) {
    SUPPORTED("支持导入","Import supported"),
    MODEL("部分支持 · 衣装，保留原头部","Partial · outfit, original head"),
    SILVER("银发、礼帽、银甲和全遮黑眼罩","Silver hair, fedora, armor and black blindfold"),
    PREPARED("已转换衣装 · 保留原头部","Converted outfit · original head"),
    PGR("完整模型暂不支持 · 大世界和角色页","Full model unsupported in world and character screen"),
    LUCIA_TRIAL("大世界试穿 · 保留尤诺头部","World outfit · keeps Iuno’s head"),
    WEAPON("部分支持 · 武器挂件","Partial · weapon attachment"),
    TEXTURE("部分支持 · 仅贴图","Partial · textures only"),
    SHADER("部分支持 · 跳过自定义着色器","Partial · skips custom shaders"),
    MISSING("部分支持 · 缺少引用文件","Partial · missing referenced files"),
    PICK("待确认 · 选择模型配置","Review · choose a model"),
    TARGET("待确认 · 选择目标角色","Review · choose a character"),
    VERIFY("待确认 · 转换后检测","Review · check after conversion"),
    UNKNOWN("未检测","Unchecked");

    fun label(english:Boolean)=if(english) en else zh

    companion object {
        fun inspect(s:PcSource,converted:Boolean=false,textureOnly:Boolean=false):PcCheck = when {
            s.prepared?.id == PcWinter.SILVER_ID -> SILVER
            s.prepared!=null -> PREPARED
            s.pgr!=null -> PGR
            !converted && s.choice && s.models.isNotEmpty() -> PICK
            textureOnly && (s.models.isNotEmpty() || s.textures.size>1) -> TEXTURE
            s.missing -> MISSING
            s.customShader -> SHADER
            !converted && s.identity?.role==null -> TARGET
            !converted -> VERIFY
            s.identity?.asset?.weapon==true && !textureOnly -> WEAPON
            s.angel || s.cross || s.clothing.isNotEmpty() && !textureOnly -> MODEL
            else -> SUPPORTED
        }
        fun failure(error:Exception,english:Boolean):String {
            val cause=error.message.orEmpty()
            val (zh,en)=when {
                cause.startsWith("winter-") -> "衣装包不完整或版本不匹配" to "incomplete or unsupported outfit package"
                cause=="pgr-incomplete" -> "原包不完整或版本不匹配" to "incomplete or different package revision"
                cause.startsWith("missing-") || cause.startsWith("resource-") ->
                    "缺少模型文件" to "missing mesh files"
                cause.contains("uv-") -> "贴图坐标超出范围" to "unsupported UV range"
                cause.contains("budget") || cause.startsWith("size-") ->
                    "资源超出限制" to "resource limit exceeded"
                cause.contains("dds",true) || cause.contains("DXGI") ->
                    "不兼容的 DDS 贴图" to "unsupported DDS"
                cause.contains("draw-") || cause.contains("index-") || cause.startsWith("layout-") ->
                    "模型结构不兼容" to "incompatible mesh layout"
                else -> "请使用包含模型或 DDS 贴图的 WWMI ZIP" to "use a WWMI ZIP with a model or DDS"
            }
            return if(english) "Unsupported · $en" else "不支持 · $zh"
        }
    }
}

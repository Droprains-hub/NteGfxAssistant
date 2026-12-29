package com.yunxi.ntegfx.ui.text

import java.util.Locale

internal object Kaomoji {
    const val NAME = "(ﾉ◕ヮ◕)ﾉ*:･ﾟ♡"

    private val labels = listOf(
        "(^･ω･^)ﾉ" to "鸢梦画质助手,Yuanmeng Graphics Assistant",
        "⌂ (˘ᴗ˘)" to "主页,Home",
        "(っ•̀ω•́)っ ⚙" to "配置,Config",
        "(ง •̀_•́)ง 🎮" to "游戏设置,Game settings,Game",
        "(•̀ᴗ•́)و ⚙" to "设置,Settings",
        "(ﾉ≧▽≦)ﾉ" to "选择游戏,Select a game",
        "↻ ヾ(⌐■_■)ノ" to "切换游戏,Switch game",
        "(づ•ω•)づ 🌐" to "选择区服,Select server",
        "⌖ (◉ᴗ◉)" to "当前区服,Server",
        "(☾˙ω˙)✧" to "异环,Neverness to Everness",
        "(｡•̀ᴗ-)✧ ⚓" to "蓝色星原,Azur Promilia",
        "(◕ᴗ◕✿) ★" to "星布谷地,Petit Planet",
        "(⌐■_■)っ ⛏" to "明日方舟：终末地,明日方舟:终末地,Arknights: Endfield,终末地,Endfield",
        "～(つˆ∇ˆ)つ" to "鸣潮,Wuthering Waves,WW,鸣",
        "♜ ( ✧Д✧)" to "白银之城,Silver Palace",
        "(˶ᵔ ᵕ ᵔ˶) 🍃" to "原神,Genshin Impact",
        "( •̀ᴗ•́ )っ 🚂" to "崩坏：星穹铁道,Honkai: Star Rail",
        "(⌐■_■)っ 📼" to "绝区零,Zenless Zone Zero",
        "(•◡•)っ ⌂" to "白银之城 · 官服,Silver Palace · Official",
        "♜ (⌒▽⌒)っ ▷" to "白银之城 · B服,Silver Palace · Bilibili",
        "⌂ (^_^)" to "国服,中国大陆,China,CN",
        "(•ᴗ•)っ ◎" to "官服,Official",
        "(⌒▽⌒)っ ▷" to "B服,Bilibili",
        "( ´ ▽ ` )ﾉ ✈" to "国际服,Global,International",
        "(｡・ω・｡) 🔗" to "包名,Package",
        "＼(＾▽＾)／ ✓" to "确认,Confirm",
        "(⌒‿⌒)b ✓" to "确定,OK",
        "(｡˃ ᵕ ˂ )b" to "好的,知道了,Got it",
        "✓ (✿ᴗ͈ˬᴗ͈)" to "已读",
        "(>_<)っ ×" to "取消,Cancel",
        "(｡･ω･)っ ←" to "返回,Back",
        "( ˘ω˘ )っ ×" to "关闭,Close",
        "(•̀ᴗ•́)つ →" to "继续,Continue",
        "(ง ᵔ ᵕ ᵔ)ว ➜" to "下一步,Next",
        "(っ˘ω˘ς )" to "默认,Default",
        "⟲ (づ￣ᴗ￣)づ" to "恢复默认,Reset to default",
        "(∪｡∪) 🎮" to "游戏默认,Game defaults",
        "(｡•̀ᴗ-)✧ ✎" to "自定义,Custom",
        "(｡╥﹏╥｡) ×" to "未安装,Not installed",
        "(＾▽＾) ✓" to "已安装,Installed",
        "( •̀ᴗ•́ ) ✓" to "当前使用,In use",
        "٩(｡•́‿•̀｡)۶ ✓" to "已应用,Applied",
        "(－ω－) …" to "暂未开放,Not available yet",
        "(⊙.☉)7" to "未知,Unknown",
        "(｡•́︿•̀｡) ♙" to "跟随系统,Follow system,System default",
        "(◕‿◕) ♡" to "简体中文,Simplified Chinese",
        "(•ᴗ•) ♧" to "English,英语,英文",
        "(っ˶ᵔ ᵕ ᵔ˶)っ♡" to "语言,Language",
        "(ﾉ☀ヮ☀)ﾉ" to "亮色,浅色,Light",
        "(－_－) zzZ" to "暗色,深色,Dark",
        "(ꈍᴗꈍ) ✧" to "主题,Theme,主题风格,Theme style",
        "✿ (◕ ᵕ ◕) ✿" to "外观,Appearance",
        "(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧" to "极光,极光主题,Aurora",
        "(づ◕‿◕)づ ◈" to "动态取色,Dynamic color",
        "(ᐢ. .ᐢ)っ 🎨" to "主题色,Accent color,强调色",
        "(＾• ω •＾) ♡" to "图标,应用图标,App icon,Launcher icon",
        "(◕‿◕) 🔵" to "蓝色,Blue",
        "(◕‿◕) 🟢" to "绿色,Green",
        "(◕‿◕) 🟣" to "紫色,Purple",
        "(◕‿◕) 🟠" to "橙色,Orange",
        "(•̀ω•́)✧ 🔑" to "授权状态,Authorization",
        "(¬ᴗ¬)っ 🗝" to "去授权,Authorize",
        "(◕ω◕)っ 🗝▤" to "授权并读取",
        "(•̀_•́) 🔒" to "未获得 Root 权限,Root access not granted",
        "( •̀△•́)っ 🗝" to "需要 Root 权限,Root required",
        "(╥.╥)つ 🔒" to "免Root暂不支持此功能",
        "(ง •̀_•́)ง ⚡" to "性能,Performance",
        "ᕦ(⚙ᗜ⚙)ᕤ ⚡" to "渲染与性能,Rendering & performance",
        "(ง •̀ᴗ•́)و ≫" to "帧率,FPS",
        "(⩺ᴗ⩹)っ ≫" to "帧率设置,Frame rate",
        "φ(•̀ω•́๑) ≫" to "自定义帧率,Custom frame rate",
        "(ง ◕ᴗ◕)ง ▣" to "帧率与分辨率",
        "( ⊙ᗜ⊙ ) ▣" to "分辨率,Resolution",
        "(⊚ᴗ⊚) ⊞" to "输出分辨率,Output resolution",
        "ᕙ(◉ᴗ◉)ᕗ ▣" to "渲染分辨率,Render resolution",
        "(◕ヮ◕) ✧" to "画质,Graphics,Graphics quality",
        "(⌣̩̩́_⌣̩̩̀)っ 🔎" to "画质细节",
        "(≚ᄌ≚)っ ◫" to "画质预设,Graphics preset,Quality preset",
        "(◕ᴗ◕) ✿" to "画面风格,Picture style",
        "(✧ω✧) ✦" to "光照与特效",
        "✧ヾ(˶˃⤙˂˶)ﾉ ✶" to "特效质量,Effects",
        "☼ (⩌ᴗ⩌) ☼" to "全局光照,Global illumination",
        "(￣ω￣) ▧" to "综合阴影质量,Overall shadow quality,阴影,阴影质量,Shadow quality,Shadows",
        "(⌒‿⌒) ▦" to "贴图,贴图质量,Texture quality,Textures",
        "(◕ᴗ◕✿) ♧" to "植被密度,Vegetation density,Foliage density",
        "(★ω★) ✨" to "极高,极致画质,Ultra",
        "(✧ω✧) ↑" to "高,画质优先,High",
        "(•‿•) ↔" to "中,均衡,均衡模式,Medium,Balanced",
        "(˘ω˘) ↓" to "低,性能优先,Low",
        "(งᐖ)ว ⚡⚡" to "极致性能",
        "(๑˃ᴗ˂)ﻭ ✓" to "开,开启,启用,On,Enable,Enabled",
        "(￣﹏￣) ×" to "关,禁用,Off,Disable,Disabled",
        "(づ•ᴗ•)づ ⟳" to "重新读取,刷新,Refresh,Reload,重新检测",
        "( ｡•̀ᴗ•́｡)っ 💾" to "保存,保存设置,Save,Save settings",
        "(•̀ᴗ•́)っ ✓" to "应用,应用设置,Apply,Apply settings",
        "(｡•̀ᴗ-)つ ↺" to "恢复档位,恢复首次切换前的游戏档位,Restore",
        "(↼_↼)つ ⌫" to "撤销修改,Undo",
        "(ﾉ≧∇≦)ﾉ ⏵" to "启动游戏,Launch game,Start game,Launch",
        "(ง ˙▿˙)ว ▶" to "启动",
        "(っ˘▽˘ς) ⇧" to "更新说明,Release notes,版本更新",
        "(˘･_･˘) ⓘ" to "设备信息,Device,设备",
        "(✿╹◡╹)っ ▣🎮" to "设备与游戏,Device & game",
        "(งᓀ‸ᓂ)ง ⓘ" to "游戏信息,Game info",
        "(ᵕ–ᵕ) ⚙" to "系统,System",
        "(•ᴗ•) ▣" to "屏幕,Display",
        "(ᵔ⤙ᵔ) ⌕" to "设备型号,Model",
        "(¬_¬) ▤" to "内存,Memory",
        "(▰˘◡˘▰) ⚡" to "处理器,CPU,Processor",
        "(｡⩌_⩌｡) ⟐" to "内核版本,Kernel",
        "(•㉨•) ♙" to "安卓版本,Android",
        "(｡•̀ᴗ-)つ ✧" to "初始化配置,Initialize",
        "ᕦ(ò_óˇ)ᕤ ↺" to "重新初始化,Re-initialize",
        "(•́ᴗ•̀) ⚠" to "未初始化,Not initialized",
        "(｡•́︿•̀｡) …" to "正在检测…,Checking…,加载中,Loading…",
        "(｡•́︿•̀｡) ↺" to "稍后再说,稍后,LATER,Later",
        "(ಠ_ಠ) ?" to "帮助,Help,教程,原神启动,Documentation",
        "( ˘▽˘)っ ♡" to "关于,About",
        "(ᵕᴗᵕ)⁾⁾♡" to "致谢,Credits",
        "(⁎˃ᴗ˂⁎) ✧" to "渲染分辨率增强,Render resolution boost",
        "⌖ (◍•̀◡•́◍)" to "渲染清晰度,Rendering clarity,渲染精度,Render precision",
        "(ↀωↀ)っ ⚡" to "帧生成,Frame generation,插帧",
        "༼ つ ◉_◉ ༽つ ≫" to "ANF 插帧,ANF frame generation",
        "(⊙_⊙)っ ⤢" to "超采样倍率,Supersampling scale",
        "(ꙬᴗꙬ)っ ⤢" to "ANF超分,ANF 超分,ANF super resolution",
        "(✪⩊✪)っ ▣" to "超分辨率",
        "(•̀ᴗ•́)っ 🩹" to "ANF补丁,ANF 补丁,ANF patch",
        "( •̀_•́ )っ 🚗" to "交通系统,Traffic / NPC density",
        "(ᵔ◡ᵔ)っ 📷" to "相机与载具,Camera & vehicle",
        "(づ￣ ³￣)づ ♫" to "声音,Audio",
        "(•ө•)っ ♪" to "语音语言,Voice language",
        "ᕕ( ᐛ )ᕗ ♬" to "输出模式,Output mode",
        "(~‾▽‾)~" to "屏幕抖动,Camera shake",
        "(ง'̀-'́)ง 💥" to "伤害显示,Damage numbers",
        "( • ᴗ • )っ 💬" to "对话头顶标识,Dialogue marker",
        "(˶˘ ³˘˶) ♥" to "角色状态栏,Player status bar",
        "(ÒωÓ) ♥" to "怪物状态栏,Monster status bar",
        "( •̀ᴗ•́ ) 🎯" to "锁定方式,Lock mode",
        "(ง ⩺_⩹)ง ⌖" to "手动锁定,Manual lock",
        "(•ᴗ•́)っ ⊕" to "辅助瞄准,Aim assist",
        "ヾ(⌐■_■)ノ♪" to "摇杆模式,Joystick mode",
        "( ᐢ•̀ᗜ•́ᐢ)っ 🎮" to "锁定与操作,Lock & controls",
        "(◎ω◎) ⟲" to "移动镜头修正,Auto camera correction",
        "◎ (◉_◉)っ ↶" to "按下锁定镜头回正,Recenter on lock",
        "⤾ (•̀‿•́)っ 🚗" to "自动驾驶回正相机,Auto-drive camera",
        "(•̀ᴗ•́)っ ♟" to "账号,Account",
        "(◕▿◕) ✷" to "画面锐化,Sharpening",
        "(˶ᵕᴗᵕ˶) ∿" to "反锯齿,抗锯齿,Anti-aliasing",
        "(◕ヮ◕)っ 🎨" to "色调预设,Tone preset",
        "ヾ(◐ᴗ◑)ﾉ ◈" to "色调映射,Tone mapping",
        "(◡‿◡) ◐" to "中间调,Midtones",
        "(¬_¬) ◕" to "暗部,Shadows",
        "(☆ω☆) ☀" to "画面亮度,Picture brightness",
        "(✦ᴗ✦) ✧" to "高光,Highlights",
        "❀ (⁀ᗢ⁀) ❀" to "泛光,Bloom",
        "(•_•)っ ◯" to "反射质量（SSR）,Reflection quality (SSR),反射质量",
        "(◉ω◉) ↔" to "景深,Depth of field",
        "(°▽°)っ ⛰" to "视野距离,View distance",
        "(◎⩊◎)っ ⇥" to "距离增强,Draw distance",
        "(⩕ω⩕)っ ⌂" to "场景质量",
        "(•̀ᴗ•́)つ ♪" to "Lumen光照增强,Lumen lighting enhancement",
        "(⌐■‿■)っ ▧" to "后处理,Post-processing",
        "(☀‿☾) ⤾" to "明暗模式,Appearance mode",
        "(◕‿◕) 🔵" to "湛蓝",
        "(◕‿◕) 🟢" to "翠绿",
        "(◕‿◕) 🟠" to "暖橙",
        "⎘ (˘ᵕ˘)っ" to "开放源代码许可,Open source licenses",
        "φ(._. )" to "继续编辑,Keep editing",
        "( ˘︹˘ )つ ×" to "放弃,Discard",
        "(×﹏×)っ 🔕" to "不再提示,Don't ask again",
        "(•́⤙•̀)つ ⌫" to "清除修改,Clear changes",
        "( ˘ᴗ˘ ) …" to "暂无修改,No changes",
        "(・_・;) ✎" to "尚未应用的修改,Unapplied changes",
        "(ﾟ▽ﾟ)っ ⇅" to "区服,Channel",
        "(≧▽≦)ﾉ ✨" to "特殊功能",
        "(⩌_⩌)ﾉ ☷" to "高级画质参数,Advanced graphics",
        "(☉ω☉)つ ◉" to "反虚化",
        "(≖_≖ )つ █" to "隐藏 UID,Hide UID",
        "(っ˘ω˘ς ) ⌛" to "敬请期待,Coming soon",
        "(＾ω＾) 👑" to "画质档位,Quality tiers",
        "ᕦ(•̀ᴗ•́)ᕤ ⤒" to "Frame rate cap,帧率上限",
        "(•̀ᴗ•́)つ ▶  ⌛  (ง •̀ᴗ•́)و ≫  /  (•̀_•́)つ ■ ↺" to "选好上限后切回游戏，等待几秒即可。实际帧率取决于场景和设备性能。恢复默认前，请先退出游戏。",
        "(っ˘▽˘ς) ⇧  ·  (≖_≖)つ 📷" to "-隐藏白银之城的镜头锁定和视野角度入口",
        "(っ˘▽˘ς) ⇧  ·  (•̀ᴗ•́)つ ▶ ≫" to "-白银之城帧率上限可在切回游戏后应用",
        "(っ˘▽˘ς) ⇧  ·  (づ•ω•)づ 🌐" to "-同步白银之城国服、B服与国际服适配",
        "(っ˘▽˘ς) ⇧  ·  (ﾉ◕ヮ◕)ﾉ*:･ﾟ♡" to "-新增颜文字语言 (ﾉ◕ヮ◕)ﾉ*:･ﾟ♡",
        "(▣_▣)っ ◈" to "MD3,Material Design 3",
        "(⌐⚙_⚙)っ" to "系统功能",
        "✧ (ↀ‿ↀ) ✧" to "光照质量,Lighting quality",
        "(｡◕‿◕｡)っ ◩" to "贴图流送,Texture streaming",
        "(ᓀ‿ᓂ)つ ↔" to "综合渲染距离,World streaming distance,缩放,Streaming",
        "(⌒o⌒) ♧" to "植被距离,Foliage distance",
        "(⋋_⋌) ▤" to "静态网格LOD,静态网格 LOD,Static mesh LOD",
        "˗ˏˋ ( ᵔ ⩊ ᵔ ) ˎˊ˗" to "均衡模式",
        "(๑•̀ㅁ•́๑)✧ ↑" to "画质优先",
        "(ง ᓀ‸ᓂ)ง ⏩" to "性能优先",
        "(ﾉ◉ヮ◉)ﾉ ✧✧" to "极致画质",
        "(•̀ᴗ-)و ⧖" to "等待引擎帧率控制初始化,Waiting for engine frame pacing",
        "(｡•́⤙•̀｡)っ ⚿" to "LSPosed 未授权,Vector 未授权,Xposed 未授权,LSPosed not authorized,Vector not authorized,Xposed not authorized",
        "⟡ (⌐◉ω◉) ⟡" to "LSPosed 已激活,Vector 已激活,Xposed 已激活,LSPosed active,Vector active,Xposed active",
        "( ._. )っ ⋯" to "当前配置不可用,Config unavailable",
        "☠ (⌐×_×) ☠" to "禁止,Forbidden",
        "(ó㉨ò)ﾉ ⓘ" to "版本号,Version",
        "(˘ʃƪ˘) ✉" to "许可,License",
        "ヾ(ᵔᗜᵔ)ﾉ (˶•⩊•˶) ᕦ(˘ᴗ˘)ᕤ" to "-丰富颜文字表情，减少不同界面文案的重复",
    ).flatMap { (face, aliases) -> aliases.split(',').map { it.lowercase(Locale.ROOT) to face } }.toMap()

    private val eyes = listOf(
        "•" to "•", "◕" to "◕", "ᵔ" to "ᵔ", "˘" to "˘",
        "≧" to "≦", "✧" to "✧", "◉" to "◉", "•̀" to "•́",
        "ꈍ" to "ꈍ", "✪" to "✪", "⊙" to "⊙", "•́" to "•̀",
        "¬" to "¬", "◔" to "◔", "╹" to "╹", "ᐢ" to "ᐢ",
    )
    private val mouths = listOf("ω", "ᴗ", "‿", "_", "ᵕ", "▽", "ヮ", "︿", "⩊", "⤙", "﹏", "ᴥ", "⌣", "ᗢ", "◡", "ε")
    private val cheeks = listOf("", "˶", "｡", "⁎", "๑", "˙", "⸝", "*")
    private val gestures = listOf(
        "" to "", "ヽ" to "ノ", "⊂" to "⊃", "ヾ" to "ﾉ",
        "ᕦ" to "ᕤ", "ʕ" to "ʔ", "" to "っ", "φ" to "",
    )
    private val charms = listOf("✦", "♡", "☽", "☆", "♧", "✿", "…", "♪", "⌁", "◎", "⟡", "⌕", "✶", "◇", "☼", "♬")

    private val phrases = listOf(
        Regex("失败|错误|异常|不可用|无法|缺失|未找到|未获得|不支持|failed|error|denied|required|unavailable|cannot|could not") to "⚠",
        Regex("等待|正在|加载|检测|初始化中|重试|pending|loading|waiting|checking|retry|applying") to "⌛",
        Regex("请先退出|请关闭游戏|重启|重新启动|restart|close the game") to "■ → ▶",
        Regex("是否|确认|您确定|确定要|请先|请授|\uFF1F|\\?|grant access|please") to "?",
        Regex("已保存|已写入|已授权|成功|完成|applied|saved|authorized|success|complete") to "✓",
        Regex("刷新率|限帧|帧生成|帧率|fps|frame rate|frame pacing|hz|上限") to "≫",
        Regex("色彩|饱和|亮度|阴影|对比|光照|色调|光线|color|shadow|contrast|lighting|hdr") to "✦",
        Regex("分辨率|画质|渲染|采样|缩放|原生|高清|resolution|sampling|quality|render|scale|native") to "▣",
        Regex("保存|写入|配置文件|备份|还原|恢复|save|write|restore|backup|config file") to "💾",
        Regex("权限|模块|作用域|lsposed|vector|root|permission|module") to "🔑",
        Regex("更新|新版本|优化|版本|update|release|version") to "⇧",
        Regex("纹理|贴图|模型|网格|texture|mesh|\\blod\\b") to "▦",
        Regex("粒子|特效|雾|光|粒度|particle|effects|fog|lighting") to "✧",
        Regex("阴影|反射|镜面|shadow|reflect|mirror") to "▧",
        Regex("距离|树木|植被|distance|foliage|vegetation") to "♧",
        Regex("温度|发热|temperature|heat") to "♨",
        Regex("省电|性能|加速|流畅|power|performance") to "⚡",
        Regex("范围|步进|range|steps?|以内|请输入|最多") to "✎",
        Regex("^(com|org|io|net)\\.") to "🔗",
        Regex("https?://|链接|link") to "↗",
    )
    private val number = Regex("[-+−]?\\d+(?:[./:]\\d+)*(?:[×x–~:-]\\d+(?:\\.\\d+)?)*(?:%|°|×)?")
    private val numericLabel = Regex("(?i)^(?:v\\s*)?[+−-]?\\d.*")
    private val punctuation = Regex("^[\\p{P}\\p{S}\\s]+$")

    fun render(text: String): String =
        if (text.isBlank()) text else text.lineSequence().joinToString("\n", transform = ::renderLine)

    private fun renderLine(line: String): String {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed == NAME || punctuation.matches(trimmed)) return line
        val key = trimmed.lowercase(Locale.ROOT)
        labels[key]?.let { return it }
        val symbol = phrases.firstOrNull { (pattern, _) -> pattern.containsMatchIn(key) }?.second
        val values = if (symbol != null || numericLabel.matches(trimmed)) {
            number.findAll(trimmed).take(4).joinToString(" · ") { it.value }
        } else {
            ""
        }

        // Keep the same expression when a counter or target value changes.
        val identity = if (values.isEmpty()) key else number.replace(key, "#")
        val face = expression(identity, symbol)
        return if (values.isEmpty()) face else "$face ⟨$values⟩"
    }

    private fun expression(identity: String, symbol: String?): String {
        val fingerprint = identity.fold(0x811c9dc5.toInt()) { hash, char ->
            (hash xor char.code) * 16777619
        }
        val (leftEye, rightEye) = eyes[fingerprint and 15]
        val mouth = mouths[(fingerprint ushr 4) and 15]
        val cheek = cheeks[(fingerprint ushr 8) and 7]
        val (leftHand, rightHand) = gestures[(fingerprint ushr 11) and 7]
        val charm = symbol ?: charms[(fingerprint ushr 14) and 15]
        return "$leftHand($cheek$leftEye$mouth$rightEye$cheek)$rightHand $charm"
    }
}

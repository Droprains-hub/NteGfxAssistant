package com.yunxi.ntegfx.ui.settings

import android.content.Context
import android.content.Intent

/**
 * 版本号彩蛋条目：游戏名 + 官网 + 这款游戏在安卓上可能使用的包名。
 *
 * 包名只用来判断「这台设备装没装这款游戏」：
 * - 装了 → 直接把游戏拉起来；
 * - 没装 → 打开对应的官网。
 *
 * 包名列表里多写几个渠道服没有副作用，写错/没装的包名只会让它走官网分支。
 * 记得同步在 AndroidManifest 的 <queries> 里登记这些包名，否则 Android 11+
 * 的包可见性限制会让 getLaunchIntentForPackage 永远返回 null。
 */
internal data class EasterEgg(
    val name: String,
    val url: String,
    val packages: List<String>,
)

/** 如果这款游戏已安装，返回可以直接拉起它的启动 Intent；没装返回 null。 */
internal fun EasterEgg.launchIntent(context: Context): Intent? {
    for (pkg in packages) {
        val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (intent != null) {
            return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return null
}

/** 连续点击版本号的彩蛋池：20 款二游，装了游戏就开游戏，没装就开官网。 */
internal val EASTER_EGGS: List<EasterEgg> = listOf(
    EasterEgg(
        name = "原神",
        url = "https://ys.mihoyo.com/",
        packages = listOf(
            "com.miHoYo.Yuanshen",
            "com.miHoYo.ys.bilibili",
            "com.miHoYo.GenshinImpact",
        ),
    ),
    EasterEgg(
        name = "崩坏：星穹铁道",
        url = "https://sr.mihoyo.com/",
        packages = listOf(
            "com.miHoYo.hkrpg",
            "com.miHoYo.hkrpg.bilibili",
            "com.HoYoverse.hkrpgoversea",
        ),
    ),
    EasterEgg(
        name = "绝区零",
        url = "https://zzz.mihoyo.com/",
        packages = listOf(
            "com.miHoYo.Nap",
            "com.miHoYo.Nap.bilibili",
            "com.HoYoverse.Nap",
        ),
    ),
    EasterEgg(
        name = "崩坏3",
        url = "https://www.bh3.com/",
        packages = listOf(
            "com.miHoYo.bh3",
            "com.miHoYo.bh3.mi",
            "com.tencent.tmgp.bh3",
            "com.miHoYo.bh3oversea",
        ),
    ),
    EasterEgg(
        name = "鸣潮",
        url = "https://mc.kurogames.com/",
        packages = listOf(
            "com.kurogame.mingchao",
            "com.kurogame.mingchao.bilibili",
            "com.kurogame.wutheringwaves.global",
        ),
    ),
    EasterEgg(
        name = "战双帕弥什",
        url = "https://pns.kurogames.com/",
        packages = listOf(
            "com.kurogame.haru.hero",
            "com.kurogame.gplay.punishing.grayraven.en",
        ),
    ),
    EasterEgg(
        name = "明日方舟",
        url = "https://ak.hypergryph.com/",
        packages = listOf(
            "com.hypergryph.arknights",
            "com.hypergryph.arknights.bilibili",
            "com.YoStarEN.Arknights",
        ),
    ),
    EasterEgg(
        name = "明日方舟：终末地",
        url = "https://endfield.hypergryph.com/",
        packages = listOf(
            "com.hypergryph.endfield",
        ),
    ),
    EasterEgg(
        name = "碧蓝航线",
        url = "https://game.bilibili.com/blhx/",
        packages = listOf(
            "com.tencent.tmgp.bilibili.blhx",
            "com.YoStarEN.AzurLane",
        ),
    ),
    EasterEgg(
        name = "蔚蓝档案",
        url = "https://bluearchive-cn.com/",
        packages = listOf(
            "com.RoamingStar.BlueArchive",
            "com.nexon.bluearchive",
        ),
    ),
    EasterEgg(
        name = "少女前线2：追放",
        url = "https://gf2.sunborngame.com/",
        packages = listOf(
            "com.Sunborn.SnqxExilium",
            "com.haoplay.game.and.exilium",
        ),
    ),
    EasterEgg(
        name = "尘白禁区",
        url = "https://www.cbjq.com/",
        packages = listOf(
            "com.seasun.snowbreak",
            "com.seasun.snowbreak.google",
        ),
    ),
    EasterEgg(
        name = "白荆回廊",
        url = "https://seed.qq.com/",
        packages = listOf(
            "com.tencent.gate",
        ),
    ),
    EasterEgg(
        name = "重返未来：1999",
        url = "https://re.bluepoch.com/",
        packages = listOf(
            "com.bluepoch.m.reverse1999",
            "com.bluepoch.m.en.reverse1999",
        ),
    ),
    EasterEgg(
        name = "无限暖暖",
        url = "https://infinitynikki.nuanpaper.com/",
        packages = listOf(
            "com.papegames.infinitynikki",
        ),
    ),
    EasterEgg(
        name = "幻塔",
        url = "https://ht.wanmei.com/",
        packages = listOf(
            "com.pwrd.hotta.laohu",
        ),
    ),
    EasterEgg(
        name = "深空之眼",
        url = "https://skzy.ys4fun.com/",
        packages = listOf(
            "com.yongshi.tenojo",
            "com.yongshi.tenojo.ys",
            "com.yongshi.tenojo.mi",
        ),
    ),
    EasterEgg(
        name = "无期迷途",
        url = "https://wqmt.aisnogames.com/",
        packages = listOf(
            "com.zy.wqmt.cn",
            "com.aisnogames.ptn",
        ),
    ),
    EasterEgg(
        name = "二重螺旋",
        url = "https://dna.yingxiong.com/",
        packages = listOf(
            "com.hero.dna.gf",
        ),
    ),
    EasterEgg(
        name = "异环",
        url = "https://yh.wanmei.com/",
        packages = listOf(
            "com.hottagames.yh.laohu",
            "com.hottagames.yh.bilibili",
            "tw.com.iwplay.nte",
            "com.hottagames.nte",
            "com.pwrd.yh.laohu",
        ),
    ),
)

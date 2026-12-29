<h1 align="center"><img src="./app/src/main/res/drawable-nodpi/app_icon_cat.png" width="46" height="46" align="absmiddle" alt=""> 鸢梦画质助手</h1>

<p align="center"><strong>Yuanmeng Graphics Assistant</strong>　·　Android 10+　·　V2.0.3 (219)　·　<a href="./README.en.md">English</a></p>

<p align="center">
  <a href="https://github.com/Droprains-hub/NteGfxAssistant/stargazers"><img src="https://img.shields.io/github/stars/Droprains-hub/NteGfxAssistant?style=for-the-badge&amp;label=Stars&amp;labelColor=323a4b&amp;color=b66a12" alt="GitHub Stars"></a>
  <a href="https://github.com/Droprains-hub/NteGfxAssistant/forks"><img src="https://img.shields.io/github/forks/Droprains-hub/NteGfxAssistant?style=for-the-badge&amp;label=Forks&amp;labelColor=323a4b&amp;color=5365b7" alt="GitHub Forks"></a>
  <a href="https://github.com/Droprains-hub/NteGfxAssistant/releases"><img src="https://img.shields.io/github/downloads/Droprains-hub/NteGfxAssistant/total?style=for-the-badge&amp;label=Downloads&amp;labelColor=323a4b&amp;color=057b76" alt="Release 附件总下载量"></a>
  <a href="https://github.com/Droprains-hub/NteGfxAssistant/releases/latest"><img src="https://img.shields.io/github/v/release/Droprains-hub/NteGfxAssistant?style=for-the-badge&amp;label=Release&amp;labelColor=323a4b&amp;color=2967b5" alt="最新正式版本"></a>
  <a href="https://github.com/Droprains-hub/NteGfxAssistant/commits/main/"><img src="https://img.shields.io/github/last-commit/Droprains-hub/NteGfxAssistant/main?style=for-the-badge&amp;label=Updated&amp;labelColor=323a4b&amp;color=7055b1" alt="main 分支最近提交"></a>
  <br>
  <a href="./build.gradle.kts"><img src="https://img.shields.io/badge/Kotlin-2.2.21-7650cc?style=flat-square&amp;logo=kotlin&amp;logoColor=white&amp;labelColor=323a4b" alt="Kotlin 2.2.21"></a>
  <a href="./app/build.gradle.kts"><img src="https://img.shields.io/badge/C%2B%2B-17-1864ab?style=flat-square&amp;logo=cplusplus&amp;logoColor=white&amp;labelColor=323a4b" alt="C++17"></a>
  <a href="./app/build.gradle.kts"><img src="https://img.shields.io/badge/Jetpack%20Compose-BOM%202025.12.01-107669?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=white&amp;labelColor=323a4b" alt="Jetpack Compose BOM 2025.12.01"></a>
  <a href="./gradle/wrapper/gradle-wrapper.properties"><img src="https://img.shields.io/badge/Gradle-8.13-14778a?style=flat-square&amp;logo=gradle&amp;logoColor=white&amp;labelColor=323a4b" alt="Gradle 8.13"></a>
</p>

## 项目简介

鸢梦画质助手（原「异环画质助手」）是一款面向 **Android 10 及以上版本**的画质增强工具，为多款二次元游戏提供帧率、渲染分辨率与场景细节配置等功能

使用前请查阅[各游戏的公平运营规定](#公平游戏与账号风险)。

## 公平游戏与账号风险

| 游戏 | 第三方工具相关规定 | 原文 |
| :--- | :--- | :--- |
| 异环 | <br>严禁使用任何第三方工具破坏游戏公平性。我们将严厉打击使用外挂、加速器、作弊软件、宏脚本等非法工具的行为，这些行为包括但不限于自动挂机、技能加速、无敌模式、瞬移、修改游戏数据等操作。一经查实，我们将视违规严重程度及违规次数，采取包括但不限于扣除违规收益、冻结游戏账号、永久封禁游戏账号等措施。 | [「共存测试」声明](https://yh.wanmei.com/news/gamebroad/20260202/260701.html)<br>[公测后处罚公示](https://yh.wanmei.com/news/gamebroad/20260508/262119.html) |
| 鸣潮 | 严禁利用任何第三方工具破坏游戏体验。我们将严厉打击使用外挂、加速器、作弊软件、宏脚本等违规工具的行为，这些行为包括但不限于自动挂机、技能加速、无敌模式、瞬移、修改游戏数据等操作。一经查证，我们将视违规情况和次数，采取包括但不限于扣除违规收益、冻结或永久封禁游戏账号等措施。 | [公平运营声明](https://mc.kurogames.com/main/news/detail/733) |
| 原神 | 请勿使用外挂、脚本等第三方工具修改游戏数据。 | [用户协议（第十、十九节）](https://ys.mihoyo.com/main/company/agreement)<br>[第三方工具处理公示](https://www.miyoushe.com/ys/article/80479414) |
| 崩坏：星穹铁道 | 严禁使用外挂、加速器、脚本或其他破坏游戏公平性的第三方工具。 | [公平运营声明](https://sr.mihoyo.com/news/111246?nav=news&type=notice) |
| 绝区零 | 严禁使用外挂、加速器或其他破坏游戏公平性的任何第三方工具。 | [公平运营声明](https://zzz.mihoyo.com/news/124598) |
| 白银之城 | 禁止使用第三方辅助工具，或自动挂机、模拟操作、修改数据等软件。 | [公平运营声明](https://silverpalace.leyuansu.com/zh-cn/newsDetail?id=25)<br>[用户协议（6.3）](https://silverpalace.leyuansu.com/zh-cn/terms-of-service)<br>[处罚公示](https://silverpalace.leyuansu.com/zh-cn/newsDetail?id=55) |
| 明日方舟：终末地 | 禁止游戏中使用外挂、第三方工具 | [公平运营声明](https://endfield.hypergryph.com/news/5907)<br>[封禁处理公示](https://endfield.hypergryph.com/news/9334) |
| 蓝色星原：旅谣 | 禁止在游戏中使用外挂、第三方工具 | [公平运营说明](https://azurpromilia.manjuu.com/home/news/detail/912766784682201088)<br>[违规处理公告](https://azurpromilia.manjuu.com/home/news/detail/924433183263559680) |
| 星布谷地 | 严禁制作或使用破坏游戏公平性的第三方工具或程序 | [公平运营声明（米游社）](https://www.miyoushe.com/planet/article/79873166) |

> **使用提示**　您应充分了解并自愿承担使用本工具可能带来的所有风险，继续使用即代表您同意此协议。

## 支持游戏

| 游戏 | 可选区服 | 客户端版本 |
| :--- | :--- | :---: |
| 异环 | 官服、B 服、国际服 | `1.6.x` |
| 鸣潮 | 官服、B 服、国际服 | `4.0.x` |
| 原神 | 官服、B 服 | `7.3.x` |
| 崩坏：星穹铁道 | 官服 | — |
| 绝区零 | 官服 | `3.4.0` |
| 白银之城 | 官服、B 服、国际服 | — |
| 明日方舟：终末地 | 官服、B 服、台服/国际服 | `1.7.2` |
| 蓝色星原 | 官服、B 服、台服 | — |
| 星布谷地 | 官服、B 服、国际服 | `1.0.x` |

## 游戏功能对照表

| 游戏 | 游戏<br>帧率 | 渲染<br>分辨率 | 高级参数 |视野距离 | 反虚化 | 隐藏 UID | 第一人称 | PC UI | 自定义<br>登录音乐 | 自定义<br>登录背景 | 扩展<br>帧率菜单 |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **异环** | ✓  |  ✓ |  ✓ |  ✓ | ✓ | ✓ | 无需 |  —   | ✓ |  视频 | — |
| **鸣潮** | ✓ |  ✓ | ✓ |  ✓ | ✓ | ✓ | ✓ | — | ✓ | 场景 | ✓ |
| **原神** |  ✓ | ✓ | ✕ |  ✓ | ✓ | ✓ | — | ✓ | — | — | ✓ |
| **星穹铁道** | ✓ | ✓ | — | — | ✓ | ✓ | — | ✓ | — | — | ✓ |
| **绝区零** | — | ✓ | — | — | ✓ | ✓ | — | — | — | — | ✓ |
| **白银之城** | ✓ | ✓ | — | — | — | — | — | — | — | — | 官服 |
| **终末地** | ✓ | 测试 | — | — | ✓ | ✓ | — | ✓ | — | — | — |
| **蓝色星原** | ✓ | ✓ | — | — | — | — | — | — | — | — | — |
| **星布谷地** | ✓ | ✓ | — | — | — | — | — | — | — | — | — |

## 鸣潮 MOD 说明

项目对《鸣潮》`4.0.x` 版本内置 MOD  **5 名角色、6 款外观**

> **仓库说明**　仓库仅收录外观预览图，不含服装模型和贴图，请自行获取相关资源

| 尤诺 · 桃月流羽（测试） | 守岸人 · 澄灵海色（测试） | 绯雪 · 绯提梦雪 |
| :---: | :---: | :---: |
| [<img src="./docs/figures/wuwa/iuno-peach-moon.webp" alt="尤诺 · 桃月流羽（测试）外观预览" width="243">](./docs/figures/wuwa/iuno-peach-moon.webp) | [<img src="./docs/figures/wuwa/shorekeeper-clear-sea.webp" alt="守岸人 · 澄灵海色（测试）外观预览" width="108">](./docs/figures/wuwa/shorekeeper-clear-sea.webp) | [<img src="./docs/figures/wuwa/feixue-scarlet-snow.webp" alt="绯雪 · 绯提梦雪外观预览" width="170">](./docs/figures/wuwa/feixue-scarlet-snow.webp) |
| **女漂泊者 · 银发侦探** | **琳奈 · 圣诞套装（短袜）** | **琳奈 · 圣诞套装（长筒袜）** |
| [<img src="./docs/figures/wuwa/rover-silver-detective.webp" alt="女漂泊者 · 银发侦探外观预览" width="162">](./docs/figures/wuwa/rover-silver-detective.webp) | [<img src="./docs/figures/wuwa/lynae-christmas-short.webp" alt="琳奈 · 圣诞套装（短袜）外观预览" width="162">](./docs/figures/wuwa/lynae-christmas-short.webp) | [<img src="./docs/figures/wuwa/lynae-christmas-long.webp" alt="琳奈 · 圣诞套装（长筒袜）外观预览" width="162">](./docs/figures/wuwa/lynae-christmas-long.webp) |

## 工程结构

![模块关系示意图：Compose 界面与状态管理、客户端和版本规则、画质参数、游戏专属配置及原生模块](./docs/figures/modules.svg)

项目采用 Kotlin、Jetpack Compose 和 Material 3 构建界面。[导航布局](./app/src/main/java/com/yunxi/ntegfx/ui/NteApp.kt)根据可用窗口宽度切换，低于 600 dp 时使用底部导航，达到 600 dp 后使用侧栏，达到 1000 dp 后展开宽侧栏。

[AppViewModel](./app/src/main/java/com/yunxi/ntegfx/ui/AppViewModel.kt) 管理当前客户端、配置草稿和界面状态。[AppPrefs](./app/src/main/java/com/yunxi/ntegfx/core/prefs/AppPrefs.kt) 使用 Preferences DataStore 持久化主题、语言和各游戏上次选择的区服，并通过 Kotlin Flow 向界面分发变更。

## 构建

### 开发环境

| 组件 | 版本与用途 |
| :--- | :--- |
| Android SDK | 安装 Android SDK Platform 36。最低 API 29，编译和目标 API 36 |
| Java | 已在 JDK 21 上验证，Java 与 Kotlin 的 JVM 字节码目标均为 17 |
| Gradle | [Gradle Wrapper](./gradle/wrapper/gradle-wrapper.properties) 固定为 8.13，无需全局安装 Gradle |
| 构建插件 | [Android Gradle Plugin 8.13.2、Kotlin 和 Compose 编译器插件 2.2.21](./build.gradle.kts) |
| Android NDK | 默认版本 `27.3.13750724`，使用 Clang 编译 C11 和 C++17，目标 ABI 为 `arm64-v8a` |

### 准备工程

1. 解压源码，在包含 [settings.gradle.kts](./settings.gradle.kts) 和 `gradlew` 的工程根目录打开终端。
2. 将 `JAVA_HOME` 指向 JDK 根目录。通过 `ANDROID_HOME` 指定 Android SDK 路径，或在根目录的 `local.properties` 中设置 `sdk.dir`。
3. 通过 SDK Manager 安装所需的 SDK Platform 和 NDK。原生构建任务优先读取 `ANDROID_NDK_HOME`，未设置时使用 SDK 目录下的 `ndk/27.3.13750724`。
4. 保留根目录的 [RELEASE_NOTES.md](./RELEASE_NOTES.md)、Gradle Wrapper 文件和 `app/libs/libxposed-api-102.jar`。构建脚本会校验更新说明的标题和正文，并写入 `BuildConfig.RELEASE_NOTES`。本地 JAR 仅用于编译。

### 编译与验证

在 Windows PowerShell 中依次执行以下命令。macOS 和 Linux 下将 `.\gradlew.bat` 替换为 `sh ./gradlew`。首次构建需要下载本机尚未缓存的 Gradle 发行包和依赖项。

~~~powershell
# 检查 Gradle 与 JVM 版本
.\gradlew.bat --version

# 运行 Release 变体的本地单元测试
.\gradlew.bat :app:testReleaseUnitTest

# 编译并打包 Release APK
.\gradlew.bat :app:assembleRelease
~~~

[应用构建脚本](./app/build.gradle.kts)在 Release 构建中启用 R8 代码压缩和资源缩减，并自动编译两个原生模块。可单独执行原生任务来定位编译错误。

~~~powershell
.\gradlew.bat :app:buildZenlessUnity :app:buildSilverMenu
~~~

| 产物 | 相对工程根目录的路径 |
| :--- | :--- |
| Release APK | `app/build/outputs/apk/release/鸢梦画质助手-V2.0.3-release.apk` |
| 单元测试报告 | `app/build/reports/tests/testReleaseUnitTest/index.html` |
| JUnit XML 结果 | `app/build/test-results/testReleaseUnitTest/` |

**签名**　公开工程默认生成未签名的 Release APK，安装前需自行签名。

### 常见构建问题

- **找不到 SDK 或 Clang**　检查 SDK 路径与 NDK 版本。`ANDROID_NDK_HOME` 应指向包含 `toolchains` 的 NDK 版本目录。
- **Windows 测试进程找不到已编译的类**　将工程移至较短的纯英文路径后重新执行单元测试。
- **部分用例被跳过**　部分测试依赖外部样本、模型或系统工具。查看 JUnit 报告中的跳过记录，确认本次验证覆盖了哪些场景。

## Star History

<p align="center">
  <a href="https://www.star-history.com/?repos=Droprains-hub%2FNteGfxAssistant&amp;type=date&amp;legend=top-left">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=Droprains-hub/NteGfxAssistant&amp;type=date&amp;theme=dark&amp;legend=top-left">
      <img src="https://api.star-history.com/chart?repos=Droprains-hub/NteGfxAssistant&amp;type=date&amp;legend=top-left" alt="鸢梦画质助手 GitHub Star 数量随时间的变化" width="800">
    </picture>
  </a>
</p>

## 许可

项目自有代码采用 [MIT](./LICENSE)。Wuthering Visuals 保留 [Apache-2.0](./app/src/main/assets/licenses/wuwa-LICENSE.txt) 与 [NOTICE](./app/src/main/assets/licenses/wuwa-NOTICE.txt)。[bcdec](./app/src/main/assets/licenses/bcdec-LICENSE.txt)、[And64InlineHook](./app/src/main/cpp/And64InlineHook.hpp) 和 [shadowhook](./app/src/main/cpp/shadowhook.h) 遵循各自许可。

游戏名称、图标及第三方资源归各自权利人所有。本项目与游戏开发商、发行商无隶属关系。请遵守相关游戏的使用规则。

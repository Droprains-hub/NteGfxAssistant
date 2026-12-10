# 异环画质助手 · NteGfxAssistant

[简体中文](#简体中文) · [English](#english) · [v1.9.8-ZMD 源码发布 / Source release](https://github.com/Droprains-hub/NteGfxAssistant/releases/tag/v1.9.8-ZMD)

## 简体中文

面向已 Root 的 Android 设备的开源画质助手，以《异环》的画质配置为主。软件免费，界面支持中英文、明暗模式和 Material Design 3 / 极光主题。部分功能需要 LSPosed，实际支持取决于游戏、设备和版本。

### 异环（Neverness to Everness）

- **渲染与帧率** 可调 0.35×–3.5× 内部渲染倍率、帧率上限、抗锯齿方式、锐化和色彩参数。
- **画质与场景** 可分别调整视距、植被、贴图、材质、阴影和后处理，也可调节城市 NPC 和车流密度。
- **区服支持** 自动识别官服、哔哩哔哩服、台服与国际服的安装状态，并切换对应的配置目录。
- **配置管理** 支持初始化、重写、一键恢复和诊断日志导出。通过 `su` 写入，兼容 KernelSU、Magisk 等环境，采用原子替换并锁定为只读。
- **实验性 ANF 补丁** 可单独启用或移除，也可随配置一键还原。

### 其他游戏

| 游戏 | 支持功能 |
| --- | --- |
| 蓝色星原 | 帧率上限、渲染分辨率增强与自定义分辨率 |
| 星布谷地 | 帧率上限，渲染分辨率增强提供 1K、2K、3K 与设备分辨率四档 |
| 明日方舟：终末地 | 实时设置帧率上限并读取当前帧率 |

### 构建

需要 JDK 17 或更新版本及 Android SDK 36。仓库的 Gradle Wrapper 使用 Gradle 8.13。

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- 发布签名可通过项目根目录的本地 `keystore.properties` 配置，请使用自己的签名文件与口令。
- 《异环》配置写入需要在本地 Gradle 配置中提供 `ntegfxGameIniKeyHex`（64 个十六进制字符）。配置密钥后，构建的 APK 会包含该密钥，请仅在本地使用。
- 初始化《异环》配置时，需在本地 `app/src/main/assets/config/` 提供 `Engine.ini`、`DeviceProfiles.ini` 和 `GameUserSettings.ini`。公开源码未内置这些模板。
- 公告和更新检查默认关闭。自行部署服务后，可在本地设置 `AppPrefs.kt` 的 `DEFAULT_API_BASE_URL`，并使用 HTTPS。

### 免责声明

本项目仅供学习与技术研究使用。修改游戏文件可能违反游戏用户协议，存在账号风险，请自行评估并承担后果。项目与游戏开发商、发行商无关。

## English

A free, open-source graphics tool for rooted Android devices, focused on configuring Neverness to Everness. The interface supports Chinese and English, light and dark modes, and Material Design 3 and Aurora themes. Some features require LSPosed. Availability depends on the game, device, and version.

### Neverness to Everness

- **Rendering and frame rate** Set the internal render scale from 0.35× to 3.5× and adjust the frame-rate limit, anti-aliasing, sharpening, and color settings.
- **Graphics and scene settings** Tune view distance, foliage, textures, materials, shadows, and post-processing separately. Adjust city NPC and vehicle density.
- **Supported clients** Detects mainland official, Bilibili, Taiwan, and global installations and selects the appropriate configuration directory.
- **Configuration management** Initialize, rewrite, or restore configuration files and export diagnostic logs. The app uses `su` through environments such as KernelSU or Magisk, writes files atomically, and locks them as read-only.
- **Experimental ANF patch** Enable or remove it separately, or remove it when restoring the configuration.

### Other games

| Game | Supported features |
| --- | --- |
| Azur Promilia | Frame-rate limits, render resolution boost, and custom resolution |
| Petit Planet | Frame-rate limits and render resolution boost with 1K, 2K, 3K, and device resolution presets |
| Arknights: Endfield | Live frame-rate limit adjustment and current FPS readout |

### Build

Use JDK 17 or later and Android SDK 36. The project's Gradle Wrapper uses Gradle 8.13.

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- To sign a release build, provide your own signing file and passwords in a local `keystore.properties` at the project root.
- To write Neverness to Everness configuration files, set the `ntegfxGameIniKeyHex` property in your local Gradle configuration to a 64-character hexadecimal key. Builds configured with a key embed it in the APK and should be kept for local use.
- To initialize Neverness to Everness settings, supply `Engine.ini`, `DeviceProfiles.ini`, and `GameUserSettings.ini` locally under `app/src/main/assets/config/`. The public source does not bundle these templates.
- Announcements and update checks are off by default. If you deploy your own service, set `DEFAULT_API_BASE_URL` in `AppPrefs.kt` locally and use HTTPS.

### Disclaimer

This project is intended for learning and technical research. Modifying game files may violate the game's terms of service and put your account at risk. This project is unaffiliated with the game developers and publishers.

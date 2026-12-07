# 异环画质助手 · NteGfxAssistant

[简体中文](#简体中文) · [English](#english) · [v1.9.3-ZMD 源码发布 / Source release](https://github.com/Droprains-hub/NteGfxAssistant/releases/tag/v1.9.3-ZMD)

## 简体中文

为已 Root 的 Android 设备提供渲染分辨率、帧率和其他画质参数的可视化调节。软件开源免费。界面支持中英文、明暗模式和 Material Design 3 / 极光主题。部分功能需要 LSPosed，实际支持取决于游戏、设备和版本。

| 游戏 | 主要功能 |
| --- | --- |
| 异环 | 调整渲染倍率、帧率、色彩和交通密度。可分别调整视距、植被、贴图、材质与后处理。 |
| 蓝色星原 | 设置帧率上限，开启渲染分辨率增强。 |
| 星布谷地 | 设置帧率上限，开启渲染分辨率增强。 |
| 明日方舟：终末地 | 设置帧率上限，选择渲染分辨率档位。 |

《异环》支持官服、哔哩哔哩服、台服与国际服，可自动识别安装状态并切换配置目录。配置管理包括初始化、重写、一键恢复和日志导出。写入兼容 KernelSU、Magisk 等提供的 `su` 环境，采用原子替换并锁定为只读。实验性 ANF 补丁可单独启用或移除，也可随配置一键还原。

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

An open-source graphics tool for rooted Android devices. It provides visual controls for render resolution, frame rate, and other graphics settings. The interface supports Chinese and English, light and dark modes, and Material Design 3 and Aurora themes. Some features require LSPosed. Availability depends on the game, device, and version.

| Game | Features |
| --- | --- |
| Neverness to Everness | Render scale, frame rate, color grading, and traffic density. Separate controls for view distance, foliage, textures, materials, and post-processing. |
| Azur Promilia | Frame-rate limits and a render resolution boost. |
| Petit Planet | Frame-rate limits and a render resolution boost. |
| Arknights: Endfield | Frame-rate limits and render resolution presets. |

For Neverness to Everness, the app detects installations and switches configuration paths for the mainland official, Bilibili, Taiwan, and global clients. It can initialize, rewrite, and restore configuration files, and export logs. It works with `su` environments such as KernelSU or Magisk, writes configuration files atomically, and locks them as read-only. The experimental ANF patch can be toggled separately or removed when restoring settings.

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

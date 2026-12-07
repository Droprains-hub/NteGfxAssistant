# 异环画质助手 · NteGfxAssistant

面向《异环》（Neverness to Everness）Android 版的 Root 级画质配置工具，以可视化界面替代手工编辑 Unreal Engine 配置文件。软件开源免费。

当前版本：**v1.9.3-ZMD**（versionCode 195）

## 功能特性

- **多渠道支持**：官服 / 哔哩哔哩服 / 台服 / 国际服，自动识别安装状态并切换配置目录
- **画质参数可视化调节**：帧率、渲染分辨率、色彩分级等参数图形化配置，无需手改 ini
- **自定义画质档位**：视距、植被、贴图纹理、材质、后处理可逐项调整，不受整体预设覆盖
- **交通系统**：单独调节城市 NPC、行人与车流密度
- **ANF 补丁开关**：可一键注入 / 移除游戏的 ANF 二进制补丁（实验性功能，取决于设备与游戏版本）
- **Root 文件操作**：兼容 KernelSU / Magisk 等 su 环境，配置写入以原子替换方式进行并锁定只读
- **配置管理**：初始化、重写、一键恢复（同时还原 ANF 补丁）、运行日志导出
- **可选联网能力**：公告、更新检查（默认关闭，部署服务后可在构建时配置）
- **界面**：Material Design 3 + 极光主题、中英双语、明暗模式

## 构建

环境要求：JDK 17+、Android SDK（compileSdk 36）、Gradle 8.13

```bash
# 调试构建
./gradlew :app:assembleDebug

# 发布构建（需自行配置签名）
./gradlew :app:assembleRelease
```

### 本地构建配置

- 调试构建可直接编译。发布签名可在本地根目录的 `keystore.properties` 提供，使用自己的签名文件和口令。
- 异环配置写入需要在用户自己的 Gradle 配置中提供 `ntegfxGameIniKeyHex`（64 个十六进制字符）。配置密钥后，构建的 APK 会包含该密钥，请仅在本地使用。
- 初始化还需要在本地 `app/src/main/assets/config/` 提供 `Engine.ini`、`DeviceProfiles.ini`、`GameUserSettings.ini`。公开源码默认没有这些模板。
- 自行部署服务时，可在本地修改 `AppPrefs.kt` 的 `DEFAULT_API_BASE_URL`，并使用 HTTPS。

## 免责声明

本项目仅供学习与技术研究使用。修改游戏文件可能违反游戏用户协议，存在账号风险，请自行评估并承担后果。项目与游戏开发商、发行商无任何关联。

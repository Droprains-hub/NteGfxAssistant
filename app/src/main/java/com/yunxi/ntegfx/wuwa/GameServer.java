// Adapted for NteGfxAssistant from Wuthering Visuals (Apache-2.0), 2026 云熙遇椿.
package com.yunxi.ntegfx.wuwa;

import java.util.Arrays;
import java.util.List;

public enum GameServer {
    CHINA_OFFICIAL("官服", "com.kurogame.mingchao"),
    CHINA_BILIBILI("B服", "com.kurogame.mingchao.bilibili"),
    GLOBAL("国际服（含台港澳）", "com.kurogame.wutheringwaves.global");

    // The public project omits the bundled model assets.
    public static final boolean MODS_AVAILABLE = false;

    public static final String CONFIG_SUFFIX =
            "/files/UE4Game/Client/Client/Saved/Config/Android";
    public static final String CLIENT_SUFFIX =
            "/files/UE4Game/Client";
    public static final String FILES_SUFFIX = "/files";

    private final String displayName;
    private final String packageName;

    GameServer(String displayName, String packageName) {
        this.displayName = displayName;
        this.packageName = packageName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getConfigDirectory() {
        return "/storage/emulated/0/Android/data/" + packageName + CONFIG_SUFFIX;
    }

    public String getClientDirectory() {
        return "/storage/emulated/0/Android/data/" + packageName + CLIENT_SUFFIX;
    }

    /** The game's external files directory, shared with the LSPosed payload. */
    public String getFilesDirectory() {
        return "/storage/emulated/0/Android/data/" + packageName + FILES_SUFFIX;
    }

    public String getModDirectory() {
        return getFilesDirectory() + LoginTexture.SAVED;
    }

    // Keep existing official profiles and local imports in their original locations.
    public String getSettingsName() {
        return this == CHINA_OFFICIAL ? "wuwa_presets" : "wuwa_" + packageName;
    }

    String modStorageName(String name) {
        return this == CHINA_OFFICIAL ? name : name + "-" + packageName;
    }

    public String getTargetLabel() {
        return "当前目标：" + displayName + " (" + packageName + ")";
    }

    public static GameServer fromPackageName(String packageName) {
        if (packageName == null) return null;
        for (GameServer server : values()) {
            if (server.packageName.equals(packageName)) return server;
        }
        return null;
    }

    // All patch releases use the same APK version rule. Resource updates are independent.
    private static final java.util.regex.Pattern VERSION_40 =
            java.util.regex.Pattern.compile("4\\.0\\.[0-9]+");

    public static boolean supportsConfiguration(String packageName, String version) {
        return fromPackageName(packageName) != null && version != null && VERSION_40.matcher(version).matches();
    }

    public static boolean supportsModule(String packageName, String version) {
        return supportsConfiguration(packageName, version);
    }

    public static boolean supportsLoginMedia(String packageName, String version) {
        return supportsConfiguration(packageName, version);
    }

    public static boolean supportsLoginCustomization(String packageName) {
        return fromPackageName(packageName) != null;
    }

    public static boolean supportsFrameMenu(String packageName, String version) {
        return supportsConfiguration(packageName, version);
    }

    public static boolean supportsLoginTextures(String packageName, String version) {
        return supportsConfiguration(packageName, version);
    }

    public static List<GameServer> all() {
        return Arrays.asList(values());
    }
}

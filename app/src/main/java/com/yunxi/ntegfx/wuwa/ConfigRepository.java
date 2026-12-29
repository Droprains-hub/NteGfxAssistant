// Adapted for NteGfxAssistant from Wuthering Visuals (Apache-2.0), 2026 云熙遇椿.
package com.yunxi.ntegfx.wuwa;

import com.yunxi.ntegfx.data.GameVersionNotice;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.text.SimpleDateFormat;
import java.nio.charset.StandardCharsets;

public final class ConfigRepository {
    public static final String ENGINE_FILE = "Engine.ini";
    public static final String DEVICE_PROFILE_FILE = "DeviceProfiles.ini";
    public static final String GAME_USER_SETTINGS_FILE = "GameUserSettings.ini";
    public static final String COMMAND_LINE_FILE = "UE4CommandLine.txt";
    public static final String HOOK_DIRECTORY_NAME = "wuwa_hook";
    public static final String HOOK_LOGIN_ROLES_FILE = "login_roles";
    public static final String FIRST_PERSON_FILE = "first_person";
    public static final String LOADING_BACKGROUND_PATH = "UE4Game/Client/Client/Saved/NteLoadingBackground.png";
    public static final String HOOK_MODE_FILE = "mode";
    public static final String HOOK_PARAMS_FILE = "params.txt";
    public static final String HOOK_STATE_FILE = "state.txt";
    public static final String HOOK_MENU_FPS_FILE = "menu120";
    public static final String HOOK_MENU_QUALITY_FILE = "menu_quality";
    public static final String HOOK_NATIVE_120_FILE = "native120";
    public static final String HOOK_ANTI_FADE_FILE = "anti_fade";
    public static final String HOOK_ANTI_FADE_GLOBAL_FILE = "anti_fade_global";
    public static final String HOOK_ANTI_FADE_CHAR_FILE = "anti_fade_char";
    public static final String HOOK_CURRENT_CHAR_FILE = "current_char";
    public static final String HOOK_CHAR_LIST_FILE = "char_list";
    public static final String HOOK_TARGET_FPS_FILE = "targetfps";
    public static final String HOOK_PLOT_FPS_FILE = "plot_fps";
    public static final String HOOK_EFFECT_FPS_FILE = "effect_fps";
    public static final String HOOK_UID_FLAG_FILE = "uid_hide";
    public static final String HOOK_UID_MATCH_FILE = "uid_match";
    /**
     * 右下角特征码判据：只按屏幕位置识别，不依赖控件名（控件名每个会话都会变）。
     * 参数是相对屏幕宽高的比例——特征码水印固定在右下角，实测其文本框锚点在
     * x≈0.88W / y≈0.99H，而同一行的等级文本在 y≈0.95H，因此取 0.86/0.965 作为分界；
     * 载荷只对 UIText 组件生效，且仅在大世界内启用。
     */
    public static final String HOOK_UID_MATCH_DEFAULT = "@corner=0.86,0.965";
    public static final String HOOK_MODE_EXTREME = "extreme";
    public static final String HOOK_MODE_LIMIT = "limit";
    private static final String LEGACY_DEVICE_PROFILE_FILE = "DeviceProfile.ini";

    public static final boolean PRESETS_AVAILABLE = false;
    private static final int NORMAL_TIMEOUT_SECONDS = 30;

    private final Context appContext;
    private final PrivilegeManager privilegeManager;

    public ConfigRepository(Context context, PrivilegeManager privilegeManager) {
        this.appContext = context.getApplicationContext();
        this.privilegeManager = privilegeManager;
    }

    public void forceStop(GameServer server) throws OperationException {
        forceStopAndWait(server, "强制关闭游戏");
    }

    public void deleteModifiedFiles(GameServer server) throws OperationException {
        String config = server.getConfigDirectory() + "/";
        String hook = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME + "/";
        StringBuilder script = new StringBuilder("rm -f -- ")
                .append(q(server.getClientDirectory() + "/" + COMMAND_LINE_FILE));
        for (String name : new String[]{
                ENGINE_FILE, DEVICE_PROFILE_FILE, LEGACY_DEVICE_PROFILE_FILE, GAME_USER_SETTINGS_FILE
        }) {
            script.append(' ').append(q(config + name));
        }
        for (String name : new String[]{
                "enabled", "active.conf", HOOK_MODE_FILE, HOOK_PARAMS_FILE, HOOK_NATIVE_120_FILE, HOOK_MENU_FPS_FILE, HOOK_MENU_QUALITY_FILE,
                HOOK_TARGET_FPS_FILE, HOOK_PLOT_FPS_FILE, HOOK_EFFECT_FPS_FILE, HOOK_ANTI_FADE_FILE, HOOK_ANTI_FADE_GLOBAL_FILE,
                HOOK_ANTI_FADE_CHAR_FILE, HOOK_UID_FLAG_FILE, HOOK_UID_MATCH_FILE, LoginMusic.FLAG,
                HOOK_LOGIN_ROLES_FILE, FIRST_PERSON_FILE, "ui_spoof", "ui_spoof_off"
        }) {
            script.append(' ').append(q(hook + name));
        }
        {
            // Forget the in-game choice only on a full reset, not when the switch is disabled.
            script.append(' ').append(q(server.getFilesDirectory() + WuwaDistances.PATH));
            script.append(' ').append(q(server.getFilesDirectory() + WuwaDetails.PATH));
            script.append(' ').append(q(server.getFilesDirectory() + "/" + LoginMusic.CUSTOM_PATH));
            script.append(' ').append(q(server.getFilesDirectory() + "/" + LOADING_BACKGROUND_PATH));
            for (LoginTexture slot : LoginTexture.values()) {
                script.append(' ').append(q(server.getFilesDirectory() + LoginTexture.SAVED + slot.filename));
            }
            script.append(" && ").append(HanfuPreset.clear(server.getModDirectory()));
        }
        execute(script.toString(), null, NORMAL_TIMEOUT_SECONDS, "清除鸣潮配置");
        forgetVulkanOverride(server);
    }

    private void forceStopAndWait(GameServer server, String operation)
            throws OperationException {
        String script =
                "PKG=" + q(server.getPackageName()) + "\n" +
                "am force-stop \"$PKG\" >/dev/null 2>&1 || { " +
                "echo WUWA_FORCE_STOP_FAILED >&2; exit 74; }\n" +
                "i=0\n" +
                "while [ \"$i\" -lt 8 ]; do\n" +
                "  pidof \"$PKG\" >/dev/null 2>&1 || exit 0\n" +
                "  sleep 1\n" +
                "  i=$((i+1))\n" +
                "done\n" +
                "echo WUWA_GAME_STILL_RUNNING >&2\n" +
                "exit 75\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS + 10, operation);
    }

    public void publishModule(GameServer server, boolean payload) throws OperationException {
        String dir = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String runtime = payload
                ? runtimeOwnerScript(server.getFilesDirectory()) : "";
        execute(runtime + moduleFlags(dir, payload),
                null, NORMAL_TIMEOUT_SECONDS, "更新鸣潮模块状态");
    }

    // Some Android builds keep the root owner when a settings file is
    // published before the game's first launch. Restore only our own entries
    // to the same app owner as files/. Never recurse or make them public.
    static String runtimeOwnerScript(String files) {
        return "PARENT=" + q(files) + "\n" + """
                R="$PARENT/ntegfx_wuwa"
                if [ -d "$PARENT" ] && [ ! -L "$PARENT" ] && [ ! -L "$R" ]; then
                  owner=$(stat -c '%u' "$PARENT" 2>/dev/null || true)
                  case "$owner" in ''|*[!0-9]*) owner=0 ;; esac
                  if [ "$owner" -ge 10000 ] && [ -d "$R" ]; then
                    for item in "$R" "$R/detail_levels" "$R/render_distance" "$R/state.txt"; do
                      [ ! -L "$item" ] && [ "$(stat -c '%u' "$item" 2>/dev/null)" = 0 ] || continue
                      if [ "$item" = "$R" ] || [ -f "$item" ]; then
                        chown "$owner" "$item" 2>/dev/null || true
                      fi
                    done
                  fi
                fi
                """;
    }

    static String moduleFlags(String dir, boolean payload) {
        return prepareMarkers(dir, payload)
                + markerScript(dir + "/ntegfx_active", payload);
    }

    private static String prepareMarkers(String dir, boolean create) {
        String root = q(dir);
        return "[ ! -L " + root + " ] || exit 90\n"
                + (create ? "mkdir -p " + root + " || exit 91\n" : "");
    }

    private static String markerScript(String path, boolean enabled) {
        String marker = q(path);
        if (!enabled) return "if [ -e " + marker + " ] || [ -L " + marker + " ]; then rm -f -- " + marker + " || exit 92; fi\n";
        // Files created by su may otherwise be readable only by root.
        return "[ ! -L " + marker + " ] && printf 1 > " + marker + " && chmod 0644 " + marker
                + " && [ -s " + marker + " ] || exit 93\n";
    }

    public void setForceQualityHookEnabled(GameServer server, boolean enabled)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String value = enabled ? "1" : "0";
        String script =
                "DIR=" + q(directory) + "\n" +
                "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n" +
                "chmod 0755 \"$DIR\" 2>/dev/null || true\n" +
                "printf '%s' '" + value + "' > \"$DIR/enabled\" || { " +
                "echo WUWA_HOOK_WRITE_FAILED >&2; exit 91; }\n" +
                "chmod 0644 \"$DIR/enabled\" 2>/dev/null || true\n" +
                "VALUE=$(cat \"$DIR/enabled\" 2>/dev/null)\n" +
                "[ \"$VALUE\" = \"" + value + "\" ] || { " +
                "echo WUWA_HOOK_VERIFY_FAILED >&2; exit 92; }\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入画质增强开关");
    }

    /** Writes the selected LSPosed hook profile (extreme / limit). Read at game startup. */
    public void setForceQualityHookMode(GameServer server, String mode)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String value = mode == null ? HOOK_MODE_EXTREME : mode.trim();
        if (!HOOK_MODE_EXTREME.equals(value) && !HOOK_MODE_LIMIT.equals(value)) {
            throw new OperationException("无效的画质档位");
        }
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script =
                "DIR=" + q(directory) + "\n" +
                "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n" +
                "chmod 0755 \"$DIR\" 2>/dev/null || true\n" +
                "printf '%s' '" + value + "' > \"$DIR/" + HOOK_MODE_FILE + "\" || { " +
                "echo WUWA_HOOK_WRITE_FAILED >&2; exit 91; }\n" +
                "chmod 0644 \"$DIR/" + HOOK_MODE_FILE + "\" 2>/dev/null || true\n" +
                "VALUE=$(cat \"$DIR/" + HOOK_MODE_FILE + "\" 2>/dev/null)\n" +
                "[ \"$VALUE\" = \"" + value + "\" ] || { " +
                "echo WUWA_HOOK_VERIFY_FAILED >&2; exit 92; }\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入画质档位");
    }

    /** Clear both legacy character selectors before publishing the global switch. */
    public void setAntiFade(GameServer server, boolean enabled)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        execute(antiFadeScript(directory, enabled), null, NORMAL_TIMEOUT_SECONDS,
                "写入反虚化开关");
    }

    static String antiFadeScript(String directory, boolean enabled) {
        return "DIR=" + q(directory) + "\n"
                + "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n"
                + """
                write_flag() {
                  printf '%s' "$2" > "$DIR/$1" || { echo "WUWA_HOOK_WRITE_FAILED:$1" >&2; exit 91; }
                  chmod a+r "$DIR/$1" 2>/dev/null || true
                  [ "$(cat "$DIR/$1")" = "$2" ] || { echo "WUWA_HOOK_VERIFY_FAILED:$1" >&2; exit 92; }
                }
                """
                + "write_flag " + HOOK_ANTI_FADE_FILE + " 0\n"
                + "write_flag " + HOOK_ANTI_FADE_CHAR_FILE + " -\n"
                + "write_flag " + HOOK_ANTI_FADE_GLOBAL_FILE + " " + (enabled ? "1" : "0") + "\n";
    }

    public void setLoginRoles(GameServer server, boolean enabled) throws OperationException {
        setSceneFlag(server, HOOK_LOGIN_ROLES_FILE, enabled, "设置登录角色");
    }

    public void setFirstPerson(GameServer server, boolean enabled) throws OperationException {
        setSceneFlag(server, FIRST_PERSON_FILE, enabled, "设置第一人称视角");
    }

    private void setSceneFlag(GameServer server, String file, boolean enabled, String label) throws OperationException {
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script = "dir=" + q(directory) + "\nflag=\"$dir/" + file + "\"\n"
                + "[ ! -L \"$dir\" ] || exit 90\n";
        if (enabled) {
            script += """
                    [ -d "$dir" ] && [ ! -d "$flag" ] && [ ! -L "$flag" ] || exit 90
                    tmp=$(mktemp "$dir/.scene.XXXXXX") || exit 91
                    trap 'rm -f -- "$tmp"' EXIT
                    printf 1 > "$tmp" && chmod 0644 "$tmp" && mv -f "$tmp" "$flag" || exit 92
                    """;
        } else {
            script += "rm -f -- \"$flag\"\n";
        }
        execute(script, null, NORMAL_TIMEOUT_SECONDS, label);
    }

    public List<String> loginTextureStatus(GameServer server) throws OperationException {
        String files = server.getFilesDirectory();
        try {
            var game = appContext.getPackageManager().getPackageInfo(server.getPackageName(), 0);
            if (!GameServer.supportsLoginTextures(game.packageName, game.versionName))
                throw new OperationException(GameVersionNotice.ZH);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            throw new OperationException("未安装所选鸣潮客户端");
        }
        String output = execute(LoginTexture.statusScript(files), null, NORMAL_TIMEOUT_SECONDS,
                "读取登录贴图").getStdout().trim();
        return Arrays.asList(output.split("\\s+"));
    }

    public static boolean iunoEnabled(File files) {
        File saved = new File(files, LoginTexture.SAVED.substring(1));
        return new File(saved, HanfuPreset.ENABLE).isFile() && new File(saved, HanfuPreset.PRINT).isFile();
    }

    public boolean isIunoModEnabled(GameServer server) throws OperationException {
        return "1".equals(execute(HanfuPreset.status(server.getModDirectory()), null, NORMAL_TIMEOUT_SECONDS,
                "读取 MOD 状态").getStdout().trim());
    }

    String readModMarker(GameServer server) throws OperationException {
        return execute("head -c 65 " + q(server.getModDirectory() + HanfuPreset.ENABLE), null, NORMAL_TIMEOUT_SECONDS,
                "读取 MOD 选择").getStdout().trim();
    }

    public synchronized void setIunoMod(GameServer server, boolean enabled, File garment) throws OperationException {
        String saved = server.getModDirectory();
        if (enabled && !GameServer.MODS_AVAILABLE) throw new OperationException(GameVersionNotice.ZH);
        if (enabled) publishHanfu(saved, garment);
        else execute(HanfuPreset.clear(saved), null, NORMAL_TIMEOUT_SECONDS, "清理桃月流羽服装");
        if (isIunoModEnabled(server) != enabled) throw new OperationException("MOD 未保存");
    }

    private void publishHanfu(String saved, File garment) throws OperationException {
        File cache = new File(appContext.getCacheDir(), "hanfu-" + UUID.randomUUID());
        if (!cache.mkdir()) throw new OperationException("无法创建汉服资源缓存");
        try {
            for (String name : HanfuPreset.ASSETS) {
                File source = garment == null ? null : new File(garment, name);
                File staged = new File(cache, name);
                if (source != null && source.isFile()) {
                    try (InputStream input = new FileInputStream(source);
                         OutputStream output = new FileOutputStream(staged)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = input.read(buf)) != -1) output.write(buf, 0, n);
                    }
                } else copyIunoAsset(HanfuPreset.assetPath(name), staged);
            }
            if (garment != null) {
                File target = new File(garment, HanfuPreset.ENABLE);
                if (target.isFile()) {
                    try (FileInputStream in = new FileInputStream(target);
                         FileOutputStream out = new FileOutputStream(new File(cache, HanfuPreset.ENABLE))) {
                        byte[] bytes = new byte[64];
                        int n = in.read(bytes);
                        if (n < 1 || in.read() != -1) throw new IOException("target");
                        out.write(bytes, 0, n);
                        if (HanfuPreset.needsAtlasMask(new String(bytes, 0, n, StandardCharsets.US_ASCII))) {
                            copyIunoAsset(HanfuPreset.assetPath(HanfuPreset.FROST_ID),
                                    new File(cache, HanfuPreset.FROST_ID));
                        }
                    }
                } else if (HanfuPreset.standaloneIuno(garment)) {
                    try (FileOutputStream out = new FileOutputStream(new File(cache, HanfuPreset.ENABLE))) {
                        out.write("Younuo|Body".getBytes(StandardCharsets.US_ASCII));
                    }
                }
            }
            execute(HanfuPreset.install(cache, saved, garment != null), null, NORMAL_TIMEOUT_SECONDS, "同步桃月流羽汉服");
        } catch (IOException ex) {
            throw new OperationException("无法读取汉服资源", ex);
        } finally {
            for (String name : HanfuPreset.ASSETS) new File(cache, name).delete();
            new File(cache, HanfuPreset.FROST_ID).delete();
            new File(cache, HanfuPreset.ENABLE).delete();
            cache.delete();
        }
    }

    private void copyIunoAsset(String assetName, File staged) throws IOException {
        try (InputStream input = appContext.getAssets().open(assetName);
             OutputStream output = new FileOutputStream(staged)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
        }
    }

    public void setLoginTexture(GameServer server, LoginTexture slot, File image) throws OperationException {
        String files = server.getFilesDirectory();
        String target = files + LoginTexture.SAVED + slot.filename;
        if (image == null) {
            execute("rm -f -- " + q(target), null, NORMAL_TIMEOUT_SECONDS, "恢复登录贴图");
            return;
        }
        if (!loginTextureStatus(server).contains("ready")) throw new OperationException("请先应用登录角色设置");
        execute(LoginMusic.publishScript(image.getAbsolutePath(), target),
                null, NORMAL_TIMEOUT_SECONDS, "写入登录贴图");
    }

    public void setLoadingBackground(GameServer server, File image) throws OperationException {
        String target = server.getFilesDirectory() + "/" + LOADING_BACKGROUND_PATH;
        String command = image == null ? "rm -f -- " + q(target)
                : LoginMusic.publishScript(image.getAbsolutePath(), target);
        execute(command, null, NORMAL_TIMEOUT_SECONDS, "自定义加载背景");
    }

    public void setLoginMusic(GameServer server, LoginMusic.Track track, File custom) throws OperationException {
        if (track == LoginMusic.Track.CUSTOM) {
            if (custom == null) throw new OperationException("找不到登录音乐");
            execute(LoginMusic.publishScript(custom.getAbsolutePath(),
                    server.getFilesDirectory() + "/" + LoginMusic.CUSTOM_PATH),
                    null, NORMAL_TIMEOUT_SECONDS, "写入登录音乐");
        }
        String dir = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        execute(LoginMusic.writeScript(dir, track), null, NORMAL_TIMEOUT_SECONDS, "设置登录音乐");
    }

    public LoginMusic.Track getLoginMusic(GameServer server) throws OperationException {
        String dir = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        return LoginMusic.parse(execute(LoginMusic.readScript(dir),
                null, NORMAL_TIMEOUT_SECONDS, "读取登录音乐").getStdout().trim());
    }

    public void setUidDisplay(GameServer server, boolean enabled) throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        execute(uidHideScript(directory, enabled ? "1" : "0"), null, NORMAL_TIMEOUT_SECONDS,
                "写入隐藏 UID 设置");
    }

    static String uidHideScript(String directory, String mode) {
        return "DIR=" + q(directory) + "\n"
                + "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n"
                + """
                write_flag() {
                  printf '%s' "$2" > "$DIR/$1" || { echo "WUWA_HOOK_WRITE_FAILED:$1" >&2; exit 91; }
                  chmod a+r "$DIR/$1" 2>/dev/null || true
                  [ "$(cat "$DIR/$1")" = "$2" ] || { echo "WUWA_HOOK_VERIFY_FAILED:$1" >&2; exit 92; }
                }
                """
                + "write_flag " + HOOK_UID_FLAG_FILE + " " + q(mode) + "\n"
                + "write_flag " + HOOK_UID_MATCH_FILE + " " + q(HOOK_UID_MATCH_DEFAULT) + "\n";
    }

    public String readDistances(GameServer server, boolean legacyHighest) throws OperationException {
        String result = execute(WuwaDistances.readScript(server.getFilesDirectory()), null,
                NORMAL_TIMEOUT_SECONDS, "读取渲染距离").getStdout().trim();
        return WuwaDistances.decode(result, legacyHighest);
    }

    public String setDistance(GameServer server, int slot, int level, boolean legacyHighest) throws OperationException {
        String script = WuwaDistances.writeScript(server.getFilesDirectory(), slot, level, legacyHighest);
        String result = execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入渲染距离").getStdout().trim();
        if (!result.matches("[123]{5}") || result.charAt(slot) - '0' != level)
            throw new OperationException("渲染距离保存失败");
        return result;
    }

    public String readDetails(GameServer server) throws OperationException {
        String result = execute(WuwaDetails.readScript(server.getFilesDirectory()), null,
                NORMAL_TIMEOUT_SECONDS, "读取模型与纹理档位").getStdout().trim();
        return WuwaDetails.valid(result) ? result : null;
    }

    public void publishDetails(GameServer server, String levels) throws OperationException {
        String result = execute(WuwaDetails.publishScript(server.getFilesDirectory(), levels), null,
                NORMAL_TIMEOUT_SECONDS, "保存模型与纹理档位").getStdout().trim();
        if (levels != null && !levels.equals(result)) throw new OperationException("模型与纹理档位保存失败");
    }

    public String setDetail(GameServer server, int slot, int level, String fallback) throws OperationException {
        String script = WuwaDetails.changeScript(server.getFilesDirectory(), slot, level, fallback);
        String result = execute(script, null, NORMAL_TIMEOUT_SECONDS, "更新模型与纹理档位").getStdout().trim();
        if (!WuwaDetails.valid(result) || result.charAt(slot) - '0' != level)
            throw new OperationException("模型与纹理档位保存失败");
        return result;
    }

    private String runtimeDirectory(GameServer server) {
        try {
            var info = appContext.getPackageManager().getPackageInfo(server.getPackageName(), 0);
            if (GameServer.supportsModule(info.packageName, info.versionName))
                return server.getFilesDirectory() + "/ntegfx_wuwa";
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        return server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
    }

    /** Class names the payload has seen so far, oldest first. */
    public String readCharacterList(GameServer server) throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = runtimeDirectory(server);
        String legacy = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script = "cat " + q(directory + "/" + HOOK_CHAR_LIST_FILE)
                + (directory.equals(legacy) ? "" : " " + q(legacy + "/" + HOOK_CHAR_LIST_FILE))
                + " 2>/dev/null || true\n";
        return execute(script, null, NORMAL_TIMEOUT_SECONDS, "读取角色清单").getStdout();
    }

    /** Reads the class name the payload published for the controlled character. */
    public String readCurrentCharacter(GameServer server) throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = runtimeDirectory(server);
        String script = "cat " + q(directory + "/" + HOOK_CURRENT_CHAR_FILE)
                + " 2>/dev/null || true\n";
        ShellResult result = execute(script, null, NORMAL_TIMEOUT_SECONDS, "读取当前角色");
        String value = result.getStdout().trim();
        return value.length() > 63 ? value.substring(0, 63) : value;
    }

    public void setEffectFrameRate(GameServer server, Integer target) throws OperationException {
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        execute(runtimeOwnerScript(server.getFilesDirectory()) + effectFrameRateScript(directory, target),
                null, NORMAL_TIMEOUT_SECONDS, "解除游戏特效锁帧");
    }

    // A live reader must see the whole previous or next value, including zero.
    static String effectFrameRateScript(String directory, Integer target) {
        if (target != null && target != 60 && target != 0) throw new IllegalArgumentException("Invalid effect FPS");
        String path = directory + "/" + HOOK_EFFECT_FPS_FILE;
        if (target == null) return prepareMarkers(directory, false) + markerScript(path, false);
        String file = q(path);
        String temp = q(path + ".new");
        return prepareMarkers(directory, true)
                + "[ ! -L " + temp + " ] && [ ! -L " + file + " ] && [ ! -d " + file + " ] || exit 90\n"
                + "printf '%s' '" + target + "' > " + temp + " && chmod 0644 " + temp
                + " && mv -f " + temp + " " + file + " && [ \"$(cat " + file + ")\" = '" + target + "' ] || exit 92\n";
    }

    /** Writes the frame-rate target before publishing the switch read by the game. */
    public void setGraphicsMenuSettings(GameServer server, boolean enabled, int fps, boolean menu,
                                        boolean qualityMenu, Integer plotFps, Integer effectFps)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        execute(frameRateSettingsScript(directory, enabled, fps, menu, qualityMenu, plotFps, effectFps), null, NORMAL_TIMEOUT_SECONDS,
                "同步游戏图像设置");
    }

    static String frameRateSettingsScript(String directory, boolean enabled, int fps) {
        return frameRateSettingsScript(directory, enabled, fps, false);
    }

    static String frameRateSettingsScript(String directory, boolean enabled, int fps, boolean menu) {
        return frameRateSettingsScript(directory, enabled, fps, menu, false);
    }

    static String frameRateSettingsScript(String directory, boolean enabled, int fps, boolean menu, boolean qualityMenu) {
        return frameRateSettingsScript(directory, enabled, fps, menu, qualityMenu, null);
    }

    static String frameRateSettingsScript(String directory, boolean enabled, int fps, boolean menu,
                                          boolean qualityMenu, Integer plotFps) {
        return frameRateSettingsScript(directory, enabled, fps, menu, qualityMenu, plotFps, null);
    }

    static String frameRateSettingsScript(String directory, boolean enabled, int fps, boolean menu,
                                          boolean qualityMenu, Integer plotFps, Integer effectFps) {
        if (plotFps != null && plotFps != 60 && plotFps != 0) throw new IllegalArgumentException("Invalid plot FPS");
        if (menu && enabled) throw new IllegalArgumentException("Conflicting frame rate modes");
        int value = validFrameRate(fps);
        return "DIR=" + q(directory) + "\n"
                + "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n"
                + """
                umask 022
                write_setting() {
                  printf '%s' "$2" > "$DIR/$1" || { echo "WUWA_HOOK_WRITE_FAILED:$1" >&2; exit 91; }
                  chmod a+r "$DIR/$1" 2>/dev/null || true
                  [ "$(cat "$DIR/$1")" = "$2" ] || { echo "WUWA_HOOK_VERIFY_FAILED:$1" >&2; exit 92; }
                }
                """
                + "write_setting " + HOOK_MENU_QUALITY_FILE + " " + (qualityMenu ? "1" : "0") + "\n"
                // Drop the conflicting mode first, including when a later write fails.
                + "write_setting " + (menu ? HOOK_NATIVE_120_FILE : HOOK_MENU_FPS_FILE) + " 0\n"
                + "write_setting " + HOOK_TARGET_FPS_FILE + " " + value + "\n"
                + "write_setting " + (menu ? HOOK_MENU_FPS_FILE : HOOK_NATIVE_120_FILE)
                + " " + (menu || enabled ? "1" : "0") + "\n"
                + "write_setting " + HOOK_PLOT_FPS_FILE + " " + (plotFps == null ? "off" : plotFps) + "\n"
                + effectFrameRateScript(directory, effectFps);
    }

    private static int validFrameRate(int fps) {
        return fps >= 30 && fps <= 360 ? fps : 120;
    }

    public static int frameRateForDisplay(Context context, int fps) {
        int requested = validFrameRate(fps);
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) return requested;
        Display.Mode current = display.getMode();
        float maxHz = current.getRefreshRate();
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() == current.getPhysicalWidth() &&
                    mode.getPhysicalHeight() == current.getPhysicalHeight()) {
                maxHz = Math.max(maxHz, mode.getRefreshRate());
            }
        }
        return Float.isFinite(maxHz) && maxHz >= 30f
                ? Math.min(requested, Math.round(maxHz)) : requested;
    }

    /**
     * UE4 的 {@code UGameUserSettings::FrameRateLimit} 会在引擎启动后覆盖 t.MaxFPS / SetFramePace，
     * 只从 hook 里设 CVar 压不住游戏菜单里的 30fps 上限。这里直接改写 GameUserSettings.ini，
     * 让引擎启动时就读到目标值。
     */
    public void setGameFrameRateLimit(GameServer server, int fps) throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        int value = frameRateForDisplay(appContext, fps);
        String script = "FPS=" + value + "\n" + frameRateLimitScript(server.getConfigDirectory());
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入帧率上限");
    }

    private android.content.SharedPreferences vulkanOverrides() {
        return appContext.getSharedPreferences("wuwa_vulkan_startup", Context.MODE_PRIVATE);
    }

    private void forgetVulkanOverride(GameServer server) {
        vulkanOverrides().edit().remove(server.getPackageName()).apply();
    }

    // Called while the selected game is stopped. Keep only the original setting, not a
    // snapshot of the entire INI, so later game or user edits survive disabling the switch.
    public void setStartupVulkan(GameServer server, boolean enable) throws OperationException {
        var prefs = vulkanOverrides();
        String key = server.getPackageName();
        String previous = prefs.getString(key, null);
        if (!enable && previous == null) return;
        String prefix = "DIR=" + q(server.getConfigDirectory()) + "\n" + """
                F="$DIR/Engine.ini"
                [ -d "$DIR" ] && [ ! -L "$DIR" ] && [ ! -L "$F" ] || exit 45
                stamp=missing
                if [ -e "$F" ]; then
                  [ -f "$F" ] || exit 45
                  stamp=$(stat -c '%i:%s:%y' "$F") || exit 45
                fi
                """;
        String read = execute(prefix + "echo \"$stamp\"\n[ ! -f \"$F\" ] || cat \"$F\"\n", null,
                NORMAL_TIMEOUT_SECONDS, "读取 Vulkan 启动配置").getStdout();
        int separator = read.indexOf('\n');
        if (separator < 0 || read.indexOf('\0') >= 0 || read.indexOf('\uFFFD') >= 0)
            throw new OperationException("无法安全读取 Engine.ini");
        String stamp = read.substring(0, separator);
        String current = read.substring(separator + 1);
        VulkanStartup edit = VulkanStartup.edit(current, enable, previous);
        if (enable && edit.previous != null && !edit.previous.equals(previous)
                && !prefs.edit().putString(key, edit.previous).commit()) {
            throw new OperationException("不能保存 Vulkan 原始设置");
        }
        if (!current.equals(edit.content)) {
            byte[] data = edit.content.getBytes(StandardCharsets.UTF_8);
            String write = prefix + "EXPECTED=" + q(stamp) + "\nSIZE=" + data.length + "\n" + """
                    [ "$stamp" = "$EXPECTED" ] || exit 45
                    T=$(mktemp "$DIR/.nte-vulkan.XXXXXX") || exit 45
                    trap 'rm -f -- "$T"' EXIT
                    cat > "$T" && [ "$(wc -c < "$T")" -eq "$SIZE" ] || exit 45
                    if [ "$stamp" = missing ]; then
                      [ ! -e "$F" ] && [ ! -L "$F" ] || exit 45
                      owner=$(stat -c '%u:%g' "$DIR") || exit 45
                      mode=660
                    else
                      [ ! -L "$F" ] && [ "$(stat -c '%i:%s:%y' "$F")" = "$stamp" ] || exit 45
                      owner=$(stat -c '%u:%g' "$F") && mode=$(stat -c '%a' "$F") || exit 45
                    fi
                    [ "$(stat -c '%u:%g' "$T")" = "$owner" ] || chown "$owner" "$T" || exit 45
                    chmod "$mode" "$T" && mv -f -- "$T" "$F" || exit 45
                    """;
            execute(write, data, NORMAL_TIMEOUT_SECONDS, "应用 Vulkan 启动配置");
        }
        if (!enable) forgetVulkanOverride(server);
    }

    // The UE startup resolution and the in-game screen percentage are separate controls.
    static String resolutionCommand(int level) {
        String scale = switch (level) {
            case 1 -> "1.5";
            case 2 -> "2.0";
            case 3 -> "3.0";
            default -> throw new IllegalArgumentException("Invalid resolution level");
        };
        return "../../../Client/Client.uproject -mcsf=" + scale + "\n";
    }

    public int resolutionBoostLevel(GameServer server) throws OperationException {
        String file = q(server.getClientDirectory() + "/" + COMMAND_LINE_FILE);
        StringBuilder script = new StringBuilder("F=" + file + "\nif [ -f \"$F\" ] && [ ! -L \"$F\" ]; then\n");
        for (int level = 1; level <= 3; level++) {
            script.append("if printf '%s' ").append(q(resolutionCommand(level)))
                    .append(" | cmp -s - \"$F\"; then echo ").append(level).append("; exit 0; fi\n");
        }
        script.append("fi\necho 0\n");
        String result = execute(script.toString(), null, NORMAL_TIMEOUT_SECONDS, "读取渲染分辨率增强").getStdout().trim();
        return result.matches("[1-3]") ? Integer.parseInt(result) : 0;
    }

    public void setResolutionBoost(GameServer server, int level) throws OperationException {
        if (level == 0) {
            execute(PresetInstallScript.removeCommandLine(server.getClientDirectory()),
                    null, NORMAL_TIMEOUT_SECONDS, "关闭渲染分辨率增强");
            return;
        }
        File staging = new File(appContext.getCacheDir(), "root-render-" + UUID.randomUUID());
        if (!staging.mkdir()) throw new OperationException("无法准备渲染分辨率启动参数");
        File commandLine = new File(staging, COMMAND_LINE_FILE);
        try {
            try (OutputStream output = new FileOutputStream(commandLine)) {
                output.write(resolutionCommand(level).getBytes(StandardCharsets.UTF_8));
            }
            execute(PresetInstallScript.build(server.getPackageName(), staging.getAbsolutePath(),
                    null, server.getClientDirectory()), null, NORMAL_TIMEOUT_SECONDS, "开启渲染分辨率增强");
        } catch (IOException error) {
            throw new OperationException("无法写入渲染分辨率启动参数", error);
        } finally {
            commandLine.delete();
            staging.delete();
        }
    }

    /**
     * Shared shell body: expects {@code FPS} to hold a validated 30–360 integer, rewrites the
     * FrameRateLimit line, re-aligns ownership/mode with the config directory and verifies it.
     */
    private static String frameRateLimitScript(String configDirectory) {
        String file = configDirectory + "/" + GAME_USER_SETTINGS_FILE;
        return "F=" + q(file) + "\n" +
                "[ -f \"$F\" ] || exit 0\n" +
                "if grep -q '^FrameRateLimit=' \"$F\"; then\n" +
                "  sed -i \"s/^FrameRateLimit=.*/FrameRateLimit=${FPS}.000000/\" \"$F\" || { " +
                "echo WUWA_FPS_WRITE_FAILED >&2; exit 96; }\n" +
                "else\n" +
                "  printf '\\n[/Script/Engine.GameUserSettings]\\nFrameRateLimit=%s.000000\\n' \"$FPS\" " +
                ">> \"$F\" || { echo WUWA_FPS_WRITE_FAILED >&2; exit 96; }\n" +
                "fi\n" +
                "OWNER=$(stat -c '%u:%g' \"$(dirname \"$F\")\" 2>/dev/null || true)\n" +
                "[ -z \"$OWNER\" ] || chown \"$OWNER\" \"$F\" 2>/dev/null || true\n" +
                "chmod 0660 \"$F\" 2>/dev/null || true\n" +
                "grep -q \"^FrameRateLimit=${FPS}.000000$\" \"$F\" || { " +
                "echo WUWA_FPS_VERIFY_FAILED >&2; exit 97; }\n";
    }

    /**
     * Writes the user-tuned CVar list ({@code key=value} per line) read by the native payload at
     * startup. Entries missing from the map keep the payload's built-in default.
     */
    public void writeQualityParameters(GameServer server, Map<String, String> values)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        if (values == null) values = Collections.emptyMap();
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (QualityParameter.isExperimentalOverride(key)) continue;
            // Both sides land in a shell heredoc, so only accept the CVar charset.
            if (!key.matches("[A-Za-z0-9._]{3,96}")) continue;
            if (!value.matches("[-0-9.]{1,16}")) continue;
            body.append(key).append('=').append(value).append('\n');
        }
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String heredoc = "cat > \"$DIR/" + HOOK_PARAMS_FILE + "\" <<'WUWA_PARAMS'\n"
                + body + "WUWA_PARAMS\n";
        String script =
                "DIR=" + q(directory) + "\n" +
                "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n" +
                "chmod 0755 \"$DIR\" 2>/dev/null || true\n" +
                "set -e\n" + heredoc +
                "[ -f \"$DIR/" + HOOK_PARAMS_FILE + "\" ] || { " +
                "echo WUWA_HOOK_WRITE_FAILED >&2; exit 91; }\n" +
                "chmod 0644 \"$DIR/" + HOOK_PARAMS_FILE + "\" 2>/dev/null || true\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入画质参数");
    }

    /**
     * 用户点“确认修改”后才写这个文件。payload 启动时先看 confirmed=1，才读 params.txt；
     * 这样未确认的改动、清除后残留的旧参数都不会生效。
     */
    public void writeQualityActiveConfig(GameServer server, Map<String, String> values)
            throws OperationException {
        StringBuilder features = new StringBuilder();
        if (values != null) {
            for (String key : values.keySet()) {
                if (key == null || QualityParameter.isExperimentalOverride(key)
                        || !key.matches("[A-Za-z0-9._]{3,96}")) continue;
                if (features.length() > 0) features.append(',');
                features.append(key);
            }
        }
        writeQualityActiveBody(server,
                "confirmed=1\nfeatures=" + features + "\n");
    }

    public void clearQualityActiveConfig(GameServer server) throws OperationException {
        writeQualityActiveBody(server, "confirmed=0\n");
    }

    /** 控制游戏设置里是否强制显示“插帧/Vulkan”行：enabled=false 时放 ui_spoof_off 文件。 */
    public void setGameUiSpoofEnabled(GameServer server, boolean enabled)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script =
                "DIR=" + q(directory) + "\n" +
                "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n" +
                (enabled
                        ? "rm -f \"$DIR/ui_spoof_off\" 2>/dev/null || true\n" +
                          "touch \"$DIR/ui_spoof\" && chmod 0644 \"$DIR/ui_spoof\"\n"
                        : "rm -f \"$DIR/ui_spoof\" 2>/dev/null || true\n" +
                          "touch \"$DIR/ui_spoof_off\" && chmod 0644 \"$DIR/ui_spoof_off\"\n") +
                "exit 0\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "切换游戏设置显示项");
    }

    private void writeQualityActiveBody(GameServer server, String body)
            throws OperationException {
        if (server == null) throw new OperationException("未选择游戏服务器");
        String directory = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script =
                "DIR=" + q(directory) + "\n" +
                "mkdir -p \"$DIR\" || { echo WUWA_HOOK_DIR_FAILED >&2; exit 90; }\n" +
                "set -e\ncat > \"$DIR/active.conf\" <<'WUWA_ACTIVE'\n" + body + "WUWA_ACTIVE\n" +
                "chmod 0644 \"$DIR/active.conf\" 2>/dev/null || true\n";
        execute(script, null, NORMAL_TIMEOUT_SECONDS, "写入确认状态");
    }

    /** Only accept the current game process's readiness record. */
    public boolean isForceQualityHookActive(GameServer server) throws OperationException {
        String dir = server.getFilesDirectory() + "/" + HOOK_DIRECTORY_NAME;
        String script = "DIR=" + q(dir) + "\nSTATE=" + q(runtimeDirectory(server) + "/state.txt") + "\n"
                + "[ -s \"$DIR/ntegfx_active\" ] && [ -f \"$STATE\" ] || exit 0\n"
                + "for pid in $(pidof " + q(server.getPackageName()) + "); do\n"
                + "  if grep -Fxq \"worker start pid=$pid\" \"$STATE\" && "
                + "grep -Fxq 'hooks_ready=1' \"$STATE\"; then echo ready; fi\n"
                + "done\nexit 0\n";
        return execute(script, null, NORMAL_TIMEOUT_SECONDS, "检测画质增强状态")
                .getStdout().trim().equals("ready");
    }

    private ShellResult execute(
            String command, byte[] stdin, int timeoutSeconds, String operation)
            throws OperationException {
        long startedAt = android.os.SystemClock.elapsedRealtime();
        android.util.Log.d("Shell", "开始：" + operation + "；timeout=" +
                timeoutSeconds + "s；stdin=" + (stdin == null ? 0 : stdin.length) + "B");
        final ShellResult result;
        try {
            result = privilegeManager.execute(command, stdin, timeoutSeconds);
        } catch (SecurityException error) {
            android.util.Log.e("Shell", operation + " 权限失败", error);
            throw new OperationException("权限不足，请检查Shizuku/Root状态", error);
        } catch (Exception error) {
            android.util.Log.e("Shell", operation + " 执行异常", error);
            throw new OperationException(operation + "失败：" + safeMessage(error), error);
        }
        if (!result.isSuccess()) {
            android.util.Log.e("Shell", operation + " 失败；耗时=" +
                    (android.os.SystemClock.elapsedRealtime() - startedAt) + "ms；exit=" +
                    result.getExitCode() + "；stderr=" + limitLogText(result.getStderr()), null);
            throw new OperationException(describeShellFailure(operation, result));
        }
        android.util.Log.d("Shell", operation + " 成功；耗时=" +
                (android.os.SystemClock.elapsedRealtime() - startedAt) + "ms；exit=" +
                result.getExitCode());
        if (!result.getStderr().trim().isEmpty()) {
            android.util.Log.w("Shell", operation + "；" + limitLogText(result.getStderr()));
        }
        return result;
    }

    private static String limitLogText(String value) {
        if (value == null) return "";
        String normalized = value.replace('\r', ' ').replace('\n', ' ').trim();
        return normalized.length() <= 600 ? normalized : normalized.substring(0, 600) + "…";
    }

    private String describeShellFailure(String operation, ShellResult result) {
        String stderr = result.getStderr().trim();
        if (stderr.contains("WUWA_TARGET_MISSING") || stderr.contains("WUWA_TARGET_EMPTY")) {
            return "未找到游戏配置文件，请确保已安装游戏并至少运行过一次";
        }
        if (stderr.contains("WUWA_FORCE_STOP_FAILED")) {
            return "游戏未能完全退出，操作已停止。请重新检测 Root / Shizuku 权限后重试。" +
                    detail(stderr);
        }
        if (stderr.contains("WUWA_GAME_STILL_RUNNING")) {
            return "游戏仍在运行，为避免覆盖失败已停止操作。请彻底退出游戏后重试。" +
                    detail(stderr);
        }
        if (stderr.contains("WUWA_REPAIR_NOT_EMPTY")) {
            return "重建配置目录失败：清理后仍检测到残留内容。为避免产生半更新配置，请重启手机后重试。" +
                    detail(stderr);
        }
        if (stderr.contains("WUWA_PRESET_ROLLBACK_FAILED")) {
            return "配置操作失败，部分原文件未能恢复。请导出诊断日志查看受影响的文件。"
                    + detail(stderr);
        }
        if (stderr.contains("WUWA_PRESET_BACKUP_FAILED")) {
            return "无法备份原配置，已停止操作。" + detail(stderr);
        }
        if (stderr.contains("WUWA_PRESET_SOURCE_MISSING")) {
            return "安装包中的预设文件缺失。请重新安装画质助手。" + detail(stderr);
        }
        if (stderr.contains("WUWA_PRESET_UNREADABLE")) {
            return "校验失败，已撤销本次修改。"
                    + "当前权限可能受系统限制，可尝试有 Root 权限的设备。" + detail(stderr);
        }
        if (stderr.contains("WUWA_VERIFY_FAILED")) {
            return "写入后的配置与预设不一致，已撤销本次变更。" + detail(stderr);
        }
        if (stderr.contains("WUWA_FPS_WRITE_FAILED") || stderr.contains("WUWA_FPS_VERIFY_FAILED")) {
            return "无法写入或校验游戏帧率上限，请重新检测 Root / Shizuku 权限后重试。";
        }
        if (stderr.contains("WUWA_CLIENT_MISSING")) {
            return "未找到游戏启动目录。请先从桌面打开一次游戏，再回到画质助手重试。";
        }
        if (stderr.contains("WUWA_LAUNCH_UNSAFE_PATH")) {
            return "目标配置文件的类型异常，已停止操作。" + detail(stderr);
        }
        if (stderr.contains("WUWA_LAUNCH_WRITE_FAILED")
                || stderr.contains("WUWA_REPLACE_FAILED")) {
            return "无法写入配置文件。请重新检测权限后重试。" + detail(stderr);
        }
        if (stderr.contains("WUWA_LAUNCH_VERIFY_FAILED")) {
            return "文件未注入，游戏启动失败。请完全退出游戏后重试。";
        }
        if (stderr.contains("WUWA_LAUNCH_READ_ONLY_FAILED")) {
            return "文件未成功注入，游戏启动可能失败。请重新检测权限后重试。";
        }
        if (stderr.contains("WUWA_RESTORE_COMMAND_LINE_DELETE_FAILED")) {
            return "未能清理旧的启动文件，请重新检测 Root / Shizuku 权限后重试。";
        }
        if (stderr.contains("WUWA_HOOK_DIR_FAILED") || stderr.contains("WUWA_HOOK_WRITE_FAILED")) {
            return "无法写入画质增强开关，请重新检测 Root / Shizuku 权限后重试。";
        }
        if (stderr.contains("WUWA_HOOK_VERIFY_FAILED")) {
            return "画质增强开关写入后校验失败，请重试。";
        }
        if (stderr.contains("WUWA_LSP_DB_MISSING") || stderr.contains("WUWA_LSP_DB_COPY_FAILED")) {
            return "无法读取模块配置，请在 LSPosed 中确认本模块已启用并勾选《鸣潮》作用域。";
        }
        String lowerError = stderr.toLowerCase(Locale.ROOT);
        if (lowerError.contains("transport endpoint is not connected")) {
            return "系统共享存储连接已中断，当前无法访问游戏配置目录。\n\n" +
                    "请依次尝试：\n" +
                    "1. 打开 Shizuku，确认服务仍在运行；\n" +
                    "2. 回到本 App 点击状态卡重新检测；\n" +
                    "3. 若仍失败，请重启 Shizuku 或手机后重试。\n\n" +
                    "本次操作没有完成，请不要将其视为成功。" + detail(stderr);
        }
        if (lowerError.contains("permission denied")) {
            return "权限不足，请检查Shizuku/Root状态" + detail(stderr);
        }
        String message = operation + "失败（退出码 " + result.getExitCode() + "）";
        return message + detail(stderr.isEmpty() ? result.getStdout().trim() : stderr);
    }

    private static String q(String value) {
        return ShellEscaper.quote(value);
    }

    private static String detail(String shellDetail) {
        String cleaned = shellDetail
                .replaceAll("WUWA_[A-Z_]+", "")
                .trim();
        return cleaned.isEmpty() ? "" : "\n\n详细信息：" + cleaned;
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
                ? error.getClass().getSimpleName() : message;
    }
}

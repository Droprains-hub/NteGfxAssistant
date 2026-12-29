// Adapted from Wuthering Visuals (Apache-2.0), 2026 云熙遇椿. JNI symbols require this namespace.
package com.wuwa.config.manager.hook;

import android.content.Context;
import com.yunxi.ntegfx.wuwa.ConfigRepository;
import com.yunxi.ntegfx.wuwa.GameServer;
import com.yunxi.ntegfx.wuwa.LoginMusic;
import com.yunxi.ntegfx.wuwa.LoginWem;
import com.yunxi.ntegfx.wuwa.UidNative;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.util.Log;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.yunxi.ntegfx.xposed.LspModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * libxposed API 102 module entry point.
 *
 * <p>LSPosed loads this class inside the game process; the native payload is extracted from this
 * module APK and loaded with an absolute path (System.loadLibrary cannot see it inside a module).
 * The verified 4.0 client uses its managed settings and UI interfaces. Older clients are skipped.</p>
 */
public final class MainHook extends LspModule {
    private static final String TAG = "WuwaHook";

    private static final String MODULE_PACKAGE = com.yunxi.ntegfx.BuildConfig.APPLICATION_ID;
    private static final String ASSET_PATH = "assets/hook/arm64-v8a/libwuwa_hook.so";
    private static final String LIB_NAME = "libwuwa_hook.so";
    private static final String UID_ASSET_PATH = "assets/hook/arm64-v8a/libwuwa_uid.so";
    private static final String UID_LIB_NAME = "libwuwa_uid.so";

    private static volatile boolean loaded;


    @Override
    protected void onLspModuleLoaded(ModuleLoadedParam param) {
        Log.i(TAG, "module loaded");
    }

    @Override
    protected void onLspPackageReady(PackageReadyParam param) {
        if (param == null || GameServer.fromPackageName(param.getPackageName()) == null) return;
        if (!param.isFirstPackage()) return;
        String target = param.getPackageName();
        Thread loader = new Thread(() -> loadIntoGame(target), "wuwa-hook-loader");
        loader.setDaemon(true);
        loader.start();
    }

    private static void loadIntoGame(String target) {
        Context context = null;
        for (int attempt = 0; attempt < 1200 && context == null; attempt++) {
            try {
                Class<?> activityThread = Class.forName("android.app.ActivityThread");
                Object application = activityThread
                        .getMethod("currentApplication")
                        .invoke(null);
                if (application instanceof Context) context = (Context) application;
            } catch (Throwable ignored) {
                // The application object is created a little after onPackageReady.
            }
            if (context == null) sleep(50L);
        }
        if (context == null) {
            Log.e(TAG, "could not obtain game context");
            return;
        }
        String processName = currentProcessName();
        if (!target.equals(processName)) {
            Log.i(TAG, "skip secondary process: " + processName);
            return;
        }

        try {
            var info = context.getPackageManager().getPackageInfo(target, 0);
            String version = info.versionName;
            File files = context.getExternalFilesDir(null);
            if (!GameServer.supportsModule(target, version) || files == null) return;
            if (!new File(files, "wuwa_hook/ntegfx_active").isFile()) {
                if (GameServer.supportsFrameMenu(target, version))
                    startLoginRoles(context, moduleApk(context), false, true);
                return;
            }
            load(context, GameServer.supportsLoginMedia(target, version),
                    GameServer.supportsModule(target, version));
        } catch (Throwable error) {
            Log.e(TAG, "payload load failed", error);
        }
    }

    private static String currentProcessName() {
        try (java.io.FileInputStream input = new java.io.FileInputStream("/proc/self/cmdline")) {
            byte[] buffer = new byte[256];
            int count = input.read(buffer);
            if (count <= 0) return "";
            int end = 0;
            while (end < count && buffer[end] != 0) end++;
            return new String(buffer, 0, end, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception error) {
            return "";
        }
    }

    private static synchronized void load(Context context, boolean loginMedia, boolean managedGraphics) throws Exception {
        if (loaded) return;
        String abi = Build.SUPPORTED_ABIS.length == 0 ? "" : Build.SUPPORTED_ABIS[0];
        if (!"arm64-v8a".equals(abi)) {
            Log.e(TAG, "unsupported ABI: " + abi);
            return;
        }

        File moduleApk = moduleApk(context);
        if (GameServer.supportsLoginCustomization(context.getPackageName())) {
            startLoginRoles(context, moduleApk, loginMedia, managedGraphics);
        }
        if (managedGraphics) {
            loaded = true;
            File directory = new File(context.getExternalFilesDir(null), ConfigRepository.HOOK_DIRECTORY_NAME);
            if (loginMedia) startLoginMusic(context, moduleApk, directory, true);
            return;
        }

        File library = new File(context.getCodeCacheDir(), "ntegfx_" + LIB_NAME);
        if (library.exists() && !library.delete()) {
            throw new IOException("cannot remove cached payload");
        }
        extractAsset(moduleApk, ASSET_PATH, library);
        System.load(library.getAbsolutePath());

        File directory = new File(context.getExternalFilesDir(null), "wuwa_hook");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            directory = new File(context.getCacheDir(), "wuwa_hook");
            //noinspection ResultOfMethodCallIgnored
            directory.mkdirs();
        }
        File frameRateSwitch = new File(directory, ConfigRepository.HOOK_NATIVE_120_FILE);
        File targetFrameRate = new File(directory, ConfigRepository.HOOK_TARGET_FPS_FILE);
        setConfigPaths(
                new File(directory, "state.txt").getAbsolutePath(),
                new File(directory, "enabled").getAbsolutePath(),
                new File(directory, "mode").getAbsolutePath(),
                frameRateSwitch.getAbsolutePath(),
                frameRateTargetFile(context, frameRateSwitch, targetFrameRate).getAbsolutePath());
        loaded = true;
        Log.i(TAG, "payload loaded: " + library);
        if (loginMedia) startLoginMusic(context, moduleApk, directory, false);
        startUidPayload(context, moduleApk, directory);
    }

    private static boolean supportsGraphicsMenu(Context context) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return GameServer.supportsFrameMenu(info.packageName, info.versionName);
        } catch (Exception error) {
            Log.w(TAG, "Graphics menu unavailable", error);
            return false;
        }
    }

    private static boolean sceneEnabled(File files, String feature) {
        try {
            File directory = new File(files, ConfigRepository.HOOK_DIRECTORY_NAME);
            File flag = new File(directory, feature);
            return flag.isFile() && flag.length() == 1 && Files.readAllBytes(flag.toPath())[0] == '1';
        } catch (Exception failure) {
            Log.w(TAG, "Login role settings unavailable", failure);
            return false;
        }
    }

    private static void startLoginRoles(Context context, File module, boolean loginMedia, boolean managedGraphics) {
        try {
            File files = context.getExternalFilesDir(null);
            if (files == null) return;
            boolean active = new File(files, "wuwa_hook/ntegfx_active").isFile();
            boolean observeLogin = active && sceneEnabled(files, ConfigRepository.HOOK_LOGIN_ROLES_FILE)
                    || (GameServer.MODS_AVAILABLE && ConfigRepository.iunoEnabled(files));
            boolean camera = active && sceneEnabled(files, ConfigRepository.FIRST_PERSON_FILE);
            File background = new File(files, ConfigRepository.LOADING_BACKGROUND_PATH);
            boolean loading = loginMedia && background.isFile() && background.length() > 0 && background.length() <= 20L * 1024 * 1024;
            boolean extras = supportsGraphicsMenu(context);
            boolean frameMenu = active && extras && sceneEnabled(files, ConfigRepository.HOOK_MENU_FPS_FILE)
                    && !sceneEnabled(files, ConfigRepository.HOOK_NATIVE_120_FILE)
                    && ConfigRepository.frameRateForDisplay(context, 90) >= 90;
            if (!observeLogin && !loading && !camera && !extras && !managedGraphics) return;

            String assets = "assets/hook/arm64-v8a/";
            byte[] bridge;
            try (ZipFile zip = new ZipFile(module)) {
                ZipEntry entry = zip.getEntry(assets + "NteLoginRoles.dll");
                if (entry == null || entry.getSize() <= 0 || entry.getSize() > 256 * 1024) return;
                bridge = new byte[(int) entry.getSize()];
                try (DataInputStream input = new DataInputStream(zip.getInputStream(entry))) {
                    input.readFully(bridge);
                }
            }
            File library = new File(context.getCodeCacheDir(), "ntegfx_libwuwa_roles.so");
            if (library.exists() && !library.delete()) throw new IOException("Cannot refresh login roles module");
            extractAsset(module, assets + "libwuwa_roles.so", library);
            System.load(library.getAbsolutePath());
            startLoginRoleRuntime(bridge, observeLogin, loading, camera, frameMenu, extras,
                    managedGraphics ? ConfigRepository.frameRateForDisplay(context, 360) : 0);
        } catch (Exception | LinkageError failure) {
            Log.w(TAG, "Login roles unavailable, keeping normal display", failure);
        }
    }

    private static void startLoginMusic(Context context, File module, File directory, boolean official400) {
        try {
            LoginMusic.Track track = LoginMusic.selected(directory);
            if (track == null || (!official400 && track == LoginMusic.Track.VERSION_4)) return;
            if (track == LoginMusic.Track.CUSTOM &&
                    !LoginWem.valid(new File(context.getExternalFilesDir(null), LoginMusic.CUSTOM_PATH))) {
                Log.w(TAG, "Custom login music unavailable, keeping normal music");
                return;
            }
            File audio = new File(context.getCodeCacheDir(), "ntegfx_libwuwa_music.so");
            if (audio.exists() && !audio.delete()) throw new IOException("Cannot refresh music module");
            extractAsset(module, "assets/hook/arm64-v8a/libwuwa_music.so", audio);
            System.load(audio.getAbsolutePath());
            selectLoginMusic(track.mediaId);
        } catch (Throwable failure) {
            Log.w(TAG, "Login music unavailable, keeping normal music", failure);
        }
    }

    private static File frameRateTargetFile(Context context, File enabled, File target) {
        // 旧配置可能由 Root 写入并且只读。保留原档位，给当前进程单独提供适配值。
        try {
            if (!enabled.isFile() || !target.isFile() ||
                    !"1".equals(new String(Files.readAllBytes(enabled.toPath()), StandardCharsets.US_ASCII).trim())) {
                return target;
            }
            int requested = Integer.parseInt(
                    new String(Files.readAllBytes(target.toPath()), StandardCharsets.US_ASCII).trim());
            int effective = ConfigRepository.frameRateForDisplay(context, requested);
            if (effective == requested) return target;

            File runtimeTarget = new File(context.getCodeCacheDir(), "ntegfx_wuwa_targetfps");
            Files.write(runtimeTarget.toPath(), Integer.toString(effective).getBytes(StandardCharsets.US_ASCII));
            Log.i(TAG, "FPS target=" + requested + " display limit=" + effective);
            return runtimeTarget;
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "could not adapt FPS to the display", error);
            return target;
        }
    }

    /**
     * Loads the independent UID payload. It is packaged separately so a failure here can never
     * disturb the graphics hooks that were just installed.
     */
    private static void startUidPayload(Context context, File moduleApk, File directory) {
        try {
            File flag = new File(directory, ConfigRepository.HOOK_UID_FLAG_FILE);
            if (!UidNative.isEnabled(flag)) {
                Log.i(TAG, "uid payload skipped: disabled");
                return;
            }
            File library = new File(context.getCodeCacheDir(), "ntegfx_" + UID_LIB_NAME);
            if (library.exists() && !library.delete()) {
                throw new IOException("cannot remove cached uid payload");
            }
            extractAsset(moduleApk, UID_ASSET_PATH, library);
            System.load(library.getAbsolutePath());
            android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int code = UidNative.start(
                    new File(directory, "uid_log.txt").getAbsolutePath(),
                    flag.getAbsolutePath(),
                    new File(directory, ConfigRepository.HOOK_UID_MATCH_FILE).getAbsolutePath(),
                    Math.max(metrics.widthPixels, metrics.heightPixels),
                    Math.min(metrics.widthPixels, metrics.heightPixels));
            Log.i(TAG, "uid payload started: " + code);
        } catch (Throwable error) {
            Log.e(TAG, "uid payload failed", error);
        }
    }

    private static File moduleApk(Context context) throws Exception {
        // Preferred: ask PackageManager for the module APK. Under libxposed the module class
        // loader has no ProtectionDomain/CodeSource, so the old trick returns a null.
        try {
            ApplicationInfo info = context.getPackageManager()
                    .getApplicationInfo(MODULE_PACKAGE, 0);
            File apk = new File(info.sourceDir);
            Log.i(TAG, "module apk via PackageManager: " + apk + " size=" + apk.length());
            if (apk.isFile()) return apk;
        } catch (Throwable error) {
            Log.w(TAG, "PackageManager module lookup failed", error);
        }
        ProtectionDomain domain = MainHook.class.getProtectionDomain();
        CodeSource codeSource = domain == null ? null : domain.getCodeSource();
        if (codeSource != null) {
            File file = new File(codeSource.getLocation().toURI());
            Log.i(TAG, "module apk via code source: " + file + " size=" + file.length());
            if (file.isFile()) return file;
        }
        URL resource = MainHook.class.getClassLoader()
                .getResource("META-INF/xposed/java_init.list");
        Log.i(TAG, "module resource: " + resource);
        if (resource != null && "jar".equals(resource.getProtocol())) {
            String path = resource.getPath();
            int separator = path.indexOf("!/");
            if (separator > 0) {
                String apkPath = path.substring(0, separator);
                if (apkPath.startsWith("file:")) apkPath = apkPath.substring(5);
                File file = new File(apkPath);
                Log.i(TAG, "module apk via resource: " + file + " size=" + file.length());
                if (file.isFile()) return file;
            }
        }
        throw new IOException("cannot locate module APK");
    }

    private static void extractAsset(File apk, String assetPath, File destination) throws IOException {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry(assetPath);
            if (entry == null) throw new IOException("payload asset missing: " + assetPath);
            try (InputStream input = zip.getInputStream(entry);
                 OutputStream output = new FileOutputStream(destination)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (count > 0) output.write(buffer, 0, count);
                }
            }
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static native void setConfigPaths(
            String statePath, String flagPath, String modePath, String native120Path,
            String targetFpsPath);

    private static native void selectLoginMusic(int mediaId);
    private static native void startLoginRoleRuntime(byte[] bridge, boolean roles, boolean loading, boolean camera,
                                                     boolean frameMenu, boolean extras, int displayLimit);
    private static native void shutdown();
}

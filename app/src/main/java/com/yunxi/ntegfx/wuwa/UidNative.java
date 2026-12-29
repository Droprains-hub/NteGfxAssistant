package com.yunxi.ntegfx.wuwa;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * JNI entry of the payload that hides the Wuthering Waves player ID.
 *
 * <p>The library ships as {@code assets/hook/arm64-v8a/libwuwa_uid.so} and is extracted by the
 * LSPosed module inside the game process. All engine work happens on the game thread; this call
 * only resolves symbols and starts the two worker threads.</p>
 */
public final class UidNative {
    private UidNative() {}

    public static boolean isEnabled(File flag) throws IOException {
        if (!flag.isFile() || flag.length() > 65) return false;
        String value = new String(Files.readAllBytes(flag.toPath()), StandardCharsets.US_ASCII);
        // Match the native flag reader, including the legacy 2 + UTF-16 hex format.
        return value.equals("1") || value.matches("2(?:[0-9a-fA-F]{4}){1,16}");
    }

    /**
     * @param logPath   file the payload appends its own diagnostics to (masked, no raw ID)
     * @param flagPath  switch file, {@code 1} hides the ID and {@code 0} restores it
     * @param matchPath file holding the widget path fragment that identifies the target
     * @param screenWidth  current display width in pixels, used by the corner rule
     * @param screenHeight current display height in pixels, used by the corner rule
     * @return 0 when the workers started, a negative value on a JNI-side setup failure
     */
    public static native int start(
            String logPath, String flagPath, String matchPath, int screenWidth, int screenHeight);
}

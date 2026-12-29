// Adapted for NteGfxAssistant from Wuthering Visuals (Apache-2.0), 2026 云熙遇椿.
package com.yunxi.ntegfx.wuwa;

public final class ShellEscaper {
    private ShellEscaper() {}

    /** Returns one POSIX-sh-safe argument, including its surrounding quotes. */
    public static String quote(String value) {
        if (value == null) throw new IllegalArgumentException("value == null");
        return "'" + value.replace("'", "'\\''") + "'";
    }
}

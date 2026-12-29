package com.yunxi.ntegfx.wuwa;

/** Shared with WuwaDistance.cs. One ASCII digit per control, in display order. */
public final class WuwaDistances {
    public static final int COUNT = 5;
    public static final String PATH = "/ntegfx_wuwa/render_distance";

    private WuwaDistances() {}

    public static String decode(String saved, boolean legacyHighest) {
        if (saved != null) {
            if (saved.matches("[123]{5}")) return saved;
            if (saved.matches("[123]")) return saved + saved + saved + saved + saved;
        }
        return legacyHighest ? "33333" : "11111";
    }

    private static String prefix(String files) {
        return "DIR=" + ShellEscaper.quote(files + "/ntegfx_wuwa") + "\n"
                + "F=\"$DIR/render_distance\"\n"
                + "[ ! -L \"$DIR\" ] && [ ! -L \"$F\" ] || exit 44\n"
                + "[ ! -e \"$F\" ] || [ -f \"$F\" ] || exit 44\n";
    }

    static String readScript(String files) {
        return prefix(files) + "if [ -f \"$F\" ]; then head -c 8 \"$F\"; fi\n";
    }

    // A click changes only one byte, even if the other UI updated a different
    // control after this screen was opened. Old single-digit files expand once.
    static String writeScript(String files, int slot, int level, boolean legacyHighest) {
        if (slot < 0 || slot >= COUNT || level < 1 || level > 3) {
            throw new IllegalArgumentException("Distance selection");
        }
        return "set -e\n" + prefix(files)
                + "mkdir -p \"$DIR\"\n"
                + "old=''\nif [ -f \"$F\" ]; then old=$(head -c 8 \"$F\"); fi\n"
                + "case \"$old\" in\n"
                + "  [123][123][123][123][123]) ;;\n"
                + "  [123]) printf '%s' \"$old$old$old$old$old\" > \"$F\" ;;\n"
                + "  *) printf '%s' " + decode(null, legacyHighest) + " > \"$F\" ;;\n"
                + "esac\n"
                + "printf '%s' " + level + " | dd of=\"$F\" bs=1 seek=" + slot
                + " count=1 conv=notrunc 2>/dev/null\n"
                + "head -c 8 \"$F\"\n";
    }
}

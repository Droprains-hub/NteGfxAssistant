package com.yunxi.ntegfx.wuwa;

/** The game and the assistant share one digit per detail row, in DETAIL_SELECTORS order. */
final class WuwaDetails {
    static final String PATH = "/ntegfx_wuwa/detail_levels";
    private static final int COUNT = 5;

    private WuwaDetails() {}

    static boolean valid(String levels) {
        if (levels == null || levels.length() != COUNT) return false;
        for (int i = 0; i < COUNT; i++) {
            char c = levels.charAt(i);
            if (c < '0' || c > '3') return false;
        }
        return true;
    }

    private static String prefix(String files) {
        return "set -e\nDIR=" + ShellEscaper.quote(files + "/ntegfx_wuwa") + "\n"
                + "F=\"$DIR/detail_levels\"\n"
                + "[ ! -L \"$DIR\" ] && [ ! -L \"$F\" ] || exit 44\n"
                + "[ ! -e \"$F\" ] || [ -f \"$F\" ] || exit 44\n";
    }

    static String readScript(String files) {
        return prefix(files) + "if [ -f \"$F\" ] && [ \"$(wc -c < \"$F\")\" -eq 5 ]; then cat \"$F\"; elif [ -f \"$F\" ] && [ \"$(wc -c < \"$F\")\" -eq 4 ]; then cat \"$F\"; printf 0; fi\n";
    }

    // Only a full Apply with the game stopped may replace the whole record.
    static String publishScript(String files, String levels) {
        if (levels == null) return prefix(files) + "rm -f -- \"$F\"\n";
        if (!valid(levels)) throw new IllegalArgumentException("Invalid detail levels");
        return prefix(files) + "mkdir -p \"$DIR\"\nprintf '%s' " + levels + " > \"$F\"\ncat \"$F\"\n";
    }

    static String changeScript(String files, int slot, int level, String fallback) {
        if (slot < 0 || slot >= COUNT || level < 0 || level > 3 || !valid(fallback))
            throw new IllegalArgumentException("Invalid detail choice");
        return prefix(files) + "mkdir -p \"$DIR\"\nold=''\n"
                + "if [ -f \"$F\" ] && [ \"$(wc -c < \"$F\")\" -le 5 ]; then old=$(cat \"$F\"); fi\n"
                + "case \"$old\" in\n"
                + "  [0123][0123][0123][0123][0123]) ;;\n  [0123][0123][0123][0123]) printf 0 >> \"$F\" ;;\n"
                + "  *) printf '%s' " + fallback + " > \"$F\" ;;\nesac\n"
                + "printf '%s' " + level + " | dd of=\"$F\" bs=1 seek=" + slot
                + " count=1 conv=notrunc 2>/dev/null\ncat \"$F\"\n";
    }
}

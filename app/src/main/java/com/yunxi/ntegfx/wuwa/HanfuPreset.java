package com.yunxi.ntegfx.wuwa;

import java.io.File;

/** The fixed, local garment set used by the existing PEACH selection. */
final class HanfuPreset {
    private HanfuPreset() {}

    static final String PRINT = "NteIuno381_PEACH.png";
    static final String MOON = "NtePeachMoon.bin";
    static final String FROST_ID = "NteFrostID.png";
    private static final String FROST_ROUTE = "(^|;)(Feixue|Taidaonv)[|]Body(;|$)";
    static final String[] ASSETS = {
            PRINT, MOON,
            "NtePeachBody.bin", "NtePeachBodyTex.png",
            "NtePeachExtras.bin", "NtePeachExtrasTex.png"
    };

    // The renderer checks the enable file before opening either mesh.
    private static final String SETTINGS = "NtePeachMatMode.txt NtePeachParentSlot.txt "
            + "NtePeachExtraMode.txt NtePeachHide.txt NtePeachBody.tick";
    static final String ENABLE = "NtePeachBody.enable";

    private static final String LEGACY = "NteIuno381_JADE NteIuno381_ROSE NteIuno381_JADE_TRIM NteIuno381_ROSE_TRIM";
    private static final String DIAGNOSTICS = "NtePeachProbe.txt NtePeachBodyProbe.txt NtePeachMaterials.txt "
            + "NtePeachBones.txt NtePeachRefPose.txt NtePeachWhite.png";

    static String assetPath(String name) {
        if (PRINT.equals(name)) return "model-lab/Peach.png";
        if (MOON.equals(name)) return "model-lab/PeachMoon.bin";
        if (FROST_ID.equals(name)) return "model-lab/feixue/" + name;
        return "model-lab/hanfu/" + name;
    }

    // The same surface mask is used for either mesh slot.
    static boolean usesFrost(String marker) {
        return java.util.regex.Pattern.compile(FROST_ROUTE).matcher(marker).find();
    }

    // A uniform surface ID prevents the source character's emissive pattern leaking into new UVs.
    static boolean needsAtlasMask(String marker) {
        if (usesFrost(marker)) return true;
        for (String part : marker.split(";")) {
            if ("Linnai|Body".equals(part) || "PlayerFemale|Body".equals(part)) return true;
        }
        return false;
    }

    // Legacy external PBD2 outfits include a copy of the preset's petals.
    // Route them through the same standalone body renderer as other roles.
    // PBD3/4 keep their original material routes. A particle-only import
    // has no body file of its own and must keep the base hanfu.
    static boolean standaloneIuno(File garment) throws java.io.IOException {
        if (garment == null || new File(garment, ENABLE).exists() ||
                !new File(garment, "NtePeachExtras.bin").isFile() ||
                !new File(garment, "NtePeachBodyTex.png").isFile()) return false;
        File body = new File(garment, "NtePeachBody.bin");
        if (!body.isFile()) return false;
        try (java.io.DataInputStream input = new java.io.DataInputStream(new java.io.FileInputStream(body))) {
            return input.readInt() == 0x50424432;
        }
    }

    static String status(String saved) {
        StringBuilder script = new StringBuilder("if ");
        for (String file : (ENABLE + " " + SETTINGS + " " + String.join(" ", ASSETS)).split(" ")) {
            script.append("[ -s ").append(ShellEscaper.quote(saved + file)).append(" ] && ");
        }
        return script.append("{ [ -s ").append(ShellEscaper.quote(saved + FROST_ID))
                .append(" ] || ! grep -qE ").append(ShellEscaper.quote(FROST_ROUTE))
                .append(' ').append(ShellEscaper.quote(saved + ENABLE))
                .append("; }; then echo 1; else echo 0; fi").toString();
    }

    static String install(File cache, String saved) {
        return install(cache, saved, false);
    }

    static String install(File cache, String saved, boolean imported) {
        String models = String.join(" ", ASSETS);
        if (new File(cache, FROST_ID).isFile()) models += " " + FROST_ID;
        return "set -e\nsrc=" + ShellEscaper.quote(cache.getAbsolutePath())
                + "\ndir=" + ShellEscaper.quote(saved) + "\nmodels='" + models
                + "'\nsettings='" + SETTINGS + "'\nflag=" + ENABLE + "\n" + """
                [ -d "$dir" ] && [ ! -L "$dir" ] || exit 90
                cd "$dir"
                stage=$(mktemp -d .NteHanfu.XXXXXX)
                files="$models $settings $flag"
                trap 'for f in $files; do rm -f -- "$stage/$f"; done; rmdir "$stage"' EXIT
                for f in $files; do
                  [ ! -L "$f" ] && [ ! -d "$f" ] || exit 91
                done
                for f in $models; do
                  [ -s "$src/$f" ] || exit 92
                  cat "$src/$f" > "$stage/$f"
                  cmp -s "$src/$f" "$stage/$f" || exit 93
                done
                printf atlas > "$stage/NtePeachMatMode.txt"
                printf 5 > "$stage/NtePeachParentSlot.txt"
                printf @motion@ > "$stage/NtePeachExtraMode.txt"
                printf 3,4,5,7,11,12,18,20 > "$stage/NtePeachHide.txt"
                printf 1 > "$stage/NtePeachBody.tick"
                if [ -s "$src/$flag" ]; then
                  cat "$src/$flag" > "$stage/$flag"
                  cmp -s "$src/$flag" "$stage/$flag" || exit 94
                else
                  printf 1 > "$stage/$flag"
                fi
                for f in $files; do chmod 0644 "$stage/$f"; done
                """.replace("@motion@", imported ? "reactive" : "slow") + "rm -f -- \"$flag\" " + FROST_ID + " " + LEGACY + " " + DIAGNOSTICS + "\n" + """
                for f in $files; do mv -f "$stage/$f" "$f"; done
                """;
    }

    static String clear(String saved) {
        StringBuilder cmd = new StringBuilder("rm -f --");
        String files = ENABLE + " " + SETTINGS + " " + String.join(" ", ASSETS) + " " + FROST_ID + " " + LEGACY + " " + DIAGNOSTICS;
        for (String name : files.split(" ")) cmd.append(' ').append(ShellEscaper.quote(saved + name));
        return cmd.toString();
    }
}

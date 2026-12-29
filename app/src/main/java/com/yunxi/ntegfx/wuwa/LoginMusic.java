package com.yunxi.ntegfx.wuwa;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** A missing file disables the override. The original one-byte flag '1' stays valid. */
public final class LoginMusic {
    public static final String FLAG = "login_music";
    public static final String CUSTOM_PATH = "UE4Game/Client/Client/Saved/NteLoginMusic.wem";

    public enum Track {
        SAVING_LIGHT(1, "Saving Light", 616565208),
        JOURNEY(2, "待梦醒启程", 249599312),
        STAR(3, "远航星", 861217022),
        SPRING(4, "新泉之涌", 315337988),
        CUSTOM(5, "自定义", -1),
        // Code 5 belongs to existing imported songs. Never renumber it.
        VERSION_4(6, "4.0 登录曲", 850473673);

        public final int code;
        public final String title;
        public final int mediaId;

        Track(int code, String title, int mediaId) {
            this.code = code;
            this.title = title;
            this.mediaId = mediaId;
        }

        public static Track fromCode(int code) {
            for (Track track : values()) if (track.code == code) return track;
            return null;
        }
    }

    private LoginMusic() {}

    public static Track selected(File directory) throws IOException {
        var flag = new File(directory, FLAG).toPath();
        if (!Files.isRegularFile(flag, LinkOption.NOFOLLOW_LINKS)) return null;
        try (InputStream stream = Files.newInputStream(flag)) {
            int code = stream.read() - '0';
            return stream.read() == -1 ? Track.fromCode(code) : null;
        }
    }

    static Track parse(String raw) {
        return raw.length() == 1 ? Track.fromCode(raw.charAt(0) - '0') : null;
    }

    static String readScript(String directory) {
        return "flag=" + ShellEscaper.quote(directory + "/" + FLAG) + "\n" + """
                if [ -f "$flag" ] && [ ! -L "$flag" ] && [ "$(wc -c < "$flag")" -eq 1 ]; then
                  cat "$flag"
                fi
                """;
    }

    // Only the active copy belongs to the game. The library stays in app-private storage.
    static String publishScript(String source, String destination) {
        return "src=" + ShellEscaper.quote(source) + "\ndst=" + ShellEscaper.quote(destination) + "\n" + """
                parent=$(dirname "$dst") || exit 93
                [ -d "$parent" ] && [ ! -L "$parent" ] && [ ! -L "$dst" ] && [ ! -d "$dst" ] || exit 93
                tmp=$(mktemp "$parent/.NteLoginMusic.XXXXXX") || exit 94
                trap 'rm -f -- "$tmp"' EXIT
                cat "$src" > "$tmp" && chmod 0644 "$tmp" && cmp -s "$src" "$tmp" &&
                  mv -f "$tmp" "$dst" || exit 95
                """;
    }

    static String writeScript(String directory, Track track) {
        String prefix = "dir=" + ShellEscaper.quote(directory) + "\nflag=\"$dir/" + FLAG + "\"\n"
                + "[ ! -L \"$dir\" ] || exit 90\n";
        if (track == null) return prefix + "rm -f -- \"$flag\"\n";
        // Publish only the complete byte. This runs after the module directory is created.
        return prefix + "choice=" + track.code + "\n" + """
                [ -d "$dir" ] && [ ! -d "$flag" ] && [ ! -L "$flag" ] || exit 90
                tmp=$(mktemp "$dir/.login_music.XXXXXX") || exit 91
                trap 'rm -f -- "$tmp"' EXIT
                printf '%s' "$choice" > "$tmp" && chmod 0644 "$tmp" &&
                  [ "$(cat "$tmp")" = "$choice" ] && mv -f "$tmp" "$flag" || exit 92
                """;
    }
}

package com.yunxi.ntegfx.wuwa;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** Validates the fixed 48 kHz stereo Opus layout produced by the importer. */
public final class LoginWem {
    public static final int SAMPLES = 3_712_000;
    public static final int FRAME = 960;
    public static final int MAX_BYTES = 5 * 1024 * 1024;

    private LoginWem() {}

    public static boolean valid(File file) throws IOException {
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return false;
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long size = in.length();
            if (size < 72 || size > MAX_BYTES) return false;
            byte[] header = new byte[64];
            in.readFully(header);
            ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            int skip = h.getShort(52) & 0xffff;
            int count = (SAMPLES + skip + FRAME - 1) / FRAME;
            if (h.getInt(0) != 0x46464952 || h.getInt(4) != size - 8 ||
                h.getInt(8) != 0x45564157 || h.getInt(12) != 0x20746d66 ||
                h.getInt(16) != 36 || h.getShort(20) != 0x3041 || h.getShort(22) != 2 ||
                h.getInt(24) != 48000 || h.getShort(38) != FRAME ||
                h.getInt(44) != SAMPLES || skip >= FRAME || h.getInt(48) != count ||
                h.getShort(54) != 1 || h.getInt(56) != 0x6b656573 ||
                h.getInt(60) != count * 2 || size < 72 + count * 2) return false;
            byte[] lengths = new byte[count * 2 + 8];
            in.readFully(lengths);
            ByteBuffer table = ByteBuffer.wrap(lengths).order(ByteOrder.LITTLE_ENDIAN);
            int total = 0;
            for (int i = 0; i < count; i++) {
                int bytes = table.getShort() & 0xffff;
                if (bytes < 1 || bytes > 1275) return false;
                total += bytes;
            }
            return table.getInt() == 0x61746164 && table.getInt() == total &&
                    size == 72 + count * 2 + total + (total & 1);
        }
    }
}

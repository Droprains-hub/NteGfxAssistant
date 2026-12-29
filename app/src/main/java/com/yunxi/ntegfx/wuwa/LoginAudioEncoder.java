package com.yunxi.ntegfx.wuwa;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.*;
import java.nio.*;
import java.util.ArrayList;

/** Offline import only. Both conversion and storage use the login event's fixed length. */
final class LoginAudioEncoder {
    private LoginAudioEncoder() {}

    static final int RATE = 48000, FRAME = LoginWem.FRAME, LIMIT = LoginWem.SAMPLES;
    static final ByteOrder LE = ByteOrder.LITTLE_ENDIAN;
    static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
    static final int CONFIG = MediaCodec.BUFFER_FLAG_CODEC_CONFIG;

    static void require(boolean condition, String error) throws IOException {
        if (!condition) throw new IOException(error);
    }

    static short[] decode(File name) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try (FileInputStream source = new FileInputStream(name)) {
            extractor.setDataSource(source.getFD());
            int track = 0;
            while (track < extractor.getTrackCount() &&
                    !extractor.getTrackFormat(track).getString("mime").startsWith("audio/")) track++;
            require(track < extractor.getTrackCount(), "No audio");
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            decoder = MediaCodec.createDecoderByType(format.getString("mime"));
            decoder.configure(format, null, null, 0);
            decoder.start();
            int rate = 0, channels = 0, used = 0;
            short[] pcm = null;
            boolean ended = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.nanoTime() + 60000000000L;
            while (true) {
                require(System.nanoTime() < deadline, "Decoder timeout");
                int in = ended ? -1 : decoder.dequeueInputBuffer(0);
                if (in >= 0) {
                    int n = extractor.readSampleData(decoder.getInputBuffer(in), 0);
                    ended = n < 0;
                    decoder.queueInputBuffer(in, 0, Math.max(0, n),
                        ended ? 0 : extractor.getSampleTime(), ended ? EOS : 0);
                    if (!ended) extractor.advance();
                }
                int out = decoder.dequeueOutputBuffer(info, in < 0 ? 1000 : 0);
                if (out < 0) continue;
                if (info.size > 0 && (info.flags & CONFIG) == 0) {
                    MediaFormat f = decoder.getOutputFormat(out);
                    int sr = f.getInteger("sample-rate"), ch = f.getInteger("channel-count");
                    require(sr >= 8000 && sr <= 48000 && (ch == 1 || ch == 2)
                        && f.getInteger("pcm-encoding", AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_16BIT,
                        "Expected 16-bit mono/stereo up to 48 kHz");
                    if (pcm == null) {
                        channels = ch; rate = sr;
                        pcm = new short[(int)((long)LIMIT * rate / RATE + 2) * ch];
                    }
                    require(sr == rate && ch == channels, "Format changed mid-stream");
                    ShortBuffer raw = decoder.getOutputBuffer(out).order(LE).asShortBuffer();
                    int take = Math.min(raw.remaining(), pcm.length - used);
                    raw.get(pcm, used, take);
                    used += take;
                }
                decoder.releaseOutputBuffer(out, false);
                if ((info.flags & EOS) != 0 || (pcm != null && used >= pcm.length)) break;
            }
            require(used >= channels && channels > 0, "Empty decoded stream");
            int frames = used / channels;
            int period = Math.min(LIMIT, (int)((long)frames * RATE / rate));
            short[] result = new short[LIMIT * 2];
            for (int i = 0; i < LIMIT; ++i) {
                int pos = i % period;
                double src = (double)pos * rate / RATE;
                int l = (int)src, r = Math.min(l+1, frames-1);
                double blend = src - l;
                double gain = Math.min(1.0, Math.min(i / 2400.0, (LIMIT-1-i) / 9600.0));
                // Soften the seam when repeating a short recording.
                if (period < LIMIT) {
                    int fade = Math.max(1, Math.min(240, period / 8));
                    gain *= Math.min(1.0, Math.min(pos, period-1-pos) / (double)fade);
                }
                for (int c = 0; c < 2; ++c) {
                    int k = c % channels;
                    result[2*i+c] = (short)Math.round(gain *
                        ((1-blend)*pcm[l*channels+k] + blend*pcm[r*channels+k]));
                }
            }
            return result;
        } finally {
            if (decoder != null) decoder.release();
            extractor.release();
        }
    }

    // Android may wrap OpusHead in a codec-specific block with an AOPUSHDR prefix.
    static int delay(ByteBuffer source) {
        if (source == null) return -1;
        ByteBuffer b = source.duplicate().order(LE);
        for (int pos=b.position(); pos <= b.limit()-19; pos++) {
            if (b.getLong(pos) == 0x646165487375704fL && b.get(pos+9) == 2)
                return b.getShort(pos+10) & 65535;
        }
        return -1;
    }

    static void encode(short[] pcm, File target) throws IOException {
        MediaCodec encoder = MediaCodec.createEncoderByType("audio/opus");
        ArrayList<byte[]> packets = new ArrayList<>();
        int samples = pcm.length / 2, skip = -1;
        try {
            MediaFormat f = MediaFormat.createAudioFormat("audio/opus", RATE, 2);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 96000);
            encoder.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            int submitted = 0;
            boolean ended = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.nanoTime() + 60000000000L;
            while (true) {
                require(System.nanoTime() < deadline, "Encoder timeout");
                int in = ended ? -1 : encoder.dequeueInputBuffer(0);
                if (in >= 0) {
                    ByteBuffer data = encoder.getInputBuffer(in).order(LE);
                    // Flush one extra frame to cover Opus pre-skip even for exact 20 ms inputs.
                    int n = Math.min(FRAME, samples + FRAME - submitted);
                    ended = n == 0;
                    ShortBuffer dest = data.asShortBuffer();
                    int valid = Math.max(0, Math.min(n, samples - submitted));
                    if (valid > 0) dest.put(pcm, submitted*2, valid*2);
                    while (dest.position() < n*2) dest.put((short)0);
                    encoder.queueInputBuffer(in, 0, n*4, (long)submitted*1000000 / RATE, ended ? EOS : 0);
                    submitted += n;
                }
                int out = encoder.dequeueOutputBuffer(info, in < 0 ? 1000 : 0);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    skip = delay(encoder.getOutputFormat().getByteBuffer("csd-0"));
                }
                if (out < 0) continue;
                if (skip < 0 && (info.flags & CONFIG) != 0)
                    skip = delay(encoder.getOutputBuffer(out));
                if (info.size > 0 && (info.flags & CONFIG) == 0) {
                    require(info.size <= 1275 && packets.size() < LIMIT / FRAME + 5, "Invalid packet");
                    byte[] packet = new byte[info.size];
                    encoder.getOutputBuffer(out).get(packet);
                    int toc = packet[0] & 255, config = toc >>> 3;
                    require((toc & 3) == 0 && (config < 12 ? config%4 == 1 :
                            config < 16 ? config%2 == 1 : config%4 == 3), "Expected 20 ms Opus packets");
                    packets.add(packet);
                }
                encoder.releaseOutputBuffer(out, false);
                if ((info.flags & EOS) != 0) break;
            }
        } finally {
            encoder.release();
        }
        require(skip >= 0 && skip < FRAME, "Missing Opus pre-skip");
        int count = (samples + skip + FRAME-1) / FRAME;
        require(packets.size() >= count, "Insufficient Opus packets");
        int payload = 0;
        for (int i=0; i<count; i++) payload += packets.get(i).length;
        // Wwise multistream Opus (0x3041). Plain media only, no game index or bank.
        int size = 72 + 2*count + payload;
        ByteBuffer b = ByteBuffer.allocate(size + (payload & 1)).order(LE);
        b.putInt(0x46464952).putInt(b.capacity()-8).putInt(0x45564157);
        b.putInt(0x20746d66).putInt(36).putShort((short)0x3041).putShort((short)2);
        b.putInt(RATE).putInt((int)((long)payload*RATE/samples)).putInt(0);
        b.putShort((short)18).putShort((short)FRAME).putInt(0x3102);
        b.putInt(samples).putInt(count).putShort((short)skip).putShort((short)1);
        b.putInt(0x6b656573).putInt(count*2);
        for (int i=0; i<count; i++) b.putShort((short)packets.get(i).length);
        b.putInt(0x61746164).putInt(payload);
        for (int i=0; i<count; i++) b.put(packets.get(i));
        require(b.position() == size, "Unexpected RIFF layout");
        try (FileOutputStream f = new FileOutputStream(target)) { f.write(b.array()); }
    }

    static void convert(File source, File target) throws IOException {
        encode(decode(source), target);
    }
}

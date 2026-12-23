package pl.perigee.longplaysplitter.audio;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/**
 * The frame table — a streaming walk over an mp3, no decoding (TDD-0001, FR-0003).
 *
 * <p>The walk is <b>streaming on purpose</b>: a 2-hour file is ~188 000 frames and a
 * 500 MB file must never be loaded into memory (TDD-0001 §6). It runs one sequential
 * pass and answers all requested boundary times at once.
 */
public final class FrameWalk {

    /** One audio frame as the walk sees it. */
    public record Frame(long offset, int size, int samples, int sampleRate, int bitrateKbps, int channels, double startSec) {}

    /** Result of one walk: the duration plus the offset for each requested time. */
    public record Result(double durationSec, long firstAudioOffset, long lastFrameEnd, long[] offsets, Frame firstFrame) {}

    public static final class NotAnMp3Exception extends Exception {
        public NotAnMp3Exception(String message) { super(message); }
    }

    private static final int[] BR_V1L1 = {0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448, 0};
    private static final int[] BR_V1L2 = {0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 0};
    private static final int[] BR_V1L3 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0};
    private static final int[] BR_V2L1 = {0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256, 0};
    private static final int[] BR_V2L2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0};
    private static final int[] BR_V2L3 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0};
    private static final int[] SR_V1 = {44100, 48000, 32000, 0};
    private static final int[] SR_V2 = {22050, 24000, 16000, 0};
    private static final int[] SR_V25 = {11025, 12000, 8000, 0};

    private FrameWalk() {}

    /** Byte offset of the first audio byte, skipping an ID3v2 header (and its footer). */
    static long skipId3v2(byte[] head) {
        if (head.length < 10) return 0;
        if (head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
            int size = ((head[6] & 0x7F) << 21) | ((head[7] & 0x7F) << 14)
                    | ((head[8] & 0x7F) << 7) | (head[9] & 0x7F);
            long total = 10L + size;
            if ((head[5] & 0x10) != 0) total += 10; // footer present
            return total;
        }
        return 0;
    }

    /**
     * Decode a 4-byte header window: {size, samples, sampleRate, bitrateKbps, channels},
     * or null when the window is not a valid frame header.
     */
    static int[] header(int h) {
        if ((h & 0xFFE00000) != 0xFFE00000) return null;
        int ver = (h >> 19) & 0b11;        // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5, 1 = invalid
        int layerBits = (h >> 17) & 0b11;  // 3 = L1, 2 = L2, 1 = L3, 0 = invalid
        if (ver == 1 || layerBits == 0) return null;
        int layer = 4 - layerBits;
        int brIdx = (h >> 12) & 0xF;
        int srIdx = (h >> 10) & 0b11;
        int pad = (h >> 9) & 1;
        int chanMode = (h >> 6) & 0b11;
        if (brIdx == 0 || brIdx == 15 || srIdx == 3) return null;

        int[] brTab = ver == 3
                ? (layer == 1 ? BR_V1L1 : layer == 2 ? BR_V1L2 : BR_V1L3)
                : (layer == 1 ? BR_V2L1 : layer == 2 ? BR_V2L2 : BR_V2L3);
        int bitrate = brTab[brIdx];
        int sr = ver == 3 ? SR_V1[srIdx] : ver == 2 ? SR_V2[srIdx] : SR_V25[srIdx];
        if (sr == 0) return null;

        int samples, size;
        if (layer == 1) {
            samples = 384;
            size = (12 * bitrate * 1000 / sr + pad) * 4;
        } else if (layer == 2) {
            samples = 1152;
            size = 144 * bitrate * 1000 / sr + pad;
        } else {
            samples = ver == 3 ? 1152 : 576;
            size = (ver == 3 ? 144 : 72) * bitrate * 1000 / sr + pad;
        }
        if (size <= 4) return null;
        return new int[]{size, samples, sr, bitrate, chanMode == 3 ? 1 : 2};
    }

    /**
     * Walk the file once, in order. Answers for every time in {@code timesSec}: the
     * offset of the first frame whose start time is {@code >= t} (clamped to the audio).
     */
    public static Result walk(Path file, double[] timesSec) throws IOException, NotAnMp3Exception {
        long fileLen = Files.size(file);

        double[] times = timesSec == null ? new double[0] : timesSec.clone();
        Integer[] order = new Integer[times.length];
        for (int i = 0; i < times.length; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingDouble(i -> times[i]));
        long[] answers = new long[times.length];
        Arrays.fill(answers, -1L);

        long id3Skip;
        try (InputStream raw = Files.newInputStream(file)) {
            byte[] head = new byte[10];
            int headN = readFully(raw, head, 10);
            id3Skip = skipId3v2(headN < 10 ? Arrays.copyOf(head, headN) : head);
        }
        try (InputStream audio = new BufferedInputStream(Files.newInputStream(file), 1 << 16)) {
            skipFully(audio, id3Skip);
            return walkFrom(audio, fileLen, id3Skip, times, order, answers);
        }
    }

    private static Result walkFrom(InputStream in, long fileLen, long startOffset,
                                    double[] times, Integer[] order, long[] answers)
            throws IOException, NotAnMp3Exception {

        byte[] w = new byte[4];
        int wn = readFully(in, w, 4);
        long pos = startOffset;
        double t = 0.0;
        int nextTime = 0;
        long firstAudioOffset = -1;
        long lastFrameEnd = -1;
        Frame firstFrame = null;
        int frameCount = 0;
        boolean firstSeen = false;

        while (wn == 4) {
            int h = ((w[0] & 0xFF) << 24) | ((w[1] & 0xFF) << 16)
                    | ((w[2] & 0xFF) << 8) | (w[3] & 0xFF);
            int[] shape = header(h);

            if (shape == null || pos + shape[0] > fileLen) {
                // lost sync: shift one byte left, read one new byte
                w[0] = w[1]; w[1] = w[2]; w[2] = w[3];
                int one = in.read();
                if (one < 0) break;
                w[3] = (byte) one;
                pos++;
                continue;
            }

            int size = shape[0], samples = shape[1], sr = shape[2], bitrate = shape[3], channels = shape[4];

            if (!firstSeen) {
                // the first frame may be a Xing/Info metadata frame — not audio (TDD-0001 §2)
                byte[] probe = new byte[Math.min(size, 256)];
                int got = readFully(in, probe, probe.length);
                firstSeen = true;
                boolean isMetadata = containsAscii(probe, got, "Xing") || containsAscii(probe, got, "Info");
                skipFully(in, size - 4 - got); // rest of this frame's payload
                if (isMetadata) {
                    pos += size;
                    wn = readFully(in, w, 4);
                    continue;
                }
            } else {
                skipFully(in, size - 4);
            }

            // the first frame that is actually audio (the Xing/Info frame is not)
            if (firstAudioOffset < 0) {
                firstAudioOffset = pos;
                firstFrame = new Frame(pos, size, samples, sr, bitrate, channels, t);
            }

            // every requested time at or before this frame's start resolves to this frame
            while (nextTime < order.length && times[order[nextTime]] <= t) {
                answers[order[nextTime]] = pos;
                nextTime++;
            }

            frameCount++;
            pos += size;
            lastFrameEnd = pos;
            t += (double) samples / sr;

            wn = readFully(in, w, 4);
        }

        // times past the last frame clamp to the end of the audio
        while (nextTime < order.length) {
            answers[order[nextTime]] = lastFrameEnd < 0 ? 0 : lastFrameEnd;
            nextTime++;
        }

        if (frameCount == 0) {
            throw new NotAnMp3Exception("no MPEG audio frames found");
        }
        return new Result(t, firstAudioOffset, lastFrameEnd, answers, firstFrame);
    }

    private static boolean containsAscii(byte[] buf, int len, String needle) {
        byte[] pat = needle.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i + pat.length <= len; i++) {
            for (int j = 0; j < pat.length; j++) {
                if (buf[i + j] != pat[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    private static int readFully(InputStream in, byte[] buf, int want) throws IOException {
        int off = 0;
        while (off < want) {
            int r = in.read(buf, off, want - off);
            if (r < 0) break;
            off += r;
        }
        return off;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long left = n;
        while (left > 0) {
            long s = in.skip(left);
            if (s <= 0) {
                if (in.read() < 0) return;
                left--;
            } else {
                left -= s;
            }
        }
    }
}

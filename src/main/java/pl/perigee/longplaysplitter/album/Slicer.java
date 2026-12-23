package pl.perigee.longplaysplitter.album;

import pl.perigee.longplaysplitter.audio.FrameWalk;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Slicing — a track's time range becomes a standalone mp3 byte stream (FR-0013).
 *
 * <p>The bytes are copied verbatim: no decode, no re-encode (ADR-0020, NFR-0001).
 * Both ends land on frame boundaries, and the same mapping is used for a track's start
 * and its predecessor's end, so consecutive tracks meet at the same byte (ADR-0024).
 */
public final class Slicer {

    private Slicer() {}

    /**
     * Copy {@code [fromOffset, toOffset)} of the source into {@code target}.
     * Offsets come from {@link FrameWalk} — they are always frame boundaries.
     */
    public static void slice(Path source, long fromOffset, long toOffset, Path target) throws IOException {
        if (toOffset <= fromOffset) {
            throw new IOException("empty slice: " + fromOffset + ".." + toOffset);
        }
        long remaining = toOffset - fromOffset;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(source), 1 << 16);
             OutputStream out = Files.newOutputStream(target)) {
            skipFully(in, fromOffset);
            byte[] buf = new byte[1 << 16];
            while (remaining > 0) {
                int want = (int) Math.min(buf.length, remaining);
                int r = in.read(buf, 0, want);
                if (r < 0) break;
                out.write(buf, 0, r);
                remaining -= r;
            }
        }
        if (remaining > 0) {
            throw new IOException("source ended " + remaining + " bytes early");
        }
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

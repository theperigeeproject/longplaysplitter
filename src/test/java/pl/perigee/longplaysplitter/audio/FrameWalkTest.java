package pl.perigee.longplaysplitter.audio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** TDD-0001 — the frame walk, on synthetic frames plus the real files when present. */
class FrameWalkTest {

    // 320 kbps, 44100 Hz, MPEG1 Layer III, stereo → 1044 bytes/frame, 1152 samples (26.122 ms)
    private static byte[] frame() {
        byte[] f = new byte[1044];
        f[0] = (byte) 0xFF;
        f[1] = (byte) 0xFB;
        f[2] = (byte) 0xE0;
        f[3] = (byte) 0x00;
        return f;
    }

    private static byte[] id3v2(int payload) {
        byte[] h = new byte[10 + payload];
        h[0] = 'I'; h[1] = 'D'; h[2] = '3';
        h[3] = 3; h[4] = 0; h[5] = 0;
        h[6] = (byte) ((payload >> 21) & 0x7F);
        h[7] = (byte) ((payload >> 14) & 0x7F);
        h[8] = (byte) ((payload >> 7) & 0x7F);
        h[9] = (byte) (payload & 0x7F);
        return h;
    }

    private static Path write(Path dir, String name, byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p);
        Path f = dir.resolve(name);
        Files.write(f, out.toByteArray());
        return f;
    }

    @Test
    void headerDecodesA320kbpsFrame() {
        int[] s = FrameWalk.header(0xFFFBE000);
        assertNotNull(s);
        assertEquals(1044, s[0]);   // size
        assertEquals(1152, s[1]);   // samples
        assertEquals(44100, s[2]);  // sample rate
        assertEquals(320, s[3]);    // bitrate
        assertEquals(2, s[4]);      // channels
    }

    @Test
    void junkIsNotAHeader() {
        assertNull(FrameWalk.header(0x00000000));
        assertNull(FrameWalk.header(0xFFFBEFFF)); // invalid sample rate index
    }

    @Test
    void skipsId3v2AndCountsFrames(@TempDir Path dir) throws Exception {
        byte[] f = frame();
        Path p = write(dir, "a.mp3", id3v2(20), f, f, f);

        var r = FrameWalk.walk(p, new double[0]);
        assertEquals(30 + 3 * 1044L, Files.size(p));
        assertEquals(30, r.firstAudioOffset());          // 10-byte header + 20 payload
        assertEquals(30 + 3 * 1044L, r.lastFrameEnd());
        assertEquals(3 * 1152 / 44100.0, r.durationSec(), 1e-9);
    }

    @Test
    void timeToOffsetMapsToTheNextFrameStart(@TempDir Path dir) throws Exception {
        byte[] f = frame();
        Path p = write(dir, "b.mp3", f, f, f, f);
        double fr = 1152 / 44100.0;

        // 0 → frame 0; just past frame 1's start → frame 2; past the end → end of audio
        var r = FrameWalk.walk(p, new double[]{0.0, fr * 1.001, fr * 4.1});
        assertEquals(0, r.offsets()[0]);
        assertEquals(2 * 1044L, r.offsets()[1]);
        assertEquals(4 * 1044L, r.offsets()[2]);
    }

    @Test
    void aXingFrameIsNotAudio(@TempDir Path dir) throws Exception {
        byte[] marker = new byte[1044];
        System.arraycopy(frame(), 0, marker, 0, 4);
        byte[] xing = "Xing".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(xing, 0, marker, 40, 4);

        byte[] f = frame();
        Path p = write(dir, "c.mp3", marker, f, f);

        var r = FrameWalk.walk(p, new double[0]);
        assertEquals(1044, r.firstAudioOffset());   // the metadata frame was skipped
        assertEquals(3 * 1044L, r.lastFrameEnd());
        assertEquals(2 * 1152 / 44100.0, r.durationSec(), 1e-9); // two audio frames, not three
    }

    @Test
    void noFramesAtAllIsAnError(@TempDir Path dir) throws Exception {
        Path p = write(dir, "d.mp3", new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12});
        assertThrows(FrameWalk.NotAnMp3Exception.class, () -> FrameWalk.walk(p, new double[0]));
    }

    @Test
    void resyncsOverJunkBytes(@TempDir Path dir) throws Exception {
        byte[] f = frame();
        Path p = write(dir, "e.mp3", f, new byte[]{0, 0, 0}, f);
        var r = FrameWalk.walk(p, new double[0]);
        assertEquals(2 * 1152 / 44100.0, r.durationSec(), 1e-9);
    }

    /**
     * Cross-check against the probes from session 1 (TDD-0001). Skipped when the
     * musocratia music directory is not present on this machine.
     */
    @Test
    void matchesTheProbeNumbersWhenTheRealFilesArePresent() throws Exception {
        Path real = Path.of("/workzone/angelica/perigee/musocratia/music/Bardal - POR FAWÓR.mp3");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(real), "reference mp3 not present");

        var r = FrameWalk.walk(real, new double[]{0.0});
        // 4726 audio frames (4727 with the Info frame the probe counted): 4726*1152/44100
        assertEquals(123.455, r.durationSec(), 0.01);
        assertEquals(4939276, r.lastFrameEnd());
        // the first frame (offset 45) is the Info metadata frame → audio starts after it
        assertEquals(45 + 1044, r.firstAudioOffset());
        assertEquals(45 + 1044, r.firstFrame().offset());
    }
}

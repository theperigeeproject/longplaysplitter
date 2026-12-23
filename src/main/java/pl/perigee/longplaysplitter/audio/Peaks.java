package pl.perigee.longplaysplitter.audio;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.DecoderException;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Peaks — loudness per 25 ms, one byte per window (FR-0004, TDD-0002).
 *
 * <p>Decodes with jlayer 1.0.1.4 (pure Java). The stored value is the <b>unamplified</b>
 * RMS scaled to 0..255: display gain is a client-side constant, because an amplifying
 * gain here would clip loud passages irreversibly (measured: gain 2.0 clips 173 of 4936
 * windows of the reference file).
 */
public final class Peaks {

    /** Window size in milliseconds — FR-0004 fixes it. */
    public static final int WINDOW_MS = 25;

    private Peaks() {}

    /** Compute the peaks: one byte per 25 ms window. */
    public static byte[] compute(Path mp3) throws IOException {
        List<Byte> out = new ArrayList<>();
        Bitstream bs = null;
        try (InputStream raw = Files.newInputStream(mp3)) {
            bs = new Bitstream(new BufferedInputStream(raw, 1 << 16));
            Decoder dec = new Decoder();
            long samplePos = 0;
            double acc = 0;
            long n = 0;
            Header hdr;
            while ((hdr = bs.readFrame()) != null) {
                SampleBuffer sb;
                try {
                    sb = (SampleBuffer) dec.decodeFrame(hdr, bs);
                } catch (DecoderException e) {
                    throw new IOException("cannot decode mp3: " + e.getMessage(), e);
                }
                short[] pcm = sb.getBuffer();
                int ch = Math.max(1, sb.getChannelCount());
                int sr = sb.getSampleFrequency();
                int perCh = sb.getBufferLength() / ch;
                int framesPerWin = Math.max(1, (int) Math.round(sr * WINDOW_MS / 1000.0));

                int i = 0;
                while (i < perCh) {
                    long into = samplePos % framesPerWin;
                    int take = (int) Math.min(framesPerWin - into, perCh - i);
                    for (int k = 0; k < take; k++) {
                        for (int c = 0; c < ch; c++) {
                            double v = pcm[(i + k) * ch + c] / 32768.0;
                            acc += v * v;
                            n++;
                        }
                    }
                    i += take;
                    samplePos += take;
                    if (samplePos % framesPerWin == 0) {
                        double rms = n == 0 ? 0 : Math.sqrt(acc / n);
                        out.add((byte) Math.min(255, (int) Math.round(rms * 255.0)));
                        acc = 0;
                        n = 0;
                    }
                }
                bs.closeFrame();
            }
        } catch (BitstreamException e) {
            throw new IOException("cannot read mp3 stream: " + e.getMessage(), e);
        } finally {
            if (bs != null) {
                try { bs.close(); } catch (BitstreamException ignored) {}
            }
        }
        byte[] peaks = new byte[out.size()];
        for (int i = 0; i < peaks.length; i++) peaks[i] = out.get(i);
        return peaks;
    }

    /** Write a peaks array to its cache file. */
    public static void write(Path file, byte[] peaks) throws IOException {
        Files.write(file, peaks);
    }

    /** Read a cached peaks array, or null when absent. */
    public static byte[] read(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            return null;
        }
    }
}

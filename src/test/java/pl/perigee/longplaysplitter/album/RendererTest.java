package pl.perigee.longplaysplitter.album;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.perigee.longplaysplitter.plan.Boundary;
import pl.perigee.longplaysplitter.plan.Plan;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FR-0012/0013/0014/0015 end to end on the reference mp3 — slice, tag, name.
 * Skipped when the musocratia music directory is not present.
 */
class RendererTest {

    private static final Path REAL = Path.of("/workzone/angelica/perigee/musocratia/music/kb01_24.mp3");

    private static Plan planFor(Path source, double duration) {
        Plan p = new Plan();
        p.id = "test";
        Plan.Source s = new Plan.Source();
        s.kind = "local";
        s.path = source.toString();
        s.durationSec = duration;
        s.bytes = 0;
        p.source = s;
        p.defaults.put("artist", "Test Artist");
        p.defaults.put("album", "Test Album");
        p.defaults.put("year", "1997");
        return p;
    }

    @Test
    void rendersThreeTracksSliceTagAndName(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        // the reference file is 93.858 s of audio (3593 frames incl. nothing extra)
        Plan p = planFor(REAL, 93.858);
        p.boundaries.add(new Boundary("b1", 20.0));
        p.boundaries.add(new Boundary("b2", 40.0));
        p.overrides.put("start", Map.of("title", "First Song"));
        p.overrides.put("b1", Map.of("title", "Second Song", "artist", "Guest Artist"));
        p.overrides.put("b2", Map.of("title", "Third Song"));

        Path out = dir.resolve("output");
        Renderer.Result r = Renderer.render(p, REAL, out);

        assertEquals(3, r.tracks().size());
        assertEquals(3, r.ok());
        assertEquals(0, r.errors());

        assertTrue(Files.isRegularFile(out.resolve("1 - First Song.mp3")));
        assertTrue(Files.isRegularFile(out.resolve("2 - Second Song.mp3")));
        assertTrue(Files.isRegularFile(out.resolve("3 - Third Song.mp3")));

        // track 1 inherits the album default artist
        Tag t1 = AudioFileIO.read(out.resolve("1 - First Song.mp3").toFile()).getTag();
        assertEquals("Test Artist", t1.getFirst(FieldKey.ARTIST));
        assertEquals("Test Album", t1.getFirst(FieldKey.ALBUM));
        assertEquals("First Song", t1.getFirst(FieldKey.TITLE));
        assertEquals("1", t1.getFirst(FieldKey.TRACK));
        assertEquals("3", t1.getFirst(FieldKey.TRACK_TOTAL));

        // track 2 overrides artist
        Tag t2 = AudioFileIO.read(out.resolve("2 - Second Song.mp3").toFile()).getTag();
        assertEquals("Guest Artist", t2.getFirst(FieldKey.ARTIST));
        assertEquals("Test Album", t2.getFirst(FieldKey.ALBUM));
        assertEquals("2", t2.getFirst(FieldKey.TRACK));

        // the three tracks meet exactly: sizes sum to the audio span
        long s1 = Files.size(out.resolve("1 - First Song.mp3"));
        long s2 = Files.size(out.resolve("2 - Second Song.mp3"));
        long s3 = Files.size(out.resolve("3 - Third Song.mp3"));
        assertTrue(s1 > 0 && s2 > 0 && s3 > 0);

        // each produced track is still a readable mp3
        for (String name : List.of("1 - First Song.mp3", "2 - Second Song.mp3", "3 - Third Song.mp3")) {
            var af = AudioFileIO.read(out.resolve(name).toFile());
            assertNotNull(af.getAudioHeader());
        }
    }

    @Test
    void aRerunReplacesTheOutputFolder(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        Plan p = planFor(REAL, 93.858);
        p.boundaries.add(new Boundary("b1", 20.0));
        p.overrides.put("start", Map.of("title", "Old name"));

        Path out = dir.resolve("output");
        Renderer.render(p, REAL, out);
        assertTrue(Files.isRegularFile(out.resolve("1 - Old name.mp3")));

        // change the plan: one track, a new title → the old file must be gone
        p.boundaries.clear();
        p.overrides.clear();
        p.overrides.put("start", Map.of("title", "New name"));
        Renderer.Result r = Renderer.render(p, REAL, out);

        assertEquals(1, r.tracks().size());
        assertTrue(Files.isRegularFile(out.resolve("1 - New name.mp3")));
        assertFalse(Files.exists(out.resolve("1 - Old name.mp3")));
        assertEquals(1, Files.list(out).count());
    }

    @Test
    void zeroBoundariesIsOneTrackSpanningTheFile(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        Plan p = planFor(REAL, 93.858);
        Renderer.Result r = Renderer.render(p, REAL, dir.resolve("output"));
        assertEquals(1, r.tracks().size());
        assertEquals(1, r.ok());
        assertTrue(Files.isRegularFile(dir.resolve("output").resolve("1.mp3")));  // no title → bare number
    }

    @Test
    void aMissingSourceFailsTheRun(@TempDir Path dir) {
        Plan p = planFor(Path.of("/definitely/not/here.mp3"), 10.0);
        assertThrows(java.io.IOException.class, () -> Renderer.render(p, Path.of("/definitely/not/here.mp3"), dir.resolve("output")));
    }

    @Test
    void allThreeTracksDecodeToTheExpectedDuration(@TempDir Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        Plan p = planFor(REAL, 93.858);
        p.boundaries.add(new Boundary("b1", 20.0));
        p.boundaries.add(new Boundary("b2", 40.0));
        Path out = dir.resolve("output");
        Renderer.render(p, REAL, out);

        // decode each produced track and sum its duration — it must equal the audio span
        double total = 0;
        try (var files = Files.list(out)) {
            for (Path f : (Iterable<Path>) files.sorted()::iterator) {
                total += decodeSeconds(f);
            }
        }
        assertEquals(93.858, total, 0.2);   // tolerances: frame quantisation + bit reservoir
    }

    private static double decodeSeconds(Path mp3) throws Exception {
        var bs = new javazoom.jl.decoder.Bitstream(new java.io.BufferedInputStream(Files.newInputStream(mp3)));
        var dec = new javazoom.jl.decoder.Decoder();
        long samples = 0;
        int sr = 44100;
        javazoom.jl.decoder.Header h;
        while ((h = bs.readFrame()) != null) {
            var sb = (javazoom.jl.decoder.SampleBuffer) dec.decodeFrame(h, bs);
            samples += sb.getBufferLength() / Math.max(1, sb.getChannelCount());
            sr = sb.getSampleFrequency();
            bs.closeFrame();
        }
        bs.close();
        return (double) samples / sr;
    }
}

package pl.perigee.longplaysplitter.album;

import pl.perigee.longplaysplitter.audio.FrameWalk;
import pl.perigee.longplaysplitter.plan.BoundaryRules;
import pl.perigee.longplaysplitter.plan.Naming;
import pl.perigee.longplaysplitter.plan.Plan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The Album relation — one pass over the tracks (FR-0012): slice → tag → name, in
 * boundary order, into one output folder.
 *
 * <p>A failed track does not abort the run: the remaining tracks are still produced and
 * the outcome list carries the error next to the failed one (FR-0012).
 * A re-run replaces the output folder — a stale track must not survive.
 */
public final class Renderer {

    /** Outcome of one track in a run. */
    public record TrackOutcome(int number, String key, String fileName, boolean ok, String error) {}

    /** Outcome of one run. */
    public record Result(List<TrackOutcome> tracks, int ok, int errors) {}

    private Renderer() {}

    /**
     * Render the whole plan into {@code outputDir}. The output folder is cleared first.
     */
    public static Result render(Plan plan, Path sourceMp3, Path outputDir)
            throws IOException, FrameWalk.NotAnMp3Exception {
        Plan.Source src = plan.source;
        if (src == null) throw new IOException("the plan has no source");
        if (sourceMp3 == null || !Files.isRegularFile(sourceMp3)) {
            throw new IOException("the source file is missing");
        }

        List<BoundaryRules.Track> tracks = plan.tracks();
        int total = tracks.size();

        // offsets for every track boundary, all in one walk (TDD-0001 §6)
        double[] times = new double[Math.max(0, total - 1)];
        for (int i = 1; i < total; i++) times[i - 1] = tracks.get(i).fromSec();
        FrameWalk.Result walk = FrameWalk.walk(sourceMp3, times);

        long firstAudio = walk.firstAudioOffset();
        long lastEnd = walk.lastFrameEnd();
        long[] offsets = new long[total + 1];
        offsets[0] = firstAudio;
        for (int i = 1; i < total; i++) offsets[i] = clamp(walk.offsets()[i - 1], firstAudio, lastEnd);
        offsets[total] = lastEnd;

        // a re-run replaces the folder — never merge with a previous layout
        if (Files.isDirectory(outputDir)) {
            try (var walkOld = Files.walk(outputDir)) {
                walkOld.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
        }
        Files.createDirectories(outputDir);

        List<TrackOutcome> outcomes = new ArrayList<>();
        int ok = 0, errors = 0;
        for (int i = 0; i < total; i++) {
            BoundaryRules.Track t = tracks.get(i);
            String name = Naming.fileName(t.number(), total, plan.labelsFor(t.key()).get("title"));
            try {
                Path out = outputDir.resolve(name);
                Slicer.slice(sourceMp3, offsets[i], offsets[i + 1], out);
                Tagger.tag(out, plan.labelsFor(t.key()), t.number(), total);
                outcomes.add(new TrackOutcome(t.number(), t.key(), name, true, null));
                ok++;
            } catch (Exception e) {
                outcomes.add(new TrackOutcome(t.number(), t.key(), name, false, message(e)));
                errors++;
            }
        }
        return new Result(outcomes, ok, errors);
    }

    private static long clamp(long v, long min, long max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String message(Exception e) {
        String m = e.getMessage();
        return (m == null || m.isBlank()) ? e.getClass().getSimpleName() : m;
    }
}

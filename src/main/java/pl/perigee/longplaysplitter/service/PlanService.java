package pl.perigee.longplaysplitter.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;
import pl.perigee.longplaysplitter.audio.FrameWalk;
import pl.perigee.longplaysplitter.audio.Peaks;
import pl.perigee.longplaysplitter.plan.Boundary;
import pl.perigee.longplaysplitter.plan.BoundaryRules;
import pl.perigee.longplaysplitter.plan.Plan;
import pl.perigee.longplaysplitter.plan.PlanStore;
import pl.perigee.longplaysplitter.plan.PlansRoot;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Plan lifecycle — create from a local path or an upload, compute peaks, edit boundaries
 * and labels (FR-0001, FR-0002, FR-0004, FR-0007..0011).
 */
@ApplicationScoped
public class PlanService {

    private static final Logger LOG = Logger.getLogger(PlanService.class);

    @Inject
    PlansRoot root;

    @Inject
    PlanStore store;

    @Inject
    PeakJobs peakJobs;

    /** FR-0001 — create a plan from a local mp3 path. */
    public Plan createFromPath(String rawPath) throws SourceException {
        if (rawPath == null || rawPath.isBlank()) {
            throw new SourceException("SOURCE_MISSING", "path is required");
        }
        Path path = Path.of(rawPath).toAbsolutePath().normalize();
        if (!Files.exists(path)) throw new SourceException("SOURCE_NOT_FOUND", "no such file: " + path);
        if (!Files.isRegularFile(path)) throw new SourceException("SOURCE_UNREADABLE", "not a regular file: " + path);
        if (!Files.isReadable(path)) throw new SourceException("SOURCE_UNREADABLE", "not readable: " + path);
        String lower = path.getFileName().toString().toLowerCase();
        if (!lower.endsWith(".mp3")) throw new SourceException("SOURCE_UNREADABLE", "not an .mp3 file: " + path);

        Plan p = newPlan("local", path.toString());
        return probeAndSave(p, path);
    }

    /** FR-0002 — create a plan from an uploaded mp3 (streamed into the plan directory). */
    public Plan createFromUpload(InputStream body, long declaredBytes, long maxBytes) throws SourceException, IOException {
        if (declaredBytes > maxBytes) {
            throw new SourceException("SOURCE_TOO_LARGE", "upload exceeds " + maxBytes + " bytes");
        }
        String id = UUID.randomUUID().toString();
        Plan p = newPlan("upload", "source.mp3");
        p.id = id;

        Path dir = store.createDir(id);
        Path target = dir.resolve("source.mp3");
        long total = 0;
        try (InputStream in = body) {
            total = Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        if (total > maxBytes) {
            Files.deleteIfExists(target);
            store.delete(id);
            throw new SourceException("SOURCE_TOO_LARGE", "upload exceeds " + maxBytes + " bytes");
        }
        if (total == 0) {
            store.delete(id);
            throw new SourceException("SOURCE_UNREADABLE", "the upload was empty");
        }
        p.source.bytes = total;
        return probeAndSave(p, target);
    }

    private Plan newPlan(String kind, String path) {
        Plan p = new Plan();
        p.id = UUID.randomUUID().toString();
        p.source = new Plan.Source();
        p.source.kind = kind;
        p.source.path = path;
        return p;
    }

    /** Walk the source for its duration/format, save the plan, start the peaks job. */
    private Plan probeAndSave(Plan p, Path source) throws SourceException {
        try {
            FrameWalk.Result r = FrameWalk.walk(source, new double[0]);
            p.source.bytes = Files.size(source);
            p.source.durationSec = r.durationSec();
            if (r.firstFrame() != null) {
                p.source.sampleRate = r.firstFrame().sampleRate();
                p.source.channels = r.firstFrame().channels();
                p.source.bitrateKbps = r.firstFrame().bitrateKbps();
            }
            store.save(p);
        } catch (FrameWalk.NotAnMp3Exception e) {
            store.delete(p.id);
            throw new SourceException("SOURCE_UNREADABLE", "not a parsable mp3: " + e.getMessage());
        } catch (IOException e) {
            store.delete(p.id);
            throw new SourceException("SOURCE_UNREADABLE", "cannot read the source: " + e.getMessage());
        }
        peakJobs.start(p, sourcePath(p));
        return p;
    }

    /** The real path of a plan's source (the local path or the plan's own copy). */
    public Path sourcePath(Plan p) {
        if (p.source == null || p.source.path == null) return null;
        if ("upload".equals(p.source.kind)) return store.dir(p.id).resolve("source.mp3");
        return Path.of(p.source.path);
    }

    public Plan get(String id) throws SourceException {
        return store.load(id).orElseThrow(() -> new SourceException("PLAN_NOT_FOUND", "no plan with id '" + id + "'"));
    }

    public Plan save(Plan p) throws IOException {
        store.save(p);
        return p;
    }

    public boolean delete(String id) {
        peakJobs.cancel(id);
        return store.delete(id);
    }

    // ── boundaries ────────────────────────────────────────────────────

    /**
     * Every mutation goes through the store's per-plan lock (read–modify–write), so a
     * concurrent peaks job cannot be clobbered by an API call, or the reverse.
     */
    public Plan addBoundary(String planId, double timeSec) throws SourceException, IOException {
        return mutate(planId, p -> {
            try {
                BoundaryRules.validate(timeSec, p.source.durationSec, p.boundaries, null);
            } catch (BoundaryRules.InvalidTimeException e) {
                throw new Rejected("INVALID_TIME", e.getMessage());
            }
            p.boundaries.add(new Boundary(newBoundaryId(p), round(timeSec)));
            p.boundaries = BoundaryRules.sorted(p.boundaries);
        });
    }

    public Plan moveBoundary(String planId, String boundaryId, double timeSec) throws SourceException, IOException {
        return mutate(planId, p -> {
            Boundary b = p.boundaries.stream().filter(x -> x.id.equals(boundaryId)).findFirst()
                    .orElseThrow(() -> new Rejected("BOUNDARY_NOT_FOUND", "no boundary '" + boundaryId + "'"));
            try {
                BoundaryRules.validate(timeSec, p.source.durationSec, p.boundaries, boundaryId);
            } catch (BoundaryRules.InvalidTimeException e) {
                throw new Rejected("INVALID_TIME", e.getMessage());
            }
            b.timeSec = round(timeSec);
            p.boundaries = BoundaryRules.sorted(p.boundaries);
        });
    }

    public Plan deleteBoundary(String planId, String boundaryId) throws SourceException, IOException {
        return mutate(planId, p -> {
            boolean removed = p.boundaries.removeIf(x -> x.id.equals(boundaryId));
            if (!removed) throw new Rejected("BOUNDARY_NOT_FOUND", "no boundary '" + boundaryId + "'");
            // deleting a boundary drops the labels of the track that started on it (FR-0007)
            p.overrides.remove(boundaryId);
        });
    }

    /** A mutation the rules refused — carries a stable error code (mapped by the resource). */
    private static class Rejected extends RuntimeException {
        final String code;
        Rejected(String code, String message) { super(message); this.code = code; }
    }

    /** Locked read–modify–write through the store; a rule refusal becomes a SourceException. */
    private Plan mutate(String planId, java.util.function.Consumer<Plan> m) throws SourceException, IOException {
        try {
            return store.update(planId, m)
                    .orElseThrow(() -> new SourceException("PLAN_NOT_FOUND", "no plan with id '" + planId + "'"));
        } catch (Rejected r) {
            throw new SourceException(r.code, r.getMessage());
        }
    }

    private String newBoundaryId(Plan p) {
        int n = p.boundaries.size() + 1;
        while (true) {
            String id = "b" + n++;
            boolean taken = p.boundaries.stream().anyMatch(b -> b.id.equals(id));
            if (!taken) return id;
        }
    }

    private static double round(double t) {
        return Math.round(t * 1000.0) / 1000.0;
    }

    // ── labels ────────────────────────────────────────────────────────

    public Plan replaceDefaults(String planId, java.util.Map<String, String> defaults) throws SourceException, IOException {
        return mutate(planId, p ->
                p.defaults = new java.util.LinkedHashMap<>(defaults == null ? java.util.Map.of() : defaults));
    }

    public Plan replaceOverrides(String planId, String trackKey, java.util.Map<String, String> overrides)
            throws SourceException, IOException {
        return mutate(planId, p -> {
            if (overrides == null || overrides.isEmpty()) {
                p.overrides.remove(trackKey);
            } else {
                p.overrides.put(trackKey, new java.util.LinkedHashMap<>(overrides));
            }
        });
    }

    /** A source problem — carries a stable error code for the response envelope. */
    public static class SourceException extends Exception {
        public final String code;

        public SourceException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}

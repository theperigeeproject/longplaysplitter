package pl.perigee.longplaysplitter.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Plan persistence — one directory per plan under the work root (ADR-0021, FR-0011).
 *
 * <p>{@code plan.json} is written atomically (temp file in the same directory, then
 * ATOMIC_MOVE), so a crashed write never leaves a half document. Discovery is a
 * directory listing of the plans root — no index, no DB row (FR-0011 Discovery).
 */
@ApplicationScoped
public class PlanStore {

    private static final Logger LOG = Logger.getLogger(PlanStore.class);
    private static final String PLAN_FILE = "plan.json";

    @Inject
    PlansRoot root;

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** Create the directory for a plan. Returns the plan directory. */
    public Path createDir(String planId) throws IOException {
        Path dir = root.planDir(planId);
        Files.createDirectories(dir);
        return dir;
    }

    /**
     * Write the plan document atomically.
     *
     * <p>The temp file has a <b>unique</b> name and the write is serialized per plan:
     * the peaks job and the API both save the same document, and a shared
     * {@code plan.json.tmp} meant one thread moved it away while the other was still
     * writing — the save then threw and a render answered 409 (found by the upload test).
     */
    public void save(Plan plan) throws IOException {
        Path dir = root.planDir(plan.id);
        Files.createDirectories(dir);
        synchronized (lockFor(plan.id)) {
            Path tmp = Files.createTempFile(dir, PLAN_FILE + ".", ".tmp");
            Path target = dir.resolve(PLAN_FILE);
            try {
                mapper.writeValue(tmp.toFile(), plan);
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    private final java.util.Map<String, Object> locks = new java.util.concurrent.ConcurrentHashMap<>();

    private Object lockFor(String planId) {
        return locks.computeIfAbsent(planId, k -> new Object());
    }

    /**
     * Read–modify–write one plan under the plan's lock: load the fresh document, let the
     * caller mutate it, save. Prefer this over load/save by hand whenever two writers can
     * touch the same plan (the API and the peaks job) — otherwise one overwrites the
     * other's field (lost update).
     *
     * @return the plan as saved, or empty when the plan is gone
     */
    public Optional<Plan> update(String planId, java.util.function.Consumer<Plan> mutator) throws IOException {
        synchronized (lockFor(planId)) {
            Optional<Plan> cur = load(planId);
            if (cur.isEmpty()) return Optional.empty();
            Plan p = cur.get();
            mutator.accept(p);
            save(p);
            return Optional.of(p);
        }
    }

    /** Read one plan. Empty when the directory or the document is absent or unreadable. */
    public Optional<Plan> load(String planId) {
        if (planId == null || planId.isBlank()) return Optional.empty();
        Path dir;
        try {
            dir = root.planDir(planId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        Path file = dir.resolve(PLAN_FILE);
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            Plan p = mapper.readValue(file.toFile(), Plan.class);
            if (p.version != Plan.VERSION) {
                LOG.errorf("plan %s has version %d, this build reads %d", planId, p.version, Plan.VERSION);
                return Optional.empty();
            }
            if (p.id == null) p.id = planId;
            return Optional.of(p);
        } catch (IOException e) {
            LOG.warnf(e, "cannot read plan %s", planId);
            return Optional.empty();
        }
    }

    /** All plans: a directory listing of the plans root, skipping unreadable directories. */
    public List<Plan> list() {
        List<Plan> out = new ArrayList<>();
        Path dir = root.plansDir();
        if (!Files.isDirectory(dir)) return out;
        try (var stream = Files.list(dir)) {
            stream.filter(Files::isDirectory).forEach(p -> {
                String id = p.getFileName().toString();
                load(id).ifPresent(out::add);
            });
        } catch (IOException e) {
            LOG.warnf(e, "cannot list plans");
        }
        out.sort((a, b) -> a.id.compareTo(b.id));
        return out;
    }

    /** Delete a plan directory outright (FR-0011: the directory IS the plan). */
    public boolean delete(String planId) {
        Path dir;
        try {
            dir = root.planDir(planId);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!Files.exists(dir)) return false;
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException e) { LOG.warnf(e, "cannot delete %s", p); }
            });
            return true;
        } catch (IOException e) {
            LOG.warnf(e, "cannot delete plan %s", planId);
            return false;
        }
    }

    /** The plan directory. */
    public Path dir(String planId) {
        return root.planDir(planId);
    }

    /** The plan's output folder. */
    public Path outputDir(String planId) {
        return dir(planId).resolve("output");
    }

    /** The plan's peaks cache file. */
    public Path peaksFile(String planId) {
        return dir(planId).resolve("peaks.bin");
    }

    /** The uploaded source copy (only present for an uploaded source). */
    public Path uploadFile(String planId) {
        return dir(planId).resolve("source.mp3");
    }
}

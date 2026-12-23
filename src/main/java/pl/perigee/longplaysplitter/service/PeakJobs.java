package pl.perigee.longplaysplitter.service;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;
import pl.perigee.longplaysplitter.audio.Peaks;
import pl.perigee.longplaysplitter.plan.Plan;
import pl.perigee.longplaysplitter.plan.PlanStore;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Peaks computed in the background after intake (FR-0004).
 *
 * <p>One job per plan; a plan resumed from disk with {@code peaks.state != done} is
 * restarted on demand. The result lands in {@code peaks.bin} and the plan's state is
 * flipped to {@code done}.
 */
@ApplicationScoped
public class PeakJobs {

    private static final Logger LOG = Logger.getLogger(PeakJobs.class);

    @Inject
    PlanStore store;

    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "longplay-peaks");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, Future<?>> running = new ConcurrentHashMap<>();

    /** Start (or restart) the peaks job for a plan. */
    public void start(Plan plan, Path source) {
        if (plan == null || source == null) return;
        if ("done".equals(plan.peaks.state) && Peaks.read(store.peaksFile(plan.id)) != null) return;
        if (running.containsKey(plan.id)) return;

        plan.peaks.state = "running";
        try { store.save(plan); } catch (Exception e) { LOG.warnf(e, "cannot save plan %s", plan.id); }

        running.put(plan.id, pool.submit(() -> {
            try {
                byte[] peaks = Peaks.compute(source);
                // the plan may have been deleted while we were decoding — then there is
                // nothing to write to and nothing to report
                if (!java.nio.file.Files.isDirectory(store.dir(plan.id))) return;
                Peaks.write(store.peaksFile(plan.id), peaks);
                // read–modify–write under the plan lock: never clobber a boundary the user
                // added while we were decoding (lost update)
                store.update(plan.id, fresh -> {
                    fresh.peaks.state = "done";
                    fresh.peaks.windows = peaks.length;
                });
            } catch (Exception e) {
                if (!java.nio.file.Files.isDirectory(store.dir(plan.id))) return;  // deleted mid-run
                LOG.warnf(e, "peaks failed for plan %s", plan.id);
                try {
                    store.update(plan.id, fresh -> fresh.peaks.state = "error");
                } catch (Exception ignored) {}
            } finally {
                running.remove(plan.id);
            }
        }));
    }

    /** Forget a running job when the plan is deleted. */
    public void cancel(String planId) {
        Future<?> f = running.remove(planId);
        if (f != null) f.cancel(true);
    }

    public boolean isRunning(String planId) {
        return running.containsKey(planId);
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}

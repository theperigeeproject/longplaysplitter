package pl.perigee.longplaysplitter.plan;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The work root — fail-fast, created on boot (ADR-0021, NFR-0002).
 *
 * <p>Every path the app writes resolves against this root and is verified to stay
 * inside it. Nothing outside it is ever written.
 */
@ApplicationScoped
public class PlansRoot {

    private static final Logger LOG = Logger.getLogger(PlansRoot.class);

    @ConfigProperty(name = "longplaysplitter.work.root")
    String workRoot;

    private Path root;
    private Path plansDir;

    @PostConstruct
    void init() {
        try {
            root = Path.of(workRoot).toAbsolutePath().normalize();
            Files.createDirectories(root);
            if (!Files.isDirectory(root) || !Files.isWritable(root)) {
                throw new IllegalStateException("longplaysplitter.work.root is not a writable directory: " + root);
            }
            plansDir = root.resolve("plans");
            Files.createDirectories(plansDir);
            LOG.infof("longplaysplitter work root: %s", root);
        } catch (IOException e) {
            throw new IllegalStateException("cannot create longplaysplitter.work.root: " + workRoot, e);
        }
    }

    /** The root itself (resolved, normalized). */
    public Path root() {
        return root;
    }

    /** The directory holding one directory per plan. */
    public Path plansDir() {
        return plansDir;
    }

    /** The directory of one plan; verified to stay inside the plans root. */
    public Path planDir(String planId) {
        Path p = plansDir.resolve(planId).normalize();
        if (!p.startsWith(plansDir)) {
            throw new IllegalArgumentException("plan id escapes the work root: " + planId);
        }
        return p;
    }
}

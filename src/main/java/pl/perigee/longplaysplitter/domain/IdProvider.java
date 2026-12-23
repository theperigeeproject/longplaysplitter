package pl.perigee.longplaysplitter.domain;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ID provider for domain entities.
 *
 * <p>Two modes, toggled by {@code quarkustemplate.ids.llm-friendly}:</p>
 * <ul>
 *   <li><b>false (default)</b> — plain {@link UUID} strings (36 chars).</li>
 *   <li><b>true</b> — compact, sequential, hex-8 IDs (e.g. {@code 00000001}),
 *       which are easier for LLMs to read, write, and reference in a context
 *       window.</li>
 * </ul>
 *
 * <p>User and ApiKey always stay on UUID regardless of this flag. In hex-8 mode
 * the provider scans the managed tables on startup for the highest existing ID so
 * it never re-issues one after a restart; if a non-hex-8 ID is found it falls back
 * to UUID.</p>
 */
@ApplicationScoped
public class IdProvider {

    private static final Logger LOG = Logger.getLogger(IdProvider.class);
    private static final long MAX_HEX = 0xFFFFFFFFL;

    private final AtomicLong counter = new AtomicLong(0);
    private volatile boolean initialized = false;
    private volatile boolean uuidFallback = false;

    @Inject
    EntityManager em;

    @ConfigProperty(name = "quarkustemplate.ids.llm-friendly", defaultValue = "false")
    boolean llmFriendlyIds;

    /** Returns the next ID (UUID, or hex-8 when LLM-friendly IDs are enabled). */
    public String nextId() {
        if (!llmFriendlyIds) {
            return UUID.randomUUID().toString();
        }
        if (!initialized) {
            throw new IllegalStateException("IdProvider not yet initialized");
        }
        if (uuidFallback) {
            return UUID.randomUUID().toString();
        }
        long val = counter.incrementAndGet();
        if (val > MAX_HEX) {
            LOG.warn("IdProvider counter overflow, switching to UUID fallback");
            uuidFallback = true;
            return UUID.randomUUID().toString();
        }
        return String.format("%08X", val);
    }

    public boolean isUuidFallback() {
        return uuidFallback;
    }

    public boolean isLlmFriendly() {
        return llmFriendlyIds;
    }

    @Transactional
    void onStart(@Observes StartupEvent ev) {
        if (!llmFriendlyIds) {
            LOG.info("LLM-friendly (hex-8) IDs disabled; domain entities use UUIDs.");
            initialized = true;
            return;
        }

        LOG.info("Initializing IdProvider — scanning existing IDs…");
        counter.set(0);

        // Tables managed by IdProvider. Add new domain tables here as you grow.
        String[] tables = {"notes"};
        long maxFound = 0;

        for (String table : tables) {
            try {
                @SuppressWarnings("unchecked")
                List<String> results = em.createNativeQuery(
                        "SELECT id FROM " + table + " ORDER BY id DESC LIMIT 1"
                ).getResultList();

                if (results.isEmpty()) {
                    continue;
                }

                String id = results.get(0);
                if (!isHex8(id)) {
                    LOG.infof("Found non-hex-8 ID '%s' in table '%s', switching to UUID mode.", id, table);
                    uuidFallback = true;
                    initialized = true;
                    return;
                }

                long val = Long.parseLong(id, 16);
                if (val > maxFound) {
                    maxFound = val;
                }
            } catch (Exception e) {
                LOG.warnf(e, "Error scanning table '%s'", table);
            }
        }

        counter.set(maxFound);
        initialized = true;
        LOG.infof("IdProvider ready. Last seen ID = %08X, next will be %08X", maxFound, maxFound + 1);
    }

    private static boolean isHex8(String s) {
        return s != null && s.length() == 8 && s.matches("[0-9A-Fa-f]{8}");
    }
}

package pl.perigee.longplaysplitter.config;

import io.quarkus.runtime.Startup;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Refuses to boot while the master key or pepper is still the insecure default.
 */
@Startup
@ApplicationScoped
public class MasterKeyGuard {

    private static final Logger LOG = Logger.getLogger(MasterKeyGuard.class);

    @ConfigProperty(name = "longplaysplitter.auth.token")
    String masterKey;

    @ConfigProperty(name = "longplaysplitter.api-key.pepper")
    String pepper;

    @PostConstruct
    void check() {
        boolean fatal = false;

        if ("change-me".equals(masterKey)) {
            LOG.error("Master key is still 'change-me'. Set longplay.auth.token in application.properties.");
            fatal = true;
        }

        if ("change-me".equals(pepper)) {
            LOG.error("Pepper is still 'change-me'. Set longplay.api-key.pepper in application.properties.");
            fatal = true;
        }

        if (fatal) {
            throw new IllegalStateException(
                    "Default credentials detected. Change longplay.auth.token and longplay.api-key.pepper."
            );
        }
    }
}

package pl.perigee.longplaysplitter.config;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Single source of truth for how the application identifies itself.
 *
 * <p>Two names, deliberately:
 * <ul>
 *   <li>{@code quarkus.application.name} — the machine identifier. Used by Quarkus
 *       itself: OpenTelemetry {@code service.name}, the startup banner, logs, and the
 *       {@code build} section of {@code /q/info}. Keep it lowercase-hyphenated.</li>
 *   <li>{@code longplaysplitter.pretty.name} — the human-facing brand shown in the UI
 *       (sidebar, login pages, page titles). Free-form.</li>
 * </ul>
 *
 * <p>The pretty name lives inside the {@code longplaysplitter.*} namespace, so it is
 * renamed together with the rest when this skeleton is copied into a new project.
 *
 * <p>The version comes from {@code quarkus.application.version}, which Quarkus
 * defaults to the project version at build time.
 */
@ApplicationScoped
public class AppIdentity {

    @ConfigProperty(name = "longplaysplitter.pretty.name", defaultValue = "Long Play Splitter")
    String prettyName;

    @ConfigProperty(name = "quarkus.application.name", defaultValue = "long-play-splitter")
    String name;

    @ConfigProperty(name = "quarkus.application.version", defaultValue = "dev")
    String version;

    /** Human-facing brand name for the UI. */
    public String getPrettyName() {
        return prettyName;
    }

    /** Machine-facing application name (OTel, banner, logs, /q/info). */
    public String getName() {
        return name;
    }

    /** Build version, e.g. {@code 1.0.0}. */
    public String getVersion() {
        return version;
    }
}

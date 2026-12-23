package pl.perigee.longplaysplitter.plan;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The plan document — {@code plan.json} (TDD-0004, ADR-0021, FR-0011).
 *
 * <p>Everything the system knows about one album: the source descriptor, the peaks
 * state, the boundaries, the label values, and the last run's outcome. Everything else
 * (the track list, track numbers, file names, byte offsets) is derived, never stored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Plan {

    /** Current document shape (ADR-0021's version field). */
    public static final int VERSION = 1;

    public static class Source {
        /** "local" or "upload". */
        public String kind;
        /** Absolute path for a local source; "source.mp3" under the plan dir for an upload. */
        public String path;
        public long bytes;
        public double durationSec;
        public int sampleRate;
        public int channels;
        public int bitrateKbps;
    }

    public static class PeaksState {
        /** "absent" | "running" | "done" | "error". */
        public String state = "absent";
        public int windows;
    }

    public static class LastRun {
        public String at;
        public int tracks;
        public int ok;
        public int errors;
    }

    public int version = VERSION;
    public String id;
    public Source source;
    public PeaksState peaks = new PeaksState();
    public List<Boundary> boundaries = new ArrayList<>();
    public Map<String, String> defaults = new LinkedHashMap<>();
    /** Keyed by track key: "start" or a boundary id (ADR-0022). */
    public Map<String, Map<String, String>> overrides = new LinkedHashMap<>();
    public LastRun lastRun;

    /** The derived track list — never stored, always computed (TDD-0004). */
    public List<BoundaryRules.Track> tracks() {
        double d = source == null ? 0 : source.durationSec;
        return BoundaryRules.derive(boundaries, d);
    }

    /** Resolved labels for a track key. */
    public Map<String, String> labelsFor(String trackKey) {
        return Labels.resolveAll(defaults, overrides.get(trackKey));
    }
}

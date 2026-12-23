package pl.perigee.longplaysplitter.plan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Boundary invariants and the boundary → track derivation (FR-0008, FR-0010, ADR-0022).
 *
 * <p>Pure: no I/O, no framework. This is the single derivation every view reads.
 */
public final class BoundaryRules {

    /** Minimum track length — a boundary closer than this to a neighbour is refused. */
    public static final double MIN_TRACK_SEC = 0.5;

    /** One derived track: the key that identifies it, its span, its place in the album. */
    public record Track(String key, double fromSec, double toSec, int number) {
        public double durationSec() { return toSec - fromSec; }
    }

    public static final class InvalidTimeException extends Exception {
        public InvalidTimeException(String message) { super(message); }
    }

    private BoundaryRules() {}

    /** Sorts by time and returns a new list — the stored document is always in this order. */
    public static List<Boundary> sorted(List<Boundary> in) {
        List<Boundary> out = in == null ? new ArrayList<>() : new ArrayList<>(in);
        out.sort(Comparator.comparingDouble(b -> b.timeSec));
        return out;
    }

    /** Validates a boundary time against the duration and the other boundaries (excluding itself). */
    public static void validate(double timeSec, double durationSec, List<Boundary> others, String ignoreId)
            throws InvalidTimeException {
        if (!Double.isFinite(timeSec)) throw new InvalidTimeException("time must be a finite number");
        if (durationSec <= 0) throw new InvalidTimeException("the source has no duration");
        if (timeSec <= 0 || timeSec >= durationSec) {
            throw new InvalidTimeException("time must be inside (0, " + durationSec + ")");
        }
        if (others != null) {
            for (Boundary b : others) {
                if (ignoreId != null && ignoreId.equals(b.id)) continue;
                double gap = Math.abs(b.timeSec - timeSec);
                if (gap < MIN_TRACK_SEC) {
                    throw new InvalidTimeException("a boundary is already within " + MIN_TRACK_SEC + " s");
                }
            }
        }
    }

    /**
     * Derive the tracks from the boundary list. Zero boundaries → one track spanning the
     * whole file. Track 1's key is {@code "start"}.
     */
    public static List<Track> derive(List<Boundary> boundaries, double durationSec) {
        List<Boundary> bs = sorted(boundaries);
        List<Track> tracks = new ArrayList<>();
        double from = 0.0;
        String key = "start";
        int n = 1;
        for (Boundary b : bs) {
            tracks.add(new Track(key, from, b.timeSec, n++));
            from = b.timeSec;
            key = b.id;
        }
        tracks.add(new Track(key, from, durationSec, n));
        return tracks;
    }

    /** The number of tracks a boundary count implies (FR-0008 invariant 4). */
    public static int trackCount(int boundaryCount) {
        return boundaryCount + 1;
    }
}

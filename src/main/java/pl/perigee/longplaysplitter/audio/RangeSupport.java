package pl.perigee.longplaysplitter.audio;

/**
 * HTTP Range parsing for the audio endpoint (FR-0006 — a seek must not re-download).
 *
 * <p>Single range only: {@code bytes=start-end}, {@code bytes=start-}, {@code bytes=-suffix}.
 * Anything else is ignored, and the whole file is served (RFC 7233 allows that).
 */
public final class RangeSupport {

    /** Resolved byte range, inclusive on both ends. */
    public record Span(long from, long to) {
        public long length() { return to - from + 1; }
    }

    private RangeSupport() {}

    /**
     * Resolve an {@code Range} header against a file of {@code total} bytes.
     * Returns null when the header is absent, unsupported or unsatisfiable — the caller
     * then serves the whole file with 200.
     */
    public static Span parse(String header, long total) {
        if (header == null || total <= 0) return null;
        String h = header.trim();
        if (!h.startsWith("bytes=")) return null;
        String spec = h.substring(6).trim();
        if (spec.contains(",")) return null;             // multi-range: not supported
        int dash = spec.indexOf('-');
        if (dash < 0) return null;

        String a = spec.substring(0, dash).trim();
        String b = spec.substring(dash + 1).trim();
        try {
            long from, to;
            if (a.isEmpty()) {
                if (b.isEmpty()) return null;
                long suffix = Long.parseLong(b);          // bytes=-N → last N bytes
                if (suffix <= 0) return null;
                from = Math.max(0, total - suffix);
                to = total - 1;
            } else {
                from = Long.parseLong(a);
                to = b.isEmpty() ? total - 1 : Long.parseLong(b);
            }
            if (from < 0 || from >= total) return null;
            if (to >= total) to = total - 1;
            if (to < from) return null;
            return new Span(from, to);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

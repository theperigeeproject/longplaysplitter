package pl.perigee.longplaysplitter.plan;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Label resolution — the one pure function behind FR-0009 and FR-0010.
 *
 * <p>For every field: the track's override if present, else the album default.
 * Absent means inherit; an empty string means "no value" (the field is not written).
 */
public final class Labels {

    /** The tag fields, in the order the UI shows them. */
    public static final String[] FIELDS = {
            "artist", "album", "albumArtist", "year", "genre", "title", "comment"
    };

    /** The fields that belong to the album as a whole (no per-track override in v1). */
    public static final String[] DEFAULT_FIELDS = {
            "artist", "album", "albumArtist", "year", "genre", "comment"
    };

    private Labels() {}

    /** Resolved value of one field for one track: override if present, else default. */
    public static String resolve(String field, Map<String, String> defaults, Map<String, String> overrides) {
        if (overrides != null && overrides.containsKey(field)) {
            String v = overrides.get(field);
            return v == null ? "" : v;
        }
        if (defaults != null && defaults.containsKey(field)) {
            String v = defaults.get(field);
            return v == null ? "" : v;
        }
        return "";
    }

    /** All fields resolved for one track. Unset fields come back as "". */
    public static Map<String, String> resolveAll(Map<String, String> defaults, Map<String, String> overrides) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String f : FIELDS) out.put(f, resolve(f, defaults, overrides));
        return out;
    }
}

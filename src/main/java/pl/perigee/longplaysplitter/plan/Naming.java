package pl.perigee.longplaysplitter.plan;

/**
 * Output naming (FR-0015, TDD-0005) — pure string work, no I/O.
 */
public final class Naming {

    private static final int MAX_TITLE = 120;

    private Naming() {}

    /** Digits in a non-negative integer (0 → 1). */
    public static int digits(int count) {
        int d = 1;
        int n = Math.abs(count);
        while (n >= 10) { n /= 10; d++; }
        return d;
    }

    /** FR-0015 sanitize: illegal chars → '_', collapse spaces, trim, truncate, re-trim. */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                sb.append('_');
            } else if (c == '\t' || c == '\n' || c == '\r') {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String s = sb.toString().replaceAll("\\s+", " ");
        s = trimEdges(s);
        if (s.length() > MAX_TITLE) s = s.substring(0, MAX_TITLE);
        s = trimEdges(s);
        if (s.equals(".") || s.equals("..")) return "";
        return s;
    }

    private static String trimEdges(String s) {
        int a = 0, b = s.length();
        while (a < b && (Character.isWhitespace(s.charAt(a)) || s.charAt(a) == '.')) a++;
        while (b > a && (Character.isWhitespace(s.charAt(b - 1)) || s.charAt(b - 1) == '.')) b--;
        return s.substring(a, b);
    }

    /** The file name of one track: {@code NN - Title.mp3}, or {@code NN.mp3} with no title. */
    public static String fileName(int trackNumber, int trackCount, String title) {
        int width = digits(trackCount);
        String num = String.format("%0" + width + "d", trackNumber);
        String slug = sanitize(title);
        return slug.isEmpty() ? num + ".mp3" : num + " - " + slug + ".mp3";
    }

    /** The zip download name: the album name sanitized, or {@code album.zip}. */
    public static String zipName(String album) {
        String slug = sanitize(album);
        return slug.isEmpty() ? "album.zip" : slug + ".zip";
    }
}

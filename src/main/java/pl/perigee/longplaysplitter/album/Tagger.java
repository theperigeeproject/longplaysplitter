package pl.perigee.longplaysplitter.album;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;

import java.nio.file.Path;
import java.util.Map;

/**
 * Tagging — one produced mp3 carries its ID3v2 tags (FR-0014, TDD-0003).
 *
 * <p>A field with an empty resolved value is <b>not written at all</b> (FR-0014).
 * Track number is always present, as {@code n/total}.
 */
public final class Tagger {

    private Tagger() {}

    /** Write the resolved labels plus track number into the file. */
    public static void tag(Path file, Map<String, String> labels, int trackNumber, int trackTotal) throws Exception {
        AudioFile af = AudioFileIO.read(file.toFile());
        Tag tag = af.getTagOrCreateAndSetDefault();

        set(tag, FieldKey.ARTIST, labels.get("artist"));
        set(tag, FieldKey.ALBUM, labels.get("album"));
        set(tag, FieldKey.ALBUM_ARTIST, labels.get("albumArtist"));
        set(tag, FieldKey.TITLE, labels.get("title"));
        set(tag, FieldKey.YEAR, yearOf(labels.get("year")));
        set(tag, FieldKey.GENRE, labels.get("genre"));
        set(tag, FieldKey.COMMENT, labels.get("comment"));

        // track number is derived from the boundary order — always present
        tag.setField(FieldKey.TRACK, String.valueOf(trackNumber));
        tag.setField(FieldKey.TRACK_TOTAL, String.valueOf(trackTotal));

        af.commit();
    }

    private static void set(Tag tag, FieldKey key, String value) throws Exception {
        if (value == null || value.isBlank()) return;   // unset → not written (FR-0014)
        tag.setField(key, value);
    }

    /** ID3v2.3 TYER takes a 4-digit year — take the first 4 digits of whatever was typed. */
    private static String yearOf(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() >= 4) return digits.substring(0, 4);
        return digits.isEmpty() ? null : digits;
    }
}

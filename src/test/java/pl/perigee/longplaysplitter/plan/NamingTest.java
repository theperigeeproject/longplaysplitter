package pl.perigee.longplaysplitter.plan;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** FR-0015 — output naming (TDD-0005). */
class NamingTest {

    @Test
    void numberIsPaddedToTheTrackCountsWidth() {
        assertEquals(1, Naming.digits(9));
        assertEquals(2, Naming.digits(10));
        assertEquals(3, Naming.digits(100));
        assertEquals(1, Naming.digits(1));
    }

    @Test
    void nineTracksAreNotPadded() {
        assertEquals("1 - First Song.mp3", Naming.fileName(1, 9, "First Song"));
        assertEquals("9 - Last.mp3", Naming.fileName(9, 9, "Last"));
    }

    @Test
    void tenTracksAreZeroPadded() {
        assertEquals("01 - First Song.mp3", Naming.fileName(1, 10, "First Song"));
        assertEquals("10 - Tenth.mp3", Naming.fileName(10, 10, "Tenth"));
    }

    @Test
    void aTrackWithNoTitleIsBareNumber() {
        assertEquals("3.mp3", Naming.fileName(3, 9, null));
        assertEquals("03.mp3", Naming.fileName(3, 10, ""));
        assertEquals("04.mp3", Naming.fileName(4, 10, "   ...  "));
    }

    @Test
    void illegalCharactersBecomeUnderscores() {
        assertEquals("4 - AC_DC.mp3", Naming.fileName(4, 9, "AC/DC"));
        assertEquals("1 - a_b_c_d.mp3", Naming.fileName(1, 9, "a\\b:c?d"));
        assertEquals("04 - AC_DC.mp3", Naming.fileName(4, 10, "AC/DC"));
    }

    @Test
    void whitespaceCollapsesAndEdgesAreTrimmed() {
        assertEquals("1 - Hello World.mp3", Naming.fileName(1, 9, "  Hello   World  "));
        assertEquals("1 - name.mp3", Naming.fileName(1, 9, "...name..."));
    }

    @Test
    void longTitleIsTruncatedAndNotLeftWithATrailingDot() {
        String longTitle = "x".repeat(200);
        String name = Naming.fileName(1, 9, longTitle);
        assertTrue(name.length() < 260);
        assertTrue(name.endsWith(".mp3"));
        String trimmed = "a".repeat(115) + ".".repeat(20);
        String n2 = Naming.fileName(1, 9, trimmed);
        assertFalse(n2.contains(".."));
    }

    @Test
    void zipNameIsTheAlbumOrAlbumDotZip() {
        assertEquals("Side A.zip", Naming.zipName("Side A"));
        assertEquals("album.zip", Naming.zipName(""));
        assertEquals("album.zip", Naming.zipName(null));
        assertEquals("AC_DC.zip", Naming.zipName("AC/DC"));
    }
}

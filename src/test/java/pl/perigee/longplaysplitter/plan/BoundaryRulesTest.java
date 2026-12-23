package pl.perigee.longplaysplitter.plan;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** FR-0008 invariants, FR-0010 label resolution, ADR-0022 track identity. */
class BoundaryRulesTest {

    @Test
    void zeroBoundariesIsOneTrackSpanningTheWholeFile() {
        var t = BoundaryRules.derive(List.of(), 123.455);
        assertEquals(1, t.size());
        assertEquals("start", t.get(0).key());
        assertEquals(0.0, t.get(0).fromSec());
        assertEquals(123.455, t.get(0).toSec());
        assertEquals(1, t.get(0).number());
    }

    @Test
    void boundariesCutTheTimelineAndTracksMeetExactly() {
        List<Boundary> bs = List.of(new Boundary("b3", 18.5), new Boundary("b7", 41.0));
        var t = BoundaryRules.derive(bs, 100.0);
        assertEquals(3, t.size());
        // keys: start, then the boundary that starts each later track
        assertEquals("start", t.get(0).key());
        assertEquals("b3", t.get(1).key());
        assertEquals("b7", t.get(2).key());
        // no gap, no overlap
        assertEquals(t.get(0).toSec(), t.get(1).fromSec(), 0.0);
        assertEquals(t.get(1).toSec(), t.get(2).fromSec(), 0.0);
        assertEquals(1, t.get(0).number());
        assertEquals(3, t.get(2).number());
    }

    @Test
    void trackCountIsBoundariesPlusOne() {
        assertEquals(1, BoundaryRules.trackCount(0));
        assertEquals(9, BoundaryRules.trackCount(8));
    }

    @Test
    void aBoundaryOutsideTheDurationIsRefused() {
        assertThrows(BoundaryRules.InvalidTimeException.class,
                () -> BoundaryRules.validate(0.0, 100.0, List.of(), null));
        assertThrows(BoundaryRules.InvalidTimeException.class,
                () -> BoundaryRules.validate(100.0, 100.0, List.of(), null));
        assertThrows(BoundaryRules.InvalidTimeException.class,
                () -> BoundaryRules.validate(-1.0, 100.0, List.of(), null));
        assertThrows(BoundaryRules.InvalidTimeException.class,
                () -> BoundaryRules.validate(Double.NaN, 100.0, List.of(), null));
    }

    @Test
    void twoBoundariesCloserThanTheMinimumAreRefused() {
        List<Boundary> others = List.of(new Boundary("b1", 10.0));
        assertThrows(BoundaryRules.InvalidTimeException.class,
                () -> BoundaryRules.validate(10.2, 100.0, others, null));
        assertDoesNotThrow(() -> BoundaryRules.validate(10.5, 100.0, others, null));
        // moving a boundary does not conflict with itself
        assertDoesNotThrow(() -> BoundaryRules.validate(10.2, 100.0, others, "b1"));
    }

    @Test
    void boundariesAreSortedByTime() {
        List<Boundary> bs = List.of(new Boundary("b2", 40.0), new Boundary("b1", 10.0));
        var sorted = BoundaryRules.sorted(bs);
        assertEquals("b1", sorted.get(0).id);
        assertEquals("b2", sorted.get(1).id);
    }

    @Test
    void labelsResolveOverrideThenDefaultThenEmpty() {
        Map<String, String> defaults = Map.of("artist", "Bardal", "album", "Side A");
        Map<String, String> overrides = Map.of("title", "First Song", "artist", "Guest");

        assertEquals("Guest", Labels.resolve("artist", defaults, overrides));
        assertEquals("First Song", Labels.resolve("title", defaults, overrides));
        assertEquals("Side A", Labels.resolve("album", defaults, overrides));
        assertEquals("", Labels.resolve("genre", defaults, overrides));
    }

    @Test
    void anEmptyOverrideIsNoValueNotAnInherit() {
        Map<String, String> defaults = Map.of("artist", "Bardal");
        Map<String, String> overrides = Map.of("artist", "");
        assertEquals("", Labels.resolve("artist", defaults, overrides));
    }

    @Test
    void aMissingOverrideKeyInherits() {
        Map<String, String> defaults = Map.of("artist", "Bardal");
        Map<String, String> overrides = Map.of("title", "Only a title");
        assertEquals("Bardal", Labels.resolve("artist", defaults, overrides));
    }
}

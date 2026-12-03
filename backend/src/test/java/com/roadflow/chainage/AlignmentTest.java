package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class AlignmentTest {

    /** At 14+600 the chainage jumps back to 14+450. */
    private final Alignment road = new Alignment(14600, 14450);

    @Test
    void positionsCountMetresOfRoad() {
        assertEquals(14449, road.position("14+449"));
        assertEquals(14500, road.position("14+500 BK"));
        assertEquals(14650, road.position("14+500 AH"));
        assertEquals(14751, road.position("14+601"));
        assertEquals(20150, road.position("20+000"));
        assertEquals(14650, road.position("  14+500ah "));
    }

    @Test
    void theJumpHasTwoNamesForOnePlace() {
        assertEquals(14600, road.position("14+600 BK"));
        assertEquals(14600, road.position("14+450 AH"));
        assertEquals("14+600 BK", road.end(14600));
        assertEquals("14+450 AH", road.start(14600));
    }

    @Test
    void everyPositionSurvivesBeingWrittenAndReadBack() {
        for (int at = 14300; at <= 14900; at++) {
            assertEquals(at, road.position(road.start(at)), road.start(at));
            assertEquals(at, road.position(road.end(at)), road.end(at));
        }
    }

    @Test
    void lengthsAcrossTheJumpAreRealLengths() {
        assertEquals(150, road.parse("14+500 BK", "14+500 AH").length());
        assertEquals(1150, road.parse("14+000", "15+000").length());
        assertEquals(150, road.parse("14+450 BK", "14+600 BK").length());
        assertEquals(150, road.parse("14+450 AH", "14+600 AH").length());
    }

    @Test
    void theSameLabelOnEachSideDoesNotOverlap() {
        Range before = road.parse("14+450 BK", "14+550 BK");
        Range after = road.parse("14+450 AH", "14+550 AH");
        assertEquals(false, before.overlaps(after));
        assertEquals(200, Ranges.coveredMetres(List.of(before, after)));
    }

    @Test
    void gapsAreNamedWithTheRightSide() {
        List<Range> approved = List.of(
                road.parse("14+000", "14+550 BK"), road.parse("14+500 AH", "15+000"));
        assertEquals(
                java.util.Optional.of("GSB not approved on 14+550 BK to 14+500 AH"),
                LayerRule.violation("GSB", road.parse("14+400", "14+700"), approved, road));
    }

    @Test
    void anAmbiguousLabelIsRefusedWithAChoice() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> road.position("14+500"));
        assertEquals("14+500 occurs twice because the chainage jumps from 14+600 back to "
                + "14+450. Write 14+500 BK (before the jump) or 14+500 AH (after it)",
                e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> road.position("14+450"));
        assertThrows(IllegalArgumentException.class, () -> road.position("14+600"));
    }

    @Test
    void aSideThatDoesNotExistIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> road.position("10+000 AH"));
        assertThrows(IllegalArgumentException.class, () -> road.position("16+000 BK"));
        assertEquals(10000, road.position("10+000 BK"));
    }

    @Test
    void withoutARealignmentNothingChanges() {
        assertEquals("14+500 to 14+700", Alignment.NONE.format(new Range(14500, 14700)));
        assertThrows(IllegalArgumentException.class,
                () -> Alignment.NONE.position("14+500 BK"));
    }

    @Test
    void refusesAJumpForwards() {
        assertThrows(IllegalArgumentException.class, () -> new Alignment(14450, 14600));
    }
}

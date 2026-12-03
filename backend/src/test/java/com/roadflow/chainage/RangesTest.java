package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RangesTest {

    private static Range r(int from, int to) {
        return new Range(from, to);
    }

    // --- overlaps ---

    @Test
    void touchingRangesDoNotOverlap() {
        assertFalse(r(10000, 10500).overlaps(r(10500, 10700)));
    }

    @Test
    void oneMetreOfSharedRoadIsAnOverlap() {
        assertTrue(r(10000, 10501).overlaps(r(10500, 10700)));
        assertTrue(r(10000, 11000).overlaps(r(10200, 10300)));
    }

    @Test
    void listsOnlyClashingRanges() {
        assertEquals(
                List.of(r(300, 600)),
                Ranges.overlapping(r(200, 400), List.of(r(0, 200), r(300, 600), r(400, 500))));
    }

    // --- merge and length ---

    @Test
    void mergesUnsortedOverlappingAndTouchingRanges() {
        assertEquals(
                List.of(r(0, 500), r(700, 900)),
                Ranges.merge(List.of(r(700, 900), r(200, 400), r(0, 250), r(400, 500))));
    }

    @Test
    void countsOverlapsOnce() {
        assertEquals(600, Ranges.coveredMetres(List.of(r(0, 400), r(200, 600), r(100, 300))));
        assertEquals(0, Ranges.coveredMetres(List.of()));
    }

    // --- gaps ---

    @Test
    void nothingCoveredMeansTheWholeTargetIsAGap() {
        assertEquals(List.of(r(100, 200)), Ranges.gaps(r(100, 200), List.of()));
    }

    @Test
    void touchingCoverLeavesNoGap() {
        assertEquals(List.of(), Ranges.gaps(r(0, 1000), List.of(r(500, 1000), r(0, 500))));
    }

    @Test
    void findsGapsAtStartMiddleAndEnd() {
        assertEquals(
                List.of(r(0, 100), r(300, 600), r(800, 1000)),
                Ranges.gaps(r(0, 1000), List.of(r(100, 300), r(600, 800))));
    }

    @Test
    void ignoresCoverOutsideTheTarget() {
        assertEquals(
                List.of(r(500, 600)),
                Ranges.gaps(r(500, 600), List.of(r(0, 500), r(600, 900))));
        assertEquals(List.of(), Ranges.gaps(r(500, 600), List.of(r(0, 900))));
    }
}

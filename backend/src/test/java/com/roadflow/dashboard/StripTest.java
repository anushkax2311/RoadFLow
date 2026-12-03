package com.roadflow.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.roadflow.chainage.Range;
import com.roadflow.dashboard.Strip.Segment;
import com.roadflow.dashboard.Strip.State;
import java.util.List;
import org.junit.jupiter.api.Test;

class StripTest {

    private static Range r(int from, int to) {
        return new Range(from, to);
    }

    private static Segment s(int from, int to, State state) {
        return new Segment(r(from, to), state);
    }

    @Test
    void anEmptyLayerIsOneNotStartedSegment() {
        assertEquals(List.of(s(0, 1000, State.NOT_STARTED)),
                Strip.build(1000, List.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void approvedBeatsInspectionWhichBeatsRejected() {
        assertEquals(
                List.of(
                        s(0, 100, State.REJECTED),
                        s(100, 300, State.UNDER_INSPECTION),
                        s(300, 600, State.APPROVED),
                        s(600, 1000, State.NOT_STARTED)),
                Strip.build(1000, List.of(r(300, 600)), List.of(), List.of(r(100, 400)),
                        List.of(r(0, 600))));
    }

    @Test
    void joinsNeighboursWithTheSameState() {
        assertEquals(
                List.of(s(0, 500, State.APPROVED), s(500, 700, State.NOT_STARTED),
                        s(700, 1000, State.APPROVED)),
                Strip.build(1000, List.of(r(0, 200), r(200, 500), r(700, 1000)), List.of(),
                        List.of(), List.of()));
    }
}

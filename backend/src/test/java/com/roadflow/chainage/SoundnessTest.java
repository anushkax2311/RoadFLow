package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class SoundnessTest {

    private static Range r(int from, int to) {
        return new Range(from, to);
    }

    @Test
    void aHoleLowDownRemovesTheSameRoadFromEveryLayerAbove() {
        List<List<Range>> sound = Soundness.of(List.of(
                List.of(r(0, 300), r(500, 1000)),   // bottom, with 300-500 revoked
                List.of(r(0, 1000)),
                List.of(r(200, 800))));

        assertEquals(List.of(r(0, 300), r(500, 1000)), sound.get(1));
        assertEquals(List.of(r(200, 300), r(500, 800)), sound.get(2));
    }

    @Test
    void nothingIsSoundAboveAnEmptyLayer() {
        List<List<Range>> sound = Soundness.of(
                List.of(List.of(r(0, 100)), List.<Range>of(), List.of(r(0, 100))));
        assertEquals(List.of(), sound.get(2));
    }

    @Test
    void sharedRoadCountsOverlapsOnce() {
        assertEquals(List.of(r(100, 400)), Ranges.common(
                List.of(r(0, 300), r(200, 400)), List.of(r(100, 500))));
    }
}

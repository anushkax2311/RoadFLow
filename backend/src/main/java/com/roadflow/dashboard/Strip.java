package com.roadflow.dashboard;

import com.roadflow.chainage.Range;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/** Cuts one layer into stretches and gives each the status to colour it with. */
public final class Strip {

    /** In order of priority: where several apply to the same road, the first wins. */
    public enum State {
        APPROVED,
        /** Approved, but a layer under it is no longer approved. */
        AT_RISK,
        UNDER_INSPECTION, REJECTED, NOT_STARTED
    }

    public record Segment(Range range, State state) {}

    private Strip() {}

    /** @return segments covering the whole package, with no gaps; neighbours differ in state */
    public static List<Segment> build(int length, Collection<Range> approved,
            Collection<Range> atRisk, Collection<Range> underInspection,
            Collection<Range> rejected) {
        TreeSet<Integer> cuts = new TreeSet<>(List.of(0, length));
        for (Collection<Range> group : List.of(approved, atRisk, underInspection, rejected)) {
            for (Range r : group) {
                cuts.add(Math.min(r.from(), length));
                cuts.add(Math.min(r.to(), length));
            }
        }
        List<Segment> out = new ArrayList<>();
        Integer from = cuts.first();
        for (Integer to : cuts.tailSet(from, false)) {
            Range piece = new Range(from, to);
            State state = covers(approved, piece) ? State.APPROVED
                    : covers(atRisk, piece) ? State.AT_RISK
                    : covers(underInspection, piece) ? State.UNDER_INSPECTION
                    : covers(rejected, piece) ? State.REJECTED
                    : State.NOT_STARTED;
            if (!out.isEmpty() && out.getLast().state() == state) {
                Segment last = out.removeLast();
                out.add(new Segment(new Range(last.range().from(), to), state));
            } else {
                out.add(new Segment(piece, state));
            }
            from = to;
        }
        return List.copyOf(out);
    }

    /** A piece never crosses a boundary, so overlapping means fully inside. */
    private static boolean covers(Collection<Range> ranges, Range piece) {
        return ranges.stream().anyMatch(piece::overlaps);
    }
}

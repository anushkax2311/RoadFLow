package com.roadflow.chainage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Operations on sets of ranges. Inputs may be unsorted and may overlap. */
public final class Ranges {
    private Ranges() {}

    /** Sorted union. Overlapping and touching ranges are joined. */
    public static List<Range> merge(Collection<Range> input) {
        List<Range> out = new ArrayList<>();
        for (Range r : input.stream().sorted(Comparator.comparingInt(Range::from)).toList()) {
            if (!out.isEmpty() && r.from() <= out.getLast().to()) {
                Range last = out.removeLast();
                out.add(new Range(last.from(), Math.max(last.to(), r.to())));
            } else {
                out.add(r);
            }
        }
        return List.copyOf(out);
    }

    /** The parts of {@code target} that {@code covered} does not cover. */
    public static List<Range> gaps(Range target, Collection<Range> covered) {
        List<Range> out = new ArrayList<>();
        int at = target.from();
        for (Range r : merge(covered)) {
            if (r.to() <= at) continue;
            if (r.from() >= target.to()) break;
            if (r.from() > at) out.add(new Range(at, r.from()));
            at = r.to();
        }
        if (at < target.to()) out.add(new Range(at, target.to()));
        return List.copyOf(out);
    }

    /** The road covered by both sets, as a sorted union. */
    public static List<Range> common(Collection<Range> first, Collection<Range> second) {
        List<Range> other = merge(second);
        return merge(merge(first).stream()
                .flatMap(a -> other.stream().flatMap(b -> a.intersection(b).stream()))
                .toList());
    }

    /** Existing ranges that clash with the candidate. */
    public static List<Range> overlapping(Range candidate, Collection<Range> existing) {
        return existing.stream().filter(candidate::overlaps).toList();
    }

    /** Total metres covered, counting overlaps once. */
    public static int coveredMetres(Collection<Range> ranges) {
        return merge(ranges).stream().mapToInt(Range::length).sum();
    }
}

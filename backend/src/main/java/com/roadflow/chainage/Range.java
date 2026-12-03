package com.roadflow.chainage;

import java.util.Optional;

/**
 * A stretch of road in metres, half-open: includes {@code from}, excludes {@code to}.
 * So 10+000-10+500 and 10+500-10+700 touch but do not overlap.
 */
public record Range(int from, int to) {
    public Range {
        if (from < 0) {
            throw new IllegalArgumentException("Chainage cannot be negative");
        }
        if (from >= to) {
            throw new IllegalArgumentException("Range start must be before its end");
        }
    }

    /** For chainage without a realignment; use {@link Alignment#parse} for a package. */
    public static Range parse(String from, String to) {
        return new Range(Chainage.parse(from), Chainage.parse(to));
    }

    public int length() {
        return to - from;
    }

    public boolean overlaps(Range other) {
        return from < other.to && other.from < to;
    }

    public boolean contains(Range other) {
        return from <= other.from && other.to <= to;
    }

    /** The road both ranges cover, if they share any. */
    public Optional<Range> intersection(Range other) {
        return overlaps(other)
                ? Optional.of(new Range(Math.max(from, other.from), Math.min(to, other.to)))
                : Optional.empty();
    }

}

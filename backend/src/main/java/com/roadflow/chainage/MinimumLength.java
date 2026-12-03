package com.roadflow.chainage;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * An RFI must cover a minimum length. The one exception is a request that fills a whole gap,
 * shorter than the minimum, between two approved stretches of the same layer.
 */
public final class MinimumLength {
    private MinimumLength() {}

    /**
     * @param minimum  in metres; 0 means there is no minimum
     * @param approved the approved stretches of the layer being requested
     * @return the error message, or empty if the length is allowed
     */
    public static Optional<String> violation(
            int minimum, Range requested, Collection<Range> approved, Alignment road) {
        if (requested.length() >= minimum) {
            return Optional.empty();
        }
        List<Range> merged = Ranges.merge(approved);
        // The stretches between one approved stretch and the next.
        for (int i = 1; i < merged.size(); i++) {
            Range gap = new Range(merged.get(i - 1).to(), merged.get(i).from());
            if (gap.equals(requested)) {
                return Optional.empty();
            }
            if (gap.contains(requested) && gap.length() < minimum) {
                return Optional.of(tooShort(minimum, requested, road)
                        + ". To fill the gap there, request the whole of "
                        + road.format(gap));
            }
        }
        return Optional.of(tooShort(minimum, requested, road)
                + ". A shorter RFI is allowed only if it fills a whole gap between approved "
                + "stretches");
    }

    private static String tooShort(int minimum, Range requested, Alignment road) {
        return "An RFI must cover at least " + minimum + " m, and " + road.format(requested)
                + " is " + requested.length() + " m";
    }
}

package com.roadflow.chainage;

import java.util.List;

/** Splits an inspected range into one approved stretch and the rejected remainder. */
public record PartialApproval(Range approved, List<Range> rejected) {

    public static PartialApproval split(Range requested, Range approved, Alignment road) {
        if (!requested.contains(approved)) {
            throw new IllegalArgumentException(
                    "Approved stretch " + road.format(approved)
                            + " is outside the requested " + road.format(requested));
        }
        if (requested.equals(approved)) {
            throw new IllegalArgumentException("The whole range is selected. Use Approve instead");
        }
        // One leftover piece, or two if the approved stretch is in the middle.
        return new PartialApproval(approved, Ranges.gaps(requested, List.of(approved)));
    }
}

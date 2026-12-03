package com.roadflow.chainage;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** A layer can be requested only where the layer below is approved over the whole range. */
public final class LayerRule {
    private LayerRule() {}

    /**
     * @return the error message, or empty if the request is allowed.
     *         Do not call this for the bottom layer, which has nothing below it.
     */
    public static Optional<String> violation(String layerBelow, Range requested,
            Collection<Range> approvedBelow, Alignment road) {
        List<Range> missing = Ranges.gaps(requested, approvedBelow);
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        String stretches = missing.stream().map(road::format).collect(Collectors.joining(", "));
        return Optional.of(layerBelow + " not approved on " + stretches);
    }
}

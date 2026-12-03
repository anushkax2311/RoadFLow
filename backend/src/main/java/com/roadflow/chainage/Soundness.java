package com.roadflow.chainage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Which approved road is properly supported. A stretch of a layer is sound only if it is
 * approved and every layer under it is sound there too. Revoking an approval therefore takes
 * the road above it out of progress, however many layers up, until it is approved again.
 */
public final class Soundness {
    private Soundness() {}

    /**
     * @param approved the approved stretches of each layer, bottom layer first
     * @return the sound stretches of each layer, in the same order
     */
    public static List<List<Range>> of(List<? extends Collection<Range>> approved) {
        List<List<Range>> sound = new ArrayList<>();
        for (Collection<Range> layer : approved) {
            sound.add(sound.isEmpty()
                    ? Ranges.merge(layer)
                    : Ranges.common(layer, sound.getLast()));
        }
        return List.copyOf(sound);
    }
}

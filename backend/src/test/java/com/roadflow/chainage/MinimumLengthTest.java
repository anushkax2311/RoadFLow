package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MinimumLengthTest {

    /** Approved with an 80 m gap at 10+500 and a 100 m gap at 11+000. */
    private final List<Range> approved = List.of(
            Range.parse("10+000", "10+500"), Range.parse("10+580", "11+000"),
            Range.parse("11+100", "11+500"));

    private Optional<String> check(int minimum, String from, String to) {
        return MinimumLength.violation(
                minimum, Range.parse(from, to), approved, Alignment.NONE);
    }

    @Test
    void exactlyTheMinimumIsAllowedAndOneMetreLessIsNot() {
        assertEquals(Optional.empty(), check(100, "2+000", "2+100"));
        assertEquals(Optional.of("An RFI must cover at least 100 m, and 2+000 to 2+099 is 99 m. "
                        + "A shorter RFI is allowed only if it fills a whole gap between "
                        + "approved stretches"),
                check(100, "2+000", "2+099"));
    }

    @Test
    void aWholeShortGapMayBeFilled() {
        assertEquals(Optional.empty(), check(100, "10+500", "10+580"));
    }

    @Test
    void partOfAShortGapIsRefusedAndTheGapIsNamed() {
        String message = check(100, "10+500", "10+540").orElseThrow();
        assertTrue(message.endsWith("request the whole of 10+500 to 10+580"), message);
    }

    @Test
    void aShortRequestBesideOnlyOneApprovedStretchIsRefused() {
        assertTrue(check(100, "11+500", "11+550").isPresent(), "after the last stretch");
        assertTrue(check(100, "9+950", "10+000").isPresent(), "before the first stretch");
    }

    @Test
    void partOfALongerGapIsRefused() {
        assertTrue(check(100, "11+000", "11+050").isPresent());
    }

    @Test
    void touchingStretchesAreJoinedBeforeLookingForGaps() {
        List<Range> touching = List.of(Range.parse("1+000", "1+100"),
                Range.parse("1+100", "1+200"), Range.parse("1+250", "1+400"));
        assertEquals(Optional.empty(),
                MinimumLength.violation(
                        100, Range.parse("1+200", "1+250"), touching, Alignment.NONE));
    }

    @Test
    void zeroSwitchesTheRuleOff() {
        assertEquals(Optional.empty(), check(0, "2+000", "2+001"));
    }
}

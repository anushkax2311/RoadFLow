package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CuringRuleTest {

    /** 14:30 in India. */
    private final Instant approved = Instant.parse("2026-12-01T09:00:00Z");
    private final Duration day = Duration.ofHours(24);
    private final List<CuringRule.Approved> gsb = List.of(
            new CuringRule.Approved(Range.parse("10+000", "10+500"), approved),
            new CuringRule.Approved(Range.parse("10+500", "11+000"),
                    approved.plusSeconds(3600 + 20)));

    private Optional<String> check(String from, String to, Instant now) {
        return CuringRule.violation(
                "GSB", Range.parse(from, to), gsb, day, now, Alignment.NONE);
    }

    @Test
    void refusesUntilTheExactMomentTheWaitEnds() {
        Instant ready = approved.plus(day);
        assertEquals(Optional.of("GSB is still curing (24 hours after approval): "
                        + "10+100 to 10+200 until 2 Dec 2026, 14:30 IST"),
                check("10+100", "10+200", ready.minusSeconds(1)));
        assertEquals(Optional.empty(), check("10+100", "10+200", ready));
    }

    @Test
    void namesOnlyThePartsStillCuringAndNeverShowsAnEarlyTime() {
        // The first stretch is ready; the second was approved 1 hour and 20 seconds later.
        assertEquals(Optional.of("GSB is still curing (24 hours after approval): "
                        + "10+500 to 10+800 until 2 Dec 2026, 15:31 IST"),
                check("10+200", "10+800", approved.plus(day)));
    }

    @Test
    void listsEveryCuringStretchInRoadOrder() {
        assertEquals(Optional.of("GSB is still curing (24 hours after approval): "
                        + "10+400 to 10+500 until 2 Dec 2026, 14:30 IST; "
                        + "10+500 to 10+600 until 2 Dec 2026, 15:31 IST"),
                check("10+400", "10+600", approved));
    }

    @Test
    void ignoresCuringElsewhere() {
        assertEquals(Optional.empty(), check("11+000", "11+100", approved));
    }
}

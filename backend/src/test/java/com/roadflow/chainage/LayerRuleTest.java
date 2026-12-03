package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LayerRuleTest {

    private final List<Range> approvedGsb =
            List.of(Range.parse("10+000", "10+500"), Range.parse("10+700", "11+000"));

    @Test
    void panelScenarioNamesTheMissingStretch() {
        assertEquals(
                Optional.of("GSB not approved on 10+500 to 10+700"),
                LayerRule.violation("GSB", Range.parse("10+000", "11+000"), approvedGsb, Alignment.NONE));
    }

    @Test
    void acceptsARangeFullyApprovedBelow() {
        assertEquals(
                Optional.empty(),
                LayerRule.violation("GSB", Range.parse("10+000", "10+500"), approvedGsb, Alignment.NONE));
    }

    @Test
    void namesEveryMissingStretch() {
        assertEquals(
                Optional.of("GSB not approved on 9+900 to 10+000, 10+500 to 10+700, 11+000 to 11+100"),
                LayerRule.violation("GSB", Range.parse("9+900", "11+100"), approvedGsb, Alignment.NONE));
    }
}

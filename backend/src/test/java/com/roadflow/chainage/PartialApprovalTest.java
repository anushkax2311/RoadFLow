package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class PartialApprovalTest {

    private final Range requested = Range.parse("10+000", "10+500");

    @Test
    void panelScenarioApproves300Metres() {
        PartialApproval p = PartialApproval.split(requested, Range.parse("10+000", "10+300"), Alignment.NONE);
        assertEquals(300, Ranges.coveredMetres(List.of(p.approved())));
        assertEquals(List.of(Range.parse("10+300", "10+500")), p.rejected());
    }

    @Test
    void approvingTheEndLeavesTheStartRejected() {
        PartialApproval p = PartialApproval.split(requested, Range.parse("10+200", "10+500"), Alignment.NONE);
        assertEquals(List.of(Range.parse("10+000", "10+200")), p.rejected());
    }

    @Test
    void approvingTheMiddleLeavesTwoPieces() {
        PartialApproval p = PartialApproval.split(requested, Range.parse("10+100", "10+300"), Alignment.NONE);
        assertEquals(
                List.of(Range.parse("10+000", "10+100"), Range.parse("10+300", "10+500")),
                p.rejected());
    }

    @Test
    void refusesAStretchOutsideTheRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> PartialApproval.split(requested, Range.parse("10+400", "10+600"), Alignment.NONE));
    }

    @Test
    void refusesTheWholeRange() {
        assertThrows(IllegalArgumentException.class,
                () -> PartialApproval.split(requested, requested, Alignment.NONE));
    }
}

package com.roadflow.chainage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ChainageTest {

    @Test
    void parsesAndFormats() {
        assertEquals(0, Chainage.parse("0+000"));
        assertEquals(12500, Chainage.parse(" 12+500 "));
        assertEquals("10+050", Chainage.format(10050));
        assertEquals("20+000", Chainage.format(20000));
    }

    @Test
    void rejectsBadLabels() {
        assertThrows(IllegalArgumentException.class, () -> Chainage.parse("12.5"));
        assertThrows(IllegalArgumentException.class, () -> Chainage.parse("12+50"));
        assertThrows(IllegalArgumentException.class, () -> Chainage.parse(null));
        assertThrows(IllegalArgumentException.class, () -> Chainage.format(-1));
    }

    @Test
    void rejectsEmptyReversedAndNegativeRanges() {
        assertThrows(IllegalArgumentException.class, () -> new Range(500, 500));
        assertThrows(IllegalArgumentException.class, () -> new Range(600, 500));
        assertThrows(IllegalArgumentException.class, () -> new Range(-1, 500));
    }
}

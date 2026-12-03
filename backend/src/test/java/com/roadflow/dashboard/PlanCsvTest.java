package com.roadflow.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PlanCsvTest {

    @Test
    void readsAFileSavedByExcel() {
        var result = PlanCsv.parse(
                "﻿package,layer,month,planned_km\r\npkg-1, GSB ,2026-12,1.25\r\n\r\n");
        assertEquals(List.of(), result.errors());
        assertEquals("PKG-1", result.rows().get(0).packageCode());
        assertEquals("GSB", result.rows().get(0).layer());
        assertEquals("1.25", result.rows().get(0).km().toPlainString());
    }

    @Test
    void reportsEveryBadLineAndKeepsNothing() {
        var result = PlanCsv.parse("""
                package,layer,month,planned_km
                PKG-1,GSB,2026-12,1
                PKG-1,GSB,12/2026,1
                PKG-1,WMM,2026-12,-1
                PKG-1,GSB,2026-12,2
                PKG-1,GSB
                """);
        assertEquals(List.of(), result.rows());
        assertEquals(4, result.errors().size(), result.errors().toString());
        assertTrue(result.errors().get(0).startsWith("Line 3"));
    }

    @Test
    void needsTheHeaderAndAtLeastOneRow() {
        assertEquals(1, PlanCsv.parse("PKG-1,GSB,2026-12,1").errors().size());
        assertEquals(List.of("The file has no rows"),
                PlanCsv.parse(PlanCsv.HEADER).errors());
    }
}

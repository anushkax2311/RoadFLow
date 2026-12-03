package com.roadflow.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.roadflow.chainage.Range;
import com.roadflow.dashboard.PlanProgress.Approved;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class PlanProgressTest {

    /** 3 km in November (100 m a day), 3.1 km in December. */
    private static SortedMap<YearMonth, Double> plan() {
        SortedMap<YearMonth, Double> plan = new TreeMap<>();
        plan.put(YearMonth.of(2026, 11), 3.0);
        plan.put(YearMonth.of(2026, 12), 3.1);
        return plan;
    }

    private static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private static Approved approved(int from, int to, LocalDate on) {
        return new Approved(new Range(from, to), on, null);
    }

    @Test
    void spreadsEachMonthEvenlyOverItsDays() {
        assertEquals(0.0, PlanProgress.plannedKm(plan(), LocalDate.of(2026, 10, 31)), 1e-9);
        assertEquals(1.0, PlanProgress.plannedKm(plan(), nov(10)), 1e-9);
        assertEquals(3.0, PlanProgress.plannedKm(plan(), nov(30)), 1e-9);
        assertEquals(3.1, PlanProgress.plannedKm(plan(), LocalDate.of(2026, 12, 1)), 1e-9);
        assertEquals(6.1, PlanProgress.plannedKm(plan(), LocalDate.of(2027, 3, 1)), 1e-9);
    }

    @Test
    void countsDaysSinceThePlanPassedTodaysActual() {
        // 1 km done is where the plan stood on 10 November.
        List<Approved> done = List.of(approved(0, 1000, nov(5)));
        assertEquals(10, PlanProgress.daysBehind(plan(), done, nov(20)));
    }

    @Test
    void nothingDoneCountsFromTheStartOfThePlan() {
        assertEquals(20, PlanProgress.daysBehind(plan(), List.of(), nov(20)));
    }

    @Test
    void onOrAheadOfPlanIsZero() {
        assertEquals(0, PlanProgress.daysBehind(plan(),
                List.of(approved(0, 2000, nov(5))), nov(20)));
        assertEquals(0, PlanProgress.daysBehind(plan(),
                List.of(approved(0, 2500, nov(5))), nov(20)));
    }

    @Test
    void noPlanMeansNoFigure() {
        assertNull(PlanProgress.daysBehind(new TreeMap<>(), List.of(), nov(20)));
    }

    @Test
    void actualCountsOverlapsOnceAndRespectsDates() {
        List<Approved> done = List.of(
                approved(0, 500, nov(1)), approved(300, 800, nov(10)),
                new Approved(new Range(900, 1000), nov(2), nov(15)));
        assertEquals(0.5, PlanProgress.actualKm(done, nov(1)), 1e-9);
        assertEquals(0.9, PlanProgress.actualKm(done, nov(14)), 1e-9);
        assertEquals(0.8, PlanProgress.actualKm(done, nov(15)), 1e-9);
    }

    @Test
    void chartStopsActualAtToday() {
        var series = PlanProgress.series(plan(), List.of(approved(0, 500, nov(5))), nov(20));
        assertEquals(0.5, series.stream().filter(p -> p.date().equals(nov(20)))
                .findFirst().orElseThrow().actualKm(), 1e-9);
        assertNull(series.getLast().actualKm());
        assertEquals(6.1, series.getLast().plannedKm(), 1e-9);
    }
}

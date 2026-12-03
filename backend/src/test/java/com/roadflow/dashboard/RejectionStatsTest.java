package com.roadflow.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.roadflow.dashboard.ReportViews.RejectionInsights;
import com.roadflow.dashboard.RejectionStats.Decision;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RejectionStatsTest {

    private static Decision d(String pkg, String layer, String month, boolean rejected, String cat) {
        return new Decision(pkg, layer, YearMonth.parse(month), rejected, cat);
    }

    private static final List<String> ORDER = List.of("Embankment", "GSB", "WMM");

    @Test
    void countsReasonsAndRatesAndKeepsTheRoadsLayerOrder() {
        RejectionInsights r = RejectionStats.build("All packages", List.of(
                d("PKG-1", "WMM", "2026-10", true, "COMPACTION"),
                d("PKG-1", "WMM", "2026-10", true, "COMPACTION"),
                d("PKG-1", "GSB", "2026-10", true, "LEVELS"),
                d("PKG-2", "GSB", "2026-10", false, null),
                d("PKG-2", "Embankment", "2026-10", false, null)), ORDER);
        assertEquals(5, r.decided());
        assertEquals(3, r.rejected());
        assertEquals(60.0, r.percent());
        assertEquals("Poor compaction 2, Incorrect levels 1", r.categories().stream()
                .map(c -> c.category() + " " + c.count()).reduce((a, b) -> a + ", " + b).get());
        assertEquals(List.of("Embankment 0/1", "GSB 1/2", "WMM 2/2"), r.layers().stream()
                .map(x -> x.name() + " " + x.rejected() + "/" + x.decided()).toList());
        assertEquals(List.of("PKG-1 3/3 100.0", "PKG-2 0/2 0.0"), r.packages().stream()
                .map(x -> x.name() + " " + x.rejected() + "/" + x.decided() + " " + x.percent()).toList());
    }

    @Test
    void missingAndUnknownReasonsAreLabelledNotDropped() {
        RejectionInsights r = RejectionStats.build("PKG-1", List.of(
                d("PKG-1", "GSB", "2026-10", true, null),
                d("PKG-1", "GSB", "2026-10", true, "  "),
                d("PKG-1", "GSB", "2026-10", true, "WEIRD"),
                d("PKG-1", "GSB", "2026-10", true, "OTHER")), ORDER);
        assertEquals(2, r.categories().stream().filter(c -> c.category().equals("Not given")).findFirst().get().count());
        assertEquals(2, r.categories().stream().filter(c -> c.category().equals("Other")).findFirst().get().count());
    }

    @Test
    void trendNeedsHistoryThenComparesTheLastTwoMonths() {
        List<Decision> few = new ArrayList<>();
        few.add(d("P", "GSB", "2026-09", true, "LEVELS"));
        few.add(d("P", "GSB", "2026-10", false, null));
        assertEquals("NOT_ENOUGH_DATA", RejectionStats.build("P", few, ORDER).trend());

        List<Decision> oneMonth = new ArrayList<>();
        for (int i = 0; i < 6; i++) oneMonth.add(d("P", "GSB", "2026-10", i < 3, "LEVELS"));
        assertEquals("NOT_ENOUGH_DATA", RejectionStats.build("P", oneMonth, ORDER).trend());

        assertEquals("IMPROVING", trendOf(3, 3, 1, 3));   // 100% then 33%
        assertEquals("WORSENING", trendOf(1, 3, 3, 3));   // 33% then 100%
        assertEquals("STEADY", trendOf(1, 3, 1, 3));
    }

    /** Rejected and decided counts for September, then for October. */
    private static String trendOf(int rejA, int allA, int rejB, int allB) {
        List<Decision> all = new ArrayList<>();
        for (int i = 0; i < allA; i++) all.add(d("P", "GSB", "2026-09", i < rejA, "LEVELS"));
        for (int i = 0; i < allB; i++) all.add(d("P", "GSB", "2026-10", i < rejB, "LEVELS"));
        return RejectionStats.build("P", all, ORDER).trend();
    }

    @Test
    void monthsComeInDateOrderAndAnEmptyInputIsAllZeros() {
        RejectionInsights r = RejectionStats.build("P", List.of(
                d("P", "GSB", "2026-11", false, null), d("P", "GSB", "2026-02", true, "LEVELS")), ORDER);
        assertEquals(List.of("2026-02", "2026-11"), r.months().stream().map(x -> x.name()).toList());
        RejectionInsights none = RejectionStats.build("P", List.of(), ORDER);
        assertEquals(0, none.decided());
        assertEquals(0.0, none.percent());
        assertEquals("NOT_ENOUGH_DATA", none.trend());
    }
}

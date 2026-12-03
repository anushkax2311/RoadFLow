package com.roadflow.dashboard;

import com.roadflow.dashboard.ReportViews.CategoryCount;
import com.roadflow.dashboard.ReportViews.RateRow;
import com.roadflow.dashboard.ReportViews.RejectionInsights;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Counts and rates of turned-down RFIs. Plain arithmetic; no database and no AI. */
public final class RejectionStats {

    private RejectionStats() {}

    /** One RFI decision. {@code rejected} is true when any of the road was turned down. */
    public record Decision(String packageCode, String layerName, YearMonth month,
            boolean rejected, String category) {}

    /** Months of data and decisions needed before a trend is stated. */
    static final int MIN_DECISIONS = 5;
    /** A change smaller than this many percentage points counts as steady. */
    static final double STEADY_BAND = 2.0;

    static String label(String category) {
        if (category == null || category.isBlank()) {
            return "Not given";
        }
        return switch (category) {
            case "COMPACTION" -> "Poor compaction";
            case "LEVELS" -> "Incorrect levels";
            case "THICKNESS" -> "Insufficient thickness";
            case "MATERIAL" -> "Material quality";
            case "INCOMPLETE" -> "Incomplete work";
            default -> "Other";
        };
    }

    /** {@code layerOrder} lists layer names bottom first, so rows keep the road's order. */
    public static RejectionInsights build(String scope, List<Decision> decisions,
            List<String> layerOrder) {
        Map<String, int[]> layers = new LinkedHashMap<>();
        layerOrder.forEach(name -> layers.put(name, new int[2]));
        Map<String, int[]> packages = new TreeMap<>();
        Map<YearMonth, int[]> months = new TreeMap<>();
        Map<String, Integer> categories = new LinkedHashMap<>();
        int rejected = 0;
        for (Decision d : decisions) {
            tally(layers.computeIfAbsent(d.layerName(), k -> new int[2]), d.rejected());
            tally(packages.computeIfAbsent(d.packageCode(), k -> new int[2]), d.rejected());
            tally(months.computeIfAbsent(d.month(), k -> new int[2]), d.rejected());
            if (d.rejected()) {
                rejected++;
                categories.merge(label(d.category()), 1, Integer::sum);
            }
        }
        List<CategoryCount> counts = new ArrayList<>();
        categories.forEach((name, n) -> counts.add(new CategoryCount(name, n)));
        counts.sort(Comparator.comparingInt(CategoryCount::count).reversed()
                .thenComparing(CategoryCount::category));
        List<RateRow> monthRows = new ArrayList<>();
        months.forEach((month, c) -> monthRows.add(row(month.toString(), c)));
        return new RejectionInsights(scope, decisions.size(), rejected,
                percent(rejected, decisions.size()), counts, rows(layers), rows(packages),
                monthRows, trend(decisions.size(), monthRows));
    }

    private static void tally(int[] counts, boolean rejected) {
        counts[0]++;
        if (rejected) {
            counts[1]++;
        }
    }

    private static List<RateRow> rows(Map<String, int[]> map) {
        List<RateRow> out = new ArrayList<>();
        map.forEach((name, c) -> out.add(row(name, c)));
        return out;
    }

    private static RateRow row(String name, int[] c) {
        return new RateRow(name, c[0], c[1], percent(c[1], c[0]));
    }

    static double percent(int part, int whole) {
        return whole == 0 ? 0 : Math.round(part * 1000.0 / whole) / 10.0;
    }

    /** Compares the two latest months that have decisions. */
    static String trend(int decided, List<RateRow> months) {
        if (decided < MIN_DECISIONS || months.size() < 2) {
            return "NOT_ENOUGH_DATA";
        }
        double change = months.get(months.size() - 1).percent()
                - months.get(months.size() - 2).percent();
        if (change <= -STEADY_BAND) {
            return "IMPROVING";
        }
        return change >= STEADY_BAND ? "WORSENING" : "STEADY";
    }
}

package com.roadflow.dashboard;

import com.roadflow.chainage.Range;
import com.roadflow.chainage.Ranges;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeSet;

/**
 * Planned against actual for one layer. Each month's planned km is spread evenly over its days,
 * and a figure "on a date" means at the end of that day.
 */
public final class PlanProgress {

    /** An approval, and the day it was revoked if it was. */
    public record Approved(Range range, LocalDate on, LocalDate revokedOn) {}

    /** {@code actualKm} is null for future dates. */
    public record Point(LocalDate date, double plannedKm, Double actualKm) {}

    private PlanProgress() {}

    /**
     * Keeps only the approved road that the layer below supported at the time, with the dates
     * on which it did. A revocation lower down therefore lowers progress from that day, and
     * past dates still show what was true then.
     *
     * @param below what is left of the layer below after the same treatment
     */
    public static List<Approved> supported(List<Approved> own, List<Approved> below) {
        List<Approved> out = new ArrayList<>();
        for (Approved a : own) {
            for (Approved under : below) {
                LocalDate from = a.on().isAfter(under.on()) ? a.on() : under.on();
                LocalDate until = earlier(a.revokedOn(), under.revokedOn());
                if (until == null || from.isBefore(until)) {
                    a.range().intersection(under.range()).ifPresent(
                            road -> out.add(new Approved(road, from, until)));
                }
            }
        }
        return out.stream().distinct().toList();
    }

    /** @return the earlier date, where null means never */
    private static LocalDate earlier(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isBefore(b) ? a : b;
    }

    public static double plannedKm(SortedMap<YearMonth, Double> plan, LocalDate date) {
        YearMonth current = YearMonth.from(date);
        double total = 0;
        for (Map.Entry<YearMonth, Double> month : plan.entrySet()) {
            if (month.getKey().isBefore(current)) {
                total += month.getValue();
            } else if (month.getKey().equals(current)) {
                total += month.getValue() * date.getDayOfMonth() / current.lengthOfMonth();
            }
        }
        return total;
    }

    public static double actualKm(List<Approved> approvals, LocalDate date) {
        return Ranges.coveredMetres(approvals.stream()
                .filter(a -> !a.on().isAfter(date))
                .filter(a -> a.revokedOn() == null || a.revokedOn().isAfter(date))
                .map(Approved::range)
                .toList()) / 1000.0;
    }

    /**
     * The number of days, up to today, on which the plan was already ahead of what is
     * approved today. 0 when on or ahead of plan.
     *
     * @return null if there is no plan
     */
    public static Integer daysBehind(SortedMap<YearMonth, Double> plan,
            List<Approved> approvals, LocalDate today) {
        if (plan.isEmpty()) {
            return null;
        }
        double actual = actualKm(approvals, today);
        int days = 0;
        // Planned km never falls, so walk back until the plan was at or below today's actual.
        for (LocalDate d = today; plannedKm(plan, d) > actual + 0.0005; d = d.minusDays(1)) {
            days++;
        }
        return days;
    }

    /** Points for a cumulative chart: month ends, approval days and today. */
    public static List<Point> series(SortedMap<YearMonth, Double> plan,
            List<Approved> approvals, LocalDate today) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        dates.add(today);
        plan.keySet().forEach(month -> {
            dates.add(month.atDay(1).minusDays(1));
            dates.add(month.atEndOfMonth());
        });
        approvals.forEach(a -> {
            dates.add(a.on().minusDays(1));
            dates.add(a.on());
            if (a.revokedOn() != null) {
                dates.add(a.revokedOn());
            }
        });
        return dates.stream()
                .map(d -> new Point(d, round(plannedKm(plan, d)),
                        d.isAfter(today) ? null : actualKm(approvals, d)))
                .toList();
    }

    static double round(double km) {
        return Math.round(km * 1000) / 1000.0;
    }
}

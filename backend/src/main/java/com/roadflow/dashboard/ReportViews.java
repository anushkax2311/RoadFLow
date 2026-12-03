package com.roadflow.dashboard;

import java.time.LocalDate;
import java.util.List;

/** Progress on a past date, and the figures for the weekly report. */
public final class ReportViews {

    private ReportViews() {}

    public record DayLayer(String code, String name, double actualKm, Double plannedKm) {}

    public record OnDateView(String packageCode, LocalDate date, List<DayLayer> layers) {}

    /** {@code addedKm} is how much approved length grew during the week. */
    public record WeekLayer(String name, double addedKm, double actualKm, Double plannedKm,
            Integer daysBehind) {}

    /** A rejected or revoked stretch, and why. */
    public record Rejection(String reference, String stretch, String reason) {}

    /** The stuck lists describe the day the report was made, not the end of the week. */
    public record WeeklyReport(String packageCode, String packageName, LocalDate from,
            LocalDate to, LocalDate generatedOn, int submitted, int approved, int partlyApproved,
            int rejected, List<WeekLayer> layers, List<Rejection> rejections,
            List<Rejection> revocations, DashboardViews.StuckView stuck) {}

    public record CategoryCount(String category, int count) {}

    /** Decided RFIs of one layer, package or month, and how many of them were turned down. */
    public record RateRow(String name, int decided, int rejected, double percent) {}

    /** {@code trend} is IMPROVING, WORSENING, STEADY or NOT_ENOUGH_DATA, worked out in code. */
    public record RejectionInsights(String scope, int decided, int rejected, double percent,
            List<CategoryCount> categories, List<RateRow> layers, List<RateRow> packages,
            List<RateRow> months, String trend) {}

    /** RFIs waiting for an inspection; {@code overdue} are those waiting over 48 hours. */
    public record PendingView(String packageCode, int pending, int overdue,
            List<DashboardViews.WaitingRfi> rfis) {}
}

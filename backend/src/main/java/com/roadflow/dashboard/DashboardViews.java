package com.roadflow.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** What the dashboard endpoints return. Metre values are for drawing; labels are for reading. */
public final class DashboardViews {

    private DashboardViews() {}

    public record StripRfi(long revisionId, String reference, String from, String to,
            String status, String approved, boolean atRisk) {}

    public record StripSegment(int fromM, int toM, String from, String to, Strip.State state,
            List<StripRfi> rfis) {}

    public record StripLayer(String code, String name, double approvedKm,
            List<StripSegment> segments) {}

    /**
     * Layers are listed bottom of the road first. {@code lengthM} is the real length of road.
     * {@code jumpAtM} and {@code backToM} are the chainages of a realignment, or null.
     */
    public record StripView(String packageCode, int lengthM, Integer jumpAtM, Integer backToM,
            List<StripLayer> layers) {}

    public record LayerProgress(String code, String name, double actualKm, Double plannedKm,
            Integer daysBehind, List<PlanProgress.Point> series) {}

    public record ProgressView(String packageCode, LocalDate today, List<LayerProgress> layers) {}

    public record StuckStretch(String approvedLayer, String waitingLayer, String from, String to,
            Instant approvedAt, long days) {}

    public record WaitingRfi(long revisionId, String reference, String from, String to,
            String status, Instant submittedAt, long hours) {}

    public record StuckView(List<StuckStretch> stretches, List<WaitingRfi> waiting) {}

    public record PlanUploadResult(int added, int changed, int unchanged) {}
}

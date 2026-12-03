package com.roadflow.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.roadflow.dashboard.DashboardViews.LayerProgress;
import com.roadflow.dashboard.DashboardViews.PlanUploadResult;
import com.roadflow.dashboard.DashboardViews.StripLayer;
import com.roadflow.dashboard.DashboardViews.StuckView;
import com.roadflow.db.JdbcDb;
import com.roadflow.error.AppException;
import com.roadflow.rfi.RevisionView;
import com.roadflow.rfi.RfiService;
import com.roadflow.support.TestDatabase;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DashboardServiceTest {

    /** A clock the test can move forward. */
    private static final class MovingClock extends Clock {
        private Instant now = Instant.parse("2026-10-01T06:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MovingClock clock = new MovingClock();
    private TestDatabase database;
    private JdbcDb db;
    private RfiService rfis;
    private DashboardService dashboard;
    private long contractor;
    private long engineer;
    private long pm;

    @BeforeEach
    void setUp() {
        database = new TestDatabase();
        db = new JdbcDb(database);
        rfis = new RfiService(db, database, clock);
        dashboard = new DashboardService(db, database, clock, rfis);
        contractor = user("c", "CONTRACTOR");
        engineer = user("e", "ENGINEER");
        pm = user("p", "PM");
    }

    @AfterEach
    void tearDown() throws SQLException {
        database.close();
    }

    @Test
    void stripAndKmComeFromApprovals() {
        approve("EMB", "0+000", "1+000");
        RevisionView part = inspected("EMB", "2+000", "2+500");
        rfis.partlyApprove(engineer, part.id(), part.version(), "2+000", "2+300", null, "Soft");
        raise("EMB", "3+000", "3+500");

        StripLayer emb = dashboard.strip(pm, "PKG-1").layers().get(0);
        assertEquals(1.3, emb.approvedKm(), 1e-9);
        assertEquals(
                List.of("0+000 APPROVED", "1+000 NOT_STARTED", "2+000 APPROVED",
                        "2+300 REJECTED", "2+500 NOT_STARTED", "3+000 UNDER_INSPECTION",
                        "3+500 NOT_STARTED"),
                emb.segments().stream().map(s -> s.from() + " " + s.state()).toList());
        // The rejected stretch lists both the decision and the draft correcting it.
        assertEquals(List.of("PKG-1/EMB/0002", "PKG-1/EMB/0002/R1"),
                emb.segments().get(3).rfis().stream().map(r -> r.reference()).toList());
    }

    @Test
    void aRejectedStretchTurnsApprovedOnceItsRevisionPasses() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        RevisionView rejected =
                rfis.reject(engineer, rfi.id(), rfi.version(), null, "Compaction");
        assertEquals("REJECTED", firstState());
        RevisionView r1 = rfis.revise(contractor, rejected.id(), rejected.version());
        r1 = rfis.submit(contractor, r1.id(), r1.version());
        assertEquals("UNDER_INSPECTION", firstState());
        decide(r1);
        assertEquals("APPROVED", firstState());
    }

    @Test
    void stuckOnlyAfterThirtyDaysAndOnlyWhereNothingStarted() {
        approve("EMB", "0+000", "1+000");
        raise("SG", "0+200", "0+400");

        clock.advance(Duration.ofDays(30));
        assertEquals(List.of(), dashboard.stuck(pm, "PKG-1").stretches());

        clock.advance(Duration.ofDays(1));
        StuckView stuck = dashboard.stuck(pm, "PKG-1");
        assertEquals(List.of("0+000 0+200", "0+400 1+000"),
                stuck.stretches().stream().map(s -> s.from() + " " + s.to()).toList());
        assertEquals("Subgrade", stuck.stretches().get(0).waitingLayer());
        assertEquals(31, stuck.stretches().get(0).days());
    }

    @Test
    void waitingOnlyAfterFortyEightHoursAndNotOnceInspected() {
        RevisionView rfi = raise("EMB", "0+000", "0+500");
        clock.advance(Duration.ofHours(48));
        assertEquals(List.of(), dashboard.stuck(pm, "PKG-1").waiting());
        clock.advance(Duration.ofHours(1));
        assertEquals(49, dashboard.stuck(pm, "PKG-1").waiting().get(0).hours());

        rfi = rfis.schedule(engineer, rfi.id(), rfi.version(),
                clock.instant().atOffset(ZoneOffset.UTC));
        assertEquals(1, dashboard.stuck(pm, "PKG-1").waiting().size(), "scheduled still waits");
        rfis.inspect(engineer, rfi.id(), rfi.version());
        assertEquals(List.of(), dashboard.stuck(pm, "PKG-1").waiting());
    }

    @Test
    void planUploadDrivesPlannedAndDaysBehind() {
        approve("EMB", "0+000", "1+000");
        clock.advance(Duration.ofDays(19)); // 20 October
        assertEquals(new PlanUploadResult(1, 0, 0), upload("PKG-1,Embankment,2026-10,3.1"));

        LayerProgress emb = dashboard.progress(pm, "PKG-1").layers().get(0);
        assertEquals(1.0, emb.actualKm(), 1e-9);
        assertEquals(2.0, emb.plannedKm(), 1e-9);
        assertEquals(10, emb.daysBehind());
    }

    @Test
    void reuploadReplacesAndIsAudited() {
        upload("PKG-1,GSB,2026-10,1.0");
        assertEquals(new PlanUploadResult(1, 1, 0),
                upload("PKG-1,gsb,2026-10,1.5\nPKG-1,GSB,2026-11,1"));
        assertEquals(new PlanUploadResult(0, 0, 1), upload("PKG-1,GSB,2026-10,1.500"));
        assertEquals(List.of("null>1.0", "1.000>1.5", "null>1"),
                db.query("SELECT old_value, new_value FROM audit_log "
                                + "WHERE entity_type = 'MONTHLY_PLAN' ORDER BY id",
                        r -> r.getString(1) + ">" + r.getString(2)));
    }

    @Test
    void aBadPlanSavesNothing() {
        refused(422, "unknown layer ASPHALT",
                () -> upload("PKG-1,GSB,2026-10,1\nPKG-1,ASPHALT,2026-10,1"));
        refused(422, "more than the package length",
                () -> upload("PKG-1,GSB,2026-10,15\nPKG-1,GSB,2026-11,6"));
        assertEquals(0, db.queryOne("SELECT count(*) FROM monthly_plan", r -> r.getInt(1))
                .orElseThrow());
    }

    @Test
    void onlyTheManagerLoadsPlansAndContractorsSeeNoDashboard() {
        refused(403, "Only the project manager",
                () -> dashboard.uploadPlan(engineer, PlanCsv.HEADER));
        refused(403, "not available to contractors",
                () -> dashboard.strip(contractor, "PKG-1"));
        assertEquals(6, dashboard.strip(engineer, "PKG-1").layers().size());
    }

    @Test
    void kmOnAPastDateCountsOnlyApprovalsByThen() {
        approve("EMB", "0+000", "1+000"); // 1 October
        clock.advance(Duration.ofDays(10));
        approve("EMB", "1+000", "1+500"); // 11 October

        assertEquals(0.0, emb("2026-09-30"), 1e-9);
        assertEquals(1.0, emb("2026-10-01"), 1e-9);
        assertEquals(1.0, emb("2026-10-10"), 1e-9);
        assertEquals(1.5, emb("2026-10-11"), 1e-9);
        refused(422, "between 2000 and today", () -> emb("2026-10-12"));
        refused(422, "Choose a date", () -> emb("yesterday"));
    }

    @Test
    void daysAreReadInIndianTime() {
        clock.advance(Duration.ofHours(14)); // 20:00 UTC, already 2 October in India
        approve("EMB", "0+000", "1+000");
        assertEquals(0.0, emb("2026-10-01"), 1e-9);
        assertEquals(1.0, emb("2026-10-02"), 1e-9);
    }

    @Test
    void weeklyReportCountsOnlyItsSevenDays() {
        approve("EMB", "0+000", "1+000"); // 1 October, before the week
        clock.advance(Duration.ofDays(7)); // 8 October
        approve("EMB", "1+000", "1+200");
        RevisionView part = inspected("EMB", "2+000", "2+500");
        rfis.partlyApprove(engineer, part.id(), part.version(), "2+000", "2+300", null, "Soft");
        clock.advance(Duration.ofDays(6)); // 14 October
        upload("PKG-1,Embankment,2026-10,3.1");

        var report = dashboard.weekly(pm, "PKG-1", "2026-10-14");
        assertEquals("2026-10-08", report.from().toString());
        assertEquals(2, report.submitted());
        assertEquals(1, report.approved());
        assertEquals(1, report.partlyApproved());
        assertEquals(0, report.rejected());
        assertEquals(0.5, report.layers().get(0).addedKm(), 1e-9);
        assertEquals(1.5, report.layers().get(0).actualKm(), 1e-9);
        assertEquals(1.4, report.layers().get(0).plannedKm(), 1e-9);
        assertEquals(0, report.layers().get(0).daysBehind());
        assertEquals("2+300 to 2+500", report.rejections().get(0).stretch());
        refused(403, "not available to contractors",
                () -> dashboard.weekly(contractor, "PKG-1", null));
    }

    @Test
    void revocationLowersProgressAboveFromThatDayAndPastDatesKeepTheirFigures() {
        RevisionView emb = approve("EMB", "0+000", "1+000"); // 1 October
        approve("SG", "0+000", "1+000");
        approve("GSB", "0+000", "0+600");
        upload("PKG-1,GSB,2026-10,3.1");
        clock.advance(Duration.ofDays(40)); // 10 November
        rfis.revoke(engineer, emb.id(), emb.version(), "Core failed");

        var strip = dashboard.strip(pm, "PKG-1");
        assertEquals(List.of(0.0, 0.0, 0.0), strip.layers().subList(0, 3).stream()
                .map(StripLayer::approvedKm).toList());
        assertEquals("REJECTED", strip.layers().get(0).segments().get(0).state().name());
        var gsb = strip.layers().get(2).segments().get(0);
        assertEquals("AT_RISK", gsb.state().name());
        assertTrue(gsb.rfis().get(0).atRisk());
        assertEquals(0.0, dashboard.progress(pm, "PKG-1").layers().get(2).actualKm(), 1e-9);
        assertEquals(41, dashboard.progress(pm, "PKG-1").layers().get(2).daysBehind());
        assertEquals(0.6, dashboard.onDate(pm, "PKG-1", "2026-11-09")
                .layers().get(2).actualKm(), 1e-9);
        assertEquals(List.of(), dashboard.stuck(pm, "PKG-1").stretches(),
                "road at risk is not waiting for the next layer");

        var report = dashboard.weekly(pm, "PKG-1", null);
        assertEquals("Core failed", report.revocations().get(0).reason());
        assertEquals(-0.6, report.layers().get(2).addedKm(), 1e-9);
    }

    @Test
    void progressReturnsWhenTheRevokedStretchIsApprovedAgain() {
        RevisionView emb = approve("EMB", "0+000", "1+000");
        approve("SG", "0+000", "1+000");
        clock.advance(Duration.ofDays(2)); // 3 October
        RevisionView revoked = rfis.revoke(engineer, emb.id(), emb.version(), "Failed");
        clock.advance(Duration.ofDays(2)); // 5 October
        RevisionView r1 = rfis.revise(contractor, revoked.id(), revoked.version());
        decide(rfis.submit(contractor, r1.id(), r1.version()));

        assertEquals(1.0, km(1, "2026-10-02"), 1e-9);
        assertEquals(0.0, km(1, "2026-10-04"), 1e-9);
        assertEquals(1.0, km(1, "2026-10-05"), 1e-9);
        // A week that counts decisions still remembers the revoked approval.
        assertEquals(3, dashboard.weekly(pm, "PKG-1", "2026-10-05").approved());
    }

    @Test
    void theStripAndKmStayCorrectAcrossARealignment() {
        db.update("UPDATE road_package SET realign_at_m = 14600, realign_to_m = 14450, "
                + "length_m = 20150 WHERE code = 'PKG-1'");
        approve("EMB", "14+400", "14+550 BK");
        approve("EMB", "14+500 AH", "14+700");

        var strip = dashboard.strip(pm, "PKG-1");
        assertEquals(20150, strip.lengthM());
        assertEquals(14600, strip.jumpAtM());
        var emb = strip.layers().get(0);
        assertEquals(0.35, emb.approvedKm(), 1e-9); // 150 m before and 200 m after
        assertEquals(List.of("0+000 to 14+400", "14+400 to 14+550 BK",
                        "14+550 BK to 14+500 AH", "14+500 AH to 14+700", "14+700 to 20+000"),
                emb.segments().stream().map(s -> s.from() + " to " + s.to()).toList());

        clock.advance(Duration.ofDays(31));
        assertEquals("14+400 to 14+550 BK", dashboard.stuck(pm, "PKG-1").stretches().stream()
                .map(s -> s.from() + " to " + s.to()).findFirst().orElseThrow());
    }

    // --------------------------------------------------------------- helpers

    private double km(int layer, String date) {
        return dashboard.onDate(pm, "PKG-1", date).layers().get(layer).actualKm();
    }

    private double emb(String date) {
        return dashboard.onDate(pm, "PKG-1", date).layers().get(0).actualKm();
    }

    private PlanUploadResult upload(String rows) {
        return dashboard.uploadPlan(pm, PlanCsv.HEADER + "\n" + rows);
    }

    private String firstState() {
        return dashboard.strip(pm, "PKG-1").layers().get(0).segments().get(0).state().name();
    }

    @Test
    void pendingListsRfisNotYetInspectedAndCountsTheOverdueOnes() {
        raise("EMB", "0+000", "0+500");
        clock.advance(Duration.ofHours(30));
        RevisionView scheduled = raise("EMB", "1+000", "1+500");
        rfis.schedule(engineer, scheduled.id(), scheduled.version(),
                clock.instant().atOffset(ZoneOffset.UTC));
        inspected("EMB", "2+000", "2+500");
        clock.advance(Duration.ofHours(30));
        var pending = dashboard.pending(pm, "PKG-1");
        assertEquals(2, pending.pending());
        assertEquals(1, pending.overdue());
        assertEquals(List.of(60L, 30L), pending.rfis().stream().map(w -> w.hours()).toList());
        refused(403, "contractors", () -> dashboard.pending(contractor, "PKG-1"));
        refused(404, "PKG-9", () -> dashboard.pending(pm, "PKG-9"));
    }

    @Test
    void rejectionInsightsCountReasonsAndShowTheTrendAcrossMonths() {
        for (int i = 0; i < 3; i++) {
            String from = i + "+000";
            String to = i + "+500";
            if (i == 0) {
                RevisionView r = inspected("EMB", from, to);
                rfis.reject(engineer, r.id(), r.version(), "COMPACTION", "Soft");
            } else {
                approve("EMB", from, to);
            }
        }
        clock.advance(Duration.ofDays(31));
        for (int i = 3; i < 6; i++) {
            approve("EMB", i + "+000", i + "+500");
        }
        inspected("SG", "1+000", "1+500");
        clock.advance(Duration.ofDays(1));
        var r = dashboard.rejections(pm, "PKG-1");
        assertEquals(6, r.decided());
        assertEquals(1, r.rejected());
        assertEquals("Poor compaction", r.categories().get(0).category());
        assertEquals(List.of("2026-10", "2026-11"), r.months().stream().map(m -> m.name()).toList());
        assertEquals(33.3, r.months().get(0).percent());
        assertEquals("IMPROVING", r.trend());
        assertEquals(1, r.layers().get(0).rejected());
        assertEquals("PKG-1", r.scope());

        var all = dashboard.rejections(pm, null);
        assertEquals("All packages", all.scope());
        assertEquals(6, all.decided());
        assertEquals(List.of("PKG-1"), all.packages().stream().map(p -> p.name()).toList());
        refused(403, "contractors", () -> dashboard.rejections(contractor, null));
    }

    private long user(String name, String role) {
        return db.queryOne("INSERT INTO app_user (username, full_name, password_hash, role) "
                        + "VALUES (?, ?, 'x', ?) RETURNING id",
                row -> row.getLong("id"), name, name, role).orElseThrow();
    }

    private RevisionView raise(String layer, String from, String to) {
        return rfis.create(contractor, "PKG-1", layer, from, to, true);
    }

    private RevisionView inspected(String layer, String from, String to) {
        return advanceToInspected(raise(layer, from, to));
    }

    private RevisionView advanceToInspected(RevisionView r) {
        r = rfis.schedule(engineer, r.id(), r.version(),
                clock.instant().atOffset(ZoneOffset.UTC));
        return rfis.inspect(engineer, r.id(), r.version());
    }

    private RevisionView decide(RevisionView submitted) {
        RevisionView r = advanceToInspected(submitted);
        return rfis.approve(engineer, r.id(), r.version());
    }

    private RevisionView approve(String layer, String from, String to) {
        return decide(raise(layer, from, to));
    }

    private static void refused(int status, String part,
            org.junit.jupiter.api.function.Executable action) {
        AppException e = assertThrows(AppException.class, action);
        assertTrue(e.getMessage().contains(part), e.getMessage());
        assertEquals(status, e.status());
    }
}

package com.roadflow.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.roadflow.ai.TextModel.ModelException;
import com.roadflow.dashboard.DashboardService;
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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AskServiceTest {

    private static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-10-01T06:00:00Z");

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    /** Answers the routing call with {@code route} and the wording call with fixed words. */
    private static final class Scripted implements TextModel {
        String route;
        String routeFailure;
        boolean on = true;
        final List<String> wordingFacts = new ArrayList<>();

        @Override
        public String generate(String instruction, String facts) {
            wordingFacts.add(facts);
            return "Words.";
        }

        @Override
        public String generateJson(String instruction, String facts) throws ModelException {
            if (routeFailure != null) throw new ModelException(routeFailure);
            return route;
        }

        @Override
        public boolean available() { return on; }
    }

    private final MovingClock clock = new MovingClock();
    private final Scripted model = new Scripted();
    private TestDatabase database;
    private JdbcDb db;
    private RfiService rfis;
    private AskService ask;
    private long contractor;
    private long engineer;
    private long pm;

    @BeforeEach
    void setUp() {
        database = new TestDatabase();
        db = new JdbcDb(database);
        rfis = new RfiService(db, database, clock);
        ask = new AskService(model, new DashboardService(db, database, clock, rfis), clock);
        contractor = user("c", "CONTRACTOR");
        engineer = user("e", "ENGINEER");
        pm = user("p", "PM");
    }

    @AfterEach
    void tearDown() throws SQLException {
        database.close();
    }

    private static String route(String intent, String pkg, String layer, String date) {
        return "{\"intent\":\"" + intent + "\",\"package\":" + q(pkg) + ",\"layer\":" + q(layer)
                + ",\"date\":" + q(date) + "}";
    }

    private static String q(String v) {
        return v == null ? "null" : "\"" + v + "\"";
    }

    @Test
    void stuckStretchesComeFromTheDatabaseAndAreFilteredByLayer() {
        approve("EMB", "0+000", "1+000");
        clock.now = clock.now.plus(Duration.ofDays(31));

        model.route = route("STUCK", "PKG-1", "SG", null);
        var answer = ask.ask(pm, "Which Subgrade stretches in PKG-1 are stuck?");
        assertEquals("Words.", answer.text());
        assertEquals(List.of("Stretch", "Issue"), answer.columns());
        assertEquals(List.of(List.of("0+000 to 1+000", "Embankment approved 31 days ago, no Subgrade RFI yet")),
                answer.rows());
        assertTrue(model.wordingFacts.get(0).contains("Stretches stuck"));
        assertTrue(model.wordingFacts.get(0).contains("0+000 to 1+000"));

        model.route = route("STUCK", "PKG-1", "WMM", null);
        assertEquals(List.of(), ask.ask(pm, "Which WMM stretches are stuck?").rows());
    }

    @Test
    void pendingCountsAcrossAllPackagesWhenNoneIsNamed() {
        raise("EMB", "0+000", "0+500");
        raise("EMB", "1+000", "1+500");
        model.route = route("PENDING", null, null, null);
        var answer = ask.ask(engineer, "How many RFIs are pending inspection?");
        assertEquals(2, answer.rows().size());
        assertTrue(model.wordingFacts.get(0).contains("RFIs waiting for inspection: 2, of which waiting over 48 hours: 0"));
        assertEquals("RFIs waiting for inspection, all packages", answer.understood());
    }

    @Test
    void progressAndKmOnADateReadTheApprovals() {
        approve("EMB", "0+000", "1+000");
        model.route = route("PROGRESS", "PKG-1", "EMB", null);
        var progress = ask.ask(pm, "How many km of Embankment are approved?");
        assertEquals("Embankment", progress.rows().get(0).get(0));
        assertEquals("1.0", progress.rows().get(0).get(1));

        model.route = route("KM_ON_DATE", "PKG-1", "EMB", "2026-10-01");
        assertEquals("1.0", ask.ask(pm, "km of EMB on 1 Oct?").rows().get(0).get(1));
        model.route = route("KM_ON_DATE", "PKG-1", "EMB", "2030-01-01");
        assertEquals(422, assertThrows(AppException.class, () -> ask.ask(pm, "future")).status());
    }

    @Test
    void lowestProgressNamesThePackageWithTheLeastRoad() {
        approve("EMB", "0+000", "1+000");
        model.route = route("LOWEST_PROGRESS", null, null, null);
        var answer = ask.ask(pm, "Which package has the lowest progress?");
        assertEquals(List.of(List.of("PKG-1", "1.0"), List.of("PKG-2", "0.0")), answer.rows());
        assertTrue(model.wordingFacts.get(0).contains("Lowest total: PKG-2"));
    }

    @Test
    void rejectionQuestionsUseTheInsightFigures() {
        RevisionView r = inspected("EMB", "0+000", "0+500");
        rfis.reject(engineer, r.id(), r.version(), "LEVELS", "Out of level");
        model.route = route("REJECTIONS", null, null, null);
        var answer = ask.ask(pm, "What is the most common rejection reason?");
        assertEquals(List.of(List.of("Incorrect levels", "1")), answer.rows());
        assertTrue(model.wordingFacts.get(0).contains("Trend: NOT_ENOUGH_DATA"));
    }

    @Test
    void aMissingOrInventedPackageIsAskedForNotGuessed() {
        for (String pkg : new String[] {null, "PKG-9"}) {
            model.route = route("STUCK", pkg, null, null);
            var answer = ask.ask(pm, "what is stuck?");
            assertTrue(answer.text().startsWith("Which package do you mean? Available: PKG-1, PKG-2"));
            assertEquals(List.of(), answer.rows());
        }
        assertEquals(List.of(), model.wordingFacts);
    }

    @Test
    void unsupportedAndUnknownIntentsGetTheFixedReply() {
        for (String route : new String[] {route("UNSUPPORTED", null, null, null),
                route("DROP_TABLE", "PKG-1", null, null)}) {
            model.route = route;
            var answer = ask.ask(pm, "Which engineers have the most overdue inspections?");
            assertEquals(AskService.UNSUPPORTED_TEXT, answer.text());
        }
        assertEquals(List.of(), model.wordingFacts);
    }

    @Test
    void contractorsAreRefusedBeforeAnyModelCall() {
        model.route = route("STUCK", "PKG-1", null, null);
        AppException e = assertThrows(AppException.class, () -> ask.ask(contractor, "stuck?"));
        assertEquals(403, e.status());
        assertEquals(List.of(), model.wordingFacts);
    }

    @Test
    void problemsWithTheModelAreReportedAs503() {
        model.on = false;
        assertEquals(503, assertThrows(AppException.class, () -> ask.ask(pm, "q")).status());
        model.on = true;
        model.routeFailure = "Gemini failed (HTTP 500).";
        assertEquals("Gemini failed (HTTP 500).",
                assertThrows(AppException.class, () -> ask.ask(pm, "q")).getMessage());
        model.routeFailure = null;
        model.route = "not json at all";
        AppException e = assertThrows(AppException.class, () -> ask.ask(pm, "q"));
        assertEquals(503, e.status());
        assertTrue(e.getMessage().contains("did not understand"));
    }

    @Test
    void emptyAndOversizedQuestionsAreRefused() {
        assertEquals(422, assertThrows(AppException.class, () -> ask.ask(pm, "  ")).status());
        assertEquals(422, assertThrows(AppException.class,
                () -> ask.ask(pm, "x".repeat(AskService.MAX_QUESTION + 1))).status());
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
        RevisionView r = raise(layer, from, to);
        r = rfis.schedule(engineer, r.id(), r.version(), clock.instant().atOffset(ZoneOffset.UTC));
        return rfis.inspect(engineer, r.id(), r.version());
    }

    private void approve(String layer, String from, String to) {
        RevisionView r = inspected(layer, from, to);
        rfis.approve(engineer, r.id(), r.version());
    }
}

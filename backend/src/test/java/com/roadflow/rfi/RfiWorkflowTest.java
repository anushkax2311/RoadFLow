package com.roadflow.rfi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.roadflow.chainage.Range;
import com.roadflow.chainage.Ranges;
import com.roadflow.db.JdbcDb;
import com.roadflow.error.AppException;
import com.roadflow.support.TestDatabase;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class RfiWorkflowTest {

    private TestDatabase database;
    private JdbcDb db;
    private RfiService service;
    private long contractor;
    private long otherContractor;
    private long engineer;
    private long engineer2;
    private long pm;

    @BeforeEach
    void setUp() {
        database = new TestDatabase();
        db = new JdbcDb(database);
        service = new RfiService(db, database, Clock.systemUTC());
        contractor = user("c1", "Contractor One", "CONTRACTOR");
        otherContractor = user("c2", "Contractor Two", "CONTRACTOR");
        engineer = user("e1", "Engineer One", "ENGINEER");
        engineer2 = user("e2", "Engineer Two", "ENGINEER");
        pm = user("pm", "Manager", "PM");
    }

    @AfterEach
    void tearDown() throws SQLException {
        database.close();
    }

    // --------------------------------------------------------------- panel scenario

    @Test
    void panelScenario() {
        approveGsbWithAGap();

        refused(422, "GSB not approved on 10+500 to 10+700",
                () -> raise("WMM", "10+000", "11+000"));
        assertEquals(0, count("rfi r JOIN layer l ON l.id = r.layer_id WHERE l.code = 'WMM'"),
                "a refused request must leave nothing behind");

        RevisionView wmm = inspected("WMM", "10+000", "10+500");
        PartialResult result = service.partlyApprove(engineer, wmm.id(), wmm.version(),
                "10+000", "10+300", "LEVELS", "Levels out beyond 10+300");

        assertEquals(Status.PARTLY_APPROVED, result.decided().status());
        assertEquals(300, approvedMetres("WMM"));
        assertEquals(1, result.newRevisions().size());
        RevisionView rest = result.newRevisions().get(0);
        assertEquals("PKG-1/WMM/0001/R1", rest.reference());
        assertEquals("10+300", rest.from());
        assertEquals("10+500", rest.to());
        assertEquals(Status.DRAFT, rest.status());

        // The rejected part can be corrected and submitted again.
        assertEquals(Status.SUBMITTED,
                service.submit(contractor, rest.id(), rest.version()).status());
    }

    @Test
    void twoEngineersApprovingAtOnceOnlyOneSucceeds() throws Exception {
        for (int i = 0; i < 5; i++) {
            String from = i + "+000";
            String to = i + "+500";
            RevisionView rfi = inspected("EMB", from, to);

            List<Object> results = together(
                    () -> service.approve(engineer, rfi.id(), rfi.version()),
                    () -> service.approve(engineer2, rfi.id(), rfi.version()));

            assertEquals(1, results.stream().filter(r -> r instanceof RevisionView).count());
            AppException loser = results.stream()
                    .filter(r -> r instanceof AppException)
                    .map(r -> (AppException) r)
                    .findFirst().orElseThrow();
            assertEquals(409, loser.status());
            assertTrue(loser.getMessage().contains("was changed by Engineer"), loser.getMessage());
            assertTrue(loser.getMessage().contains("now Approved"), loser.getMessage());
        }
        assertEquals(5, count("approval"));
    }

    @Test
    void approveAgainstRejectAtOnceOnlyOneSucceeds() throws Exception {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");

        List<Object> results = together(
                () -> service.approve(engineer, rfi.id(), rfi.version()),
                () -> service.reject(engineer2, rfi.id(), rfi.version(), null, "Compaction"));

        assertEquals(1, results.stream().filter(r -> r instanceof RevisionView).count());
        Status status = service.get(engineer, rfi.id()).status();
        assertEquals(status == Status.APPROVED ? 1 : 0, count("approval"));
        assertEquals(status == Status.APPROVED ? 1 : 0, count("layer_claim"));
    }

    @Test
    void overlappingRequestsSubmittedAtOnceOnlyOneSucceeds() throws Exception {
        RevisionView a = raiseDraft("EMB", "0+000", "0+500");
        RevisionView b = raiseDraft("EMB", "0+400", "0+900");

        List<Object> results = together(
                () -> service.submit(contractor, a.id(), a.version()),
                () -> service.submit(contractor, b.id(), b.version()));

        assertEquals(1, results.stream().filter(r -> r instanceof RevisionView).count());
        assertTrue(results.stream().anyMatch(r -> r instanceof AppException e
                && e.status() == 422 && e.getMessage().startsWith("Overlaps")));
        assertEquals(1, count("layer_claim"));
    }

    // --------------------------------------------------------------- rules

    @Test
    void openAndApprovedRequestsMayTouchButNotOverlap() {
        raise("EMB", "1+000", "1+500");
        refused(422, "Overlaps PKG-1/EMB/0001 (1+000 to 1+500, Submitted)",
                () -> raise("EMB", "1+499", "1+800"));
        assertEquals("PKG-1/EMB/0002", raise("EMB", "1+500", "1+800").reference());
    }

    @Test
    void sameStretchIsAllowedInAnotherPackageOrLayer() {
        approved("EMB", "1+000", "1+500");
        service.create(contractor, "PKG-2", "EMB", "1+000", "1+500", true);
        assertEquals(Status.SUBMITTED, raise("SG", "1+000", "1+500").status());
    }

    @Test
    void anOpenRequestBelowIsNotEnough() {
        inspected("EMB", "0+000", "0+500");
        refused(422, "Embankment not approved on 0+000 to 0+500",
                () -> raise("SG", "0+000", "0+500"));
    }

    @Test
    void refusesRangesOutsideThePackageOrBackwards() {
        refused(422, "Range 19+900 to 20+100 is outside the package, which ends at 20+000",
                () -> raise("EMB", "19+900", "20+100"));
        refused(422, "Range start must be before its end", () -> raise("EMB", "5+000", "4+000"));
        assertEquals(0, count("rfi"));
    }

    @Test
    void rejectionFreesTheRoadAndRevisionKeepsTheNumber() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        RevisionView rejected =
                service.reject(engineer, rfi.id(), rfi.version(), "COMPACTION", "Low density");
        assertEquals(0, count("layer_claim"));

        RevisionView r1 = service.revise(contractor, rejected.id(), rejected.version());
        assertEquals("PKG-1/EMB/0001/R1", r1.reference());
        refused(409, "PKG-1/EMB/0001 has already been revised",
                () -> service.revise(contractor, rejected.id(), rejected.version()));
        assertEquals(Status.SUBMITTED, service.submit(contractor, r1.id(), r1.version()).status());
    }

    @Test
    void approvingTheMiddleCreatesTwoRevisions() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        PartialResult result = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "0+100", "0+300", null, "Ends not compacted");

        assertEquals(List.of("PKG-1/EMB/0001/R1", "PKG-1/EMB/0001/R2"),
                result.newRevisions().stream().map(RevisionView::reference).toList());
        for (RevisionView draft : result.newRevisions()) {
            service.submit(contractor, draft.id(), draft.version());
        }
        assertEquals(3, count("layer_claim"));
        assertEquals(200, approvedMetres("EMB"));
    }

    @Test
    void aRevisionCannotGrowBeyondTheStretchItCorrects() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        PartialResult result = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "0+000", "0+300", null, "Rest is soft");
        RevisionView draft = result.newRevisions().get(0);

        refused(422, "A revision must stay within the range it corrects: 0+300 to 0+500",
                () -> service.editDraft(contractor, draft.id(), draft.version(), "0+300", "0+900"));
        RevisionView edited =
                service.editDraft(contractor, draft.id(), draft.version(), "0+350", "0+500");
        assertEquals("0+350", edited.from());
        assertEquals(draft.version() + 1, edited.version());
    }

    @Test
    void rejectionNeedsAReason() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        refused(422, "Give a reason for the rejection",
                () -> service.reject(engineer, rfi.id(), rfi.version(), null, "  "));
    }

    // --------------------------------------------------------------- minimum length (variant D)

    @Test
    void shortRequestsAreAllowedUntilAMinimumIsSet() {
        assertEquals(Status.SUBMITTED, raise("EMB", "0+000", "0+010").status());
        minimumLength(100);
        refused(422, "An RFI must cover at least 100 m, and 1+000 to 1+099 is 99 m. A shorter "
                        + "RFI is allowed only if it fills a whole gap between approved stretches",
                () -> raise("EMB", "1+000", "1+099"));
        assertEquals(Status.SUBMITTED, raise("EMB", "1+000", "1+100").status());
    }

    @Test
    void aShortRequestMayFillAGapBetweenApprovedStretches() {
        approved("EMB", "1+000", "1+500");
        approved("EMB", "1+560", "2+000");
        minimumLength(100);
        assertEquals(Status.APPROVED, approved("EMB", "1+500", "1+560").status());
    }

    @Test
    void anOpenRequestBesideTheGapIsNotEnough() {
        approved("EMB", "1+000", "1+500");
        raise("EMB", "1+560", "2+000");
        minimumLength(100);
        assertThrows(AppException.class, () -> raise("EMB", "1+500", "1+560"));
    }

    @Test
    void aShortRejectedPieceCanStillBeResubmitted() {
        minimumLength(100);
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        RevisionView draft = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "0+000", "0+460", null, "End is soft").newRevisions().get(0);

        // Narrowing it further is a new short request.
        refused(422, "An RFI must cover at least 100 m, and 0+470 to 0+500 is 30 m. A shorter "
                        + "RFI is allowed only if it fills a whole gap between approved stretches",
                () -> service.editDraft(contractor, draft.id(), draft.version(),
                        "0+470", "0+500"));

        RevisionView r1 = advance(service.submit(contractor, draft.id(), draft.version()));
        r1 = service.reject(engineer, r1.id(), r1.version(), null, "Still soft");
        RevisionView r2 = service.revise(contractor, r1.id(), r1.version());
        assertEquals(Status.SUBMITTED, service.submit(contractor, r2.id(), r2.version()).status());
    }

    @Test
    void aDraftIsCheckedAgainWhenSubmitted() {
        RevisionView draft = raiseDraft("EMB", "0+000", "0+050");
        minimumLength(100);
        assertThrows(AppException.class,
                () -> service.submit(contractor, draft.id(), draft.version()));
        assertEquals(0, count("layer_claim"));
    }

    // --------------------------------------------------------------- realignment (variant C)

    @Test
    void theLayerRuleAndOverlapsFollowTheRoadNotTheLabels() {
        realign();
        approved("EMB", "14+000", "14+550 BK");
        approved("EMB", "14+500 AH", "15+000");

        refused(422, "Embankment not approved on 14+550 BK to 14+500 AH",
                () -> raise("SG", "14+400", "14+700"));
        // The same labels after the jump are different road, so this does not overlap.
        RevisionView after = raise("SG", "14+500 AH", "14+600 AH");
        RevisionView before = raise("SG", "14+450 BK", "14+550 BK");
        assertEquals("14+500 AH to 14+600 AH", after.from() + " to " + after.to());
        assertEquals("14+450 BK to 14+550 BK", before.from() + " to " + before.to());
        refused(422, "Overlaps PKG-1/SG/0002 (14+450 BK to 14+550 BK, Submitted)",
                () -> raise("SG", "14+500 BK", "14+550 BK"));
    }

    @Test
    void partialApprovalAndHistoryAcrossTheJumpUseChainage() {
        realign();
        RevisionView rfi = inspected("EMB", "14+500 BK", "14+500 AH");
        PartialResult result = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "14+500 BK", "14+450 AH", null, "Soft beyond the jump");

        assertEquals("14+600 BK", result.decided().approvedTo());
        RevisionView draft = result.newRevisions().get(0);
        assertEquals("14+450 AH to 14+500 AH", draft.from() + " to " + draft.to());
        assertEquals(100, approvedMetres("EMB"));

        service.editDraft(contractor, draft.id(), draft.version(), "14+460 AH", "14+500 AH");
        AuditEntry moved = service.history(pm, rfi.id()).stream()
                .filter(e -> e.field().equals("from_m")).findFirst().orElseThrow();
        assertEquals("14+450 AH>14+460 AH", moved.oldValue() + ">" + moved.newValue());
    }

    @Test
    void aRealignedPackageIsLongerButStillEndsAtTheSameChainage() {
        realign();
        raise("EMB", "19+900", "20+000");
        refused(422, "Range 19+900 to 20+001 is outside the package, which ends at 20+000",
                () -> raise("EMB", "19+900", "20+001"));
        assertThrows(AppException.class, () -> raise("EMB", "14+500", "14+700"));
    }

    // --------------------------------------------------------------- revocation (variant B)

    @Test
    void revokingFlagsEveryLayerAboveOnThatStretchOnly() {
        approved("EMB", "0+000", "1+000");
        RevisionView sg = approved("SG", "0+000", "0+500");
        RevisionView sgFar = approved("SG", "0+500", "1+000");
        RevisionView gsb = approved("GSB", "0+000", "0+500");
        RevisionView gsbFar = approved("GSB", "0+500", "1+000");
        RevisionView wmm = raise("WMM", "0+200", "0+400");

        RevisionView revoked = service.revoke(engineer, sg.id(), sg.version(), "Core failed");

        assertEquals(Status.REVOKED, revoked.status());
        assertEquals("Core failed", revoked.revocationNote());
        assertEquals("0+000 to 0+500", view(gsb).atRisk());
        assertEquals("0+200 to 0+400", view(wmm).atRisk(), "two layers up, still open");
        assertEquals(null, view(gsbFar).atRisk());
        assertEquals(null, view(sgFar).atRisk(), "the same layer is not above it");
        assertEquals(null, revoked.atRisk());
        assertEquals(Status.APPROVED, view(gsb).status(), "at risk is a flag, not a status");

        AuditEntry flag = service.history(pm, gsb.id()).stream()
                .filter(e -> e.field().equals("at_risk")).findFirst().orElseThrow();
        assertEquals("Engineer One", flag.who());
        assertEquals("0+000 to 0+500", flag.newValue());
    }

    @Test
    void nothingCanBeBuiltOrApprovedOnRoadAtRisk() {
        RevisionView emb = approved("EMB", "0+000", "0+500");
        approved("SG", "0+000", "0+500");
        RevisionView gsb = inspected("GSB", "0+000", "0+500");
        service.revoke(engineer, emb.id(), emb.version(), "Failed");

        refused(422, "Subgrade is at risk on 0+000 to 0+500 because a layer under it is no "
                        + "longer approved",
                () -> service.approve(engineer, gsb.id(), gsb.version()));
        refused(422, "Embankment not approved on 0+000 to 0+500",
                () -> raise("SG", "0+000", "0+500"));
    }

    @Test
    void redoingTheRevokedStretchClearsTheFlag() {
        RevisionView emb = approved("EMB", "0+000", "0+500");
        RevisionView sg = approved("SG", "0+000", "0+500");
        RevisionView revoked = service.revoke(engineer, emb.id(), emb.version(), "Failed");
        assertEquals(0, count("layer_claim c JOIN rfi r ON r.id = (SELECT rfi_id FROM "
                + "rfi_revision WHERE id = c.revision_id) WHERE r.id = " + emb.rfiId()));

        RevisionView r1 = service.revise(contractor, revoked.id(), revoked.version());
        assertEquals("PKG-1/EMB/0001/R1", r1.reference());
        assertEquals("Failed", r1.correctionReason());
        assertEquals(List.of(), view(revoked).allowedActions().stream()
                .filter(a -> a == Action.REVISE).toList());
        advance(service.submit(contractor, r1.id(), r1.version()));
        assertEquals("0+000 to 0+500", view(sg).atRisk(), "still open, not yet approved");
        r1 = view(r1);
        service.approve(engineer, r1.id(), r1.version());

        assertEquals(null, view(sg).atRisk());
        List<AuditEntry> flags = service.history(pm, sg.id()).stream()
                .filter(e -> e.field().equals("at_risk")).toList();
        assertEquals(2, flags.size());
        assertEquals(null, flags.get(1).newValue());
    }

    @Test
    void aPartlyApprovedRevisionRedoesOnlyTheRevokedStretch() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        PartialResult part = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "0+000", "0+300", null, "End is soft");
        RevisionView decided = part.decided();
        RevisionView revoked =
                service.revoke(engineer, decided.id(), decided.version(), "Failed");

        assertEquals(List.of(Action.REVISE),
                service.get(contractor, revoked.id()).allowedActions());
        RevisionView again = service.revise(contractor, revoked.id(), revoked.version());
        assertEquals("0+000 to 0+300", again.from() + " to " + again.to());
        assertEquals("Failed", again.correctionReason());
        assertEquals("End is soft", view(part.newRevisions().get(0)).correctionReason());
        refused(409, "PKG-1/EMB/0001 has already been revised",
                () -> service.revise(contractor, revoked.id(), revoked.version()));
    }

    @Test
    void redoingARevokedStretchCannotSpreadIntoThePieceRejectedEarlier() {
        RevisionView rfi = inspected("EMB", "0+000", "0+500");
        RevisionView decided = service.partlyApprove(engineer, rfi.id(), rfi.version(),
                "0+000", "0+300", null, "End is soft").decided();
        RevisionView revoked =
                service.revoke(engineer, decided.id(), decided.version(), "Failed");
        RevisionView again = service.revise(contractor, revoked.id(), revoked.version());

        refused(422, "A revision must stay within the range it corrects: 0+000 to 0+300",
                () -> service.editDraft(contractor, again.id(), again.version(),
                        "0+000", "0+350"));
        RevisionView narrowed = service.editDraft(contractor, again.id(), again.version(),
                "0+000", "0+200");
        assertEquals("0+300", service.editDraft(contractor, again.id(), narrowed.version(),
                "0+000", "0+300").to(), "it can grow back to the whole stretch");
        assertEquals(List.of(), service.get(contractor, revoked.id()).allowedActions());
    }

    @Test
    void revocationNeedsAnEngineerAReasonAndAnApproval() {
        RevisionView open = raise("EMB", "1+000", "1+500");
        RevisionView done = approved("EMB", "0+000", "0+500");
        refused(403, "Only the engineer role can revoke the approval of an RFI",
                () -> service.revoke(contractor, done.id(), done.version(), "x"));
        refused(422, "Give a reason for revoking the approval",
                () -> service.revoke(engineer, done.id(), done.version(), " "));
        refused(409, "Cannot revoke the approval of an RFI that is Submitted. It must be "
                        + "Approved or Partly approved",
                () -> service.revoke(engineer, open.id(), open.version(), "x"));
    }

    @Test
    void twoEngineersRevokingAtOnceOnlyOneSucceeds() throws Exception {
        RevisionView rfi = approved("EMB", "0+000", "0+500");
        List<Object> results = together(
                () -> service.revoke(engineer, rfi.id(), rfi.version(), "One"),
                () -> service.revoke(engineer2, rfi.id(), rfi.version(), "Two"));
        assertEquals(1, results.stream().filter(r -> r instanceof RevisionView).count());
        assertEquals(1, count("audit_log WHERE field = 'approval_revoked'"));
    }

    // --------------------------------------------------------------- curing time (variant A)

    @Test
    void theNextLayerWaitsForTheOneBelowToCure() {
        approved("EMB", "0+000", "0+500");
        curing("EMB", 24);
        AppException e = assertThrows(AppException.class, () -> raise("SG", "0+000", "0+500"));
        assertTrue(e.getMessage().startsWith("Embankment is still curing (24 hours after "
                + "approval): 0+000 to 0+500 until "), e.getMessage());
        assertThrows(AppException.class, () -> raiseDraft("SG", "0+000", "0+500"));

        approvedHoursAgo(25);
        assertEquals(Status.SUBMITTED, raise("SG", "0+000", "0+500").status());
    }

    @Test
    void eachLayerHasItsOwnWaitAndOtherLayersAreNotAffected() {
        curing("GSB", 24);
        approved("EMB", "0+000", "0+500");
        approved("SG", "0+000", "0+500"); // no wait on Embankment or Subgrade
        approved("GSB", "0+000", "0+500");
        assertThrows(AppException.class, () -> raise("WMM", "0+000", "0+500"));
    }

    @Test
    void aMissingLayerIsReportedBeforeCuring() {
        approved("EMB", "0+000", "0+500");
        curing("EMB", 24);
        refused(422, "Embankment not approved on 0+500 to 0+600",
                () -> raise("SG", "0+000", "0+600"));
    }

    @Test
    void aRequestMadeBeforeTheWaitWasSetCanStillBeApproved() {
        approved("EMB", "0+000", "0+500");
        RevisionView sg = inspected("SG", "0+000", "0+500");
        curing("EMB", 24);
        assertEquals(Status.APPROVED,
                service.approve(engineer, sg.id(), sg.version()).status());
    }

    // --------------------------------------------------------------- state and roles

    @Test
    void wrongRoleWrongOwnerAndWrongStateAreRefused() {
        RevisionView rfi = raise("EMB", "0+000", "0+500");

        refused(403, "Only the engineer role can schedule an RFI",
                () -> service.schedule(contractor, rfi.id(), rfi.version(), OffsetDateTime.now()));
        refused(403, "Only the contractor role can raise an RFI",
                () -> service.create(engineer, "PKG-1", "EMB", "5+000", "5+500", true));
        refused(403, "This RFI belongs to another contractor",
                () -> service.get(otherContractor, rfi.id()));
        refused(409, "Cannot approve an RFI that is Submitted. It must be Inspected",
                () -> service.approve(engineer, rfi.id(), rfi.version()));
        refused(403, "Only the engineer role can approve an RFI",
                () -> service.approve(pm, rfi.id(), rfi.version()));
        assertEquals(Status.SUBMITTED, service.get(pm, rfi.id()).status());
    }

    @Test
    void anotherContractorCannotSubmitOrSeeTheDraft() {
        RevisionView draft = raiseDraft("EMB", "0+000", "0+500");
        refused(403, "This RFI belongs to another contractor",
                () -> service.submit(otherContractor, draft.id(), draft.version()));
        assertEquals(List.of(), service.list(otherContractor, null, null));
        assertEquals(1, service.list(contractor, "PKG-1", Status.DRAFT).size());
    }

    @Test
    void deactivatedUsersAreRefused() {
        db.update("UPDATE app_user SET active = false WHERE id = ?", contractor);
        refused(401, "This account is not active", () -> raise("EMB", "0+000", "0+500"));
    }

    @Test
    void allowedActionsFollowRoleAndStatus() {
        RevisionView rfi = raise("EMB", "0+000", "0+500");
        assertEquals(List.of(), rfi.allowedActions());
        assertEquals(List.of(Action.SCHEDULE), service.get(engineer, rfi.id()).allowedActions());
    }

    // --------------------------------------------------------------- audit

    @Test
    void everyChangeIsAudited() {
        RevisionView rfi = approved("EMB", "0+000", "0+500");
        List<AuditEntry> trail = service.history(pm, rfi.id());

        assertEquals(
                List.of("null>DRAFT", "DRAFT>SUBMITTED", "SUBMITTED>SCHEDULED",
                        "SCHEDULED>INSPECTED", "INSPECTED>APPROVED"),
                trail.stream()
                        .filter(e -> e.field().equals("status"))
                        .map(e -> e.oldValue() + ">" + e.newValue())
                        .toList());
        AuditEntry approval = trail.stream()
                .filter(e -> e.field().equals("approved_range"))
                .findFirst().orElseThrow();
        assertEquals("Engineer One", approval.who());
        assertEquals("0+000 to 0+500", approval.newValue());
        assertTrue(trail.stream().anyMatch(e -> e.field().equals("scheduled_for")));
    }

    // --------------------------------------------------------------- helpers

    private long user(String username, String name, String role) {
        return db.queryOne("INSERT INTO app_user (username, full_name, password_hash, role) "
                        + "VALUES (?, ?, 'x', ?) RETURNING id",
                row -> row.getLong("id"), username, name, role).orElseThrow();
    }

    private RevisionView raise(String layer, String from, String to) {
        return service.create(contractor, "PKG-1", layer, from, to, true);
    }

    private RevisionView raiseDraft(String layer, String from, String to) {
        return service.create(contractor, "PKG-1", layer, from, to, false);
    }

    /** On PKG-1 the chainage jumps from 14+600 back to 14+450. */
    private void realign() {
        db.update("UPDATE road_package SET realign_at_m = 14600, realign_to_m = 14450, "
                + "length_m = 20150 WHERE code = 'PKG-1'");
    }

    private RevisionView view(RevisionView revision) {
        return service.get(engineer, revision.id());
    }

    private void curing(String layer, int hours) {
        db.update("INSERT INTO curing_time (layer_id, wait_hours) "
                + "SELECT id, ? FROM layer WHERE code = ?", hours, layer);
    }

    private void approvedHoursAgo(int hours) {
        db.update("UPDATE approval SET approved_at = now() - make_interval(hours => ?)", hours);
    }

    private void minimumLength(int metres) {
        db.update("UPDATE rule_setting SET min_length_m = ?", metres);
    }

    private RevisionView inspected(String layer, String from, String to) {
        return advance(raise(layer, from, to));
    }

    private RevisionView advance(RevisionView r) {
        r = service.schedule(engineer, r.id(), r.version(), OffsetDateTime.now().plusDays(1));
        return service.inspect(engineer, r.id(), r.version());
    }

    private RevisionView approved(String layer, String from, String to) {
        RevisionView r = inspected(layer, from, to);
        return service.approve(engineer, r.id(), r.version());
    }

    private void approveGsbWithAGap() {
        approved("EMB", "9+000", "12+000");
        approved("SG", "9+000", "12+000");
        approved("GSB", "10+000", "10+500");
        approved("GSB", "10+700", "11+000");
    }

    private int approvedMetres(String layer) {
        return Ranges.coveredMetres(db.query("""
                        SELECT a.from_m, a.to_m FROM approval a
                        JOIN rfi_revision v ON v.id = a.revision_id
                        JOIN rfi r ON r.id = v.rfi_id
                        JOIN layer l ON l.id = r.layer_id
                        WHERE l.code = ?
                        """,
                row -> new Range(row.getInt("from_m"), row.getInt("to_m")), layer));
    }

    private int count(String from) {
        return db.queryOne("SELECT count(*) AS n FROM " + from, row -> row.getInt("n"))
                .orElseThrow();
    }

    private static void refused(int status, String message, Executable action) {
        AppException e = assertThrows(AppException.class, action);
        assertEquals(message, e.getMessage());
        assertEquals(status, e.status());
    }

    /** Starts both calls at the same moment and returns each result or exception. */
    private static List<Object> together(Callable<?> first, Callable<?> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier start = new CyclicBarrier(2);
            List<Future<?>> futures = new ArrayList<>();
            for (Callable<?> call : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            List<Object> results = new ArrayList<>();
            for (Future<?> future : futures) {
                try {
                    results.add(future.get(30, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}

package com.roadflow.rfi;

import com.roadflow.chainage.Alignment;
import com.roadflow.chainage.CuringRule;
import com.roadflow.chainage.LayerRule;
import com.roadflow.chainage.MinimumLength;
import com.roadflow.chainage.PartialApproval;
import com.roadflow.chainage.Range;
import com.roadflow.chainage.Ranges;
import com.roadflow.chainage.Soundness;
import com.roadflow.db.Db;
import com.roadflow.db.Transactions;
import com.roadflow.error.AppException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Every change to an RFI goes through here. Each change runs in one transaction that first locks
 * the package row, so changes within a package happen one at a time.
 */
public class RfiService {

    private static final String SELECT_REVISION = """
            SELECT v.id, v.rfi_id, v.rev_no, v.parent_revision_id, v.from_m, v.to_m, v.status,
                   v.version, v.submitted_at, v.scheduled_for, v.inspected_at, v.decided_at,
                   v.rejection_category, v.rejection_note,
                   r.number, r.package_id, r.layer_id, r.contractor_id,
                   p.code AS package_code, p.length_m, p.realign_at_m, p.realign_to_m,
                   l.code AS layer_code, l.seq,
                   u.full_name AS contractor_name,
                   a.from_m AS approved_from, a.to_m AS approved_to, a.revoked_at, a.revoke_note,
                   -- A revoked revision may already have drafts for pieces rejected earlier,
                   -- so only a draft inside the revoked stretch counts as revising it.
                   EXISTS (SELECT 1 FROM rfi_revision c WHERE c.parent_revision_id = v.id
                           AND (v.status <> 'REVOKED'
                                OR (c.from_m >= a.from_m AND c.to_m <= a.to_m))) AS revised
            FROM rfi_revision v
            JOIN rfi r ON r.id = v.rfi_id
            JOIN road_package p ON p.id = r.package_id
            JOIN layer l ON l.id = r.layer_id
            JOIN app_user u ON u.id = r.contractor_id
            LEFT JOIN approval a ON a.revision_id = v.id
            """;

    private record Revision(
            long id, long rfiId, int revNo, Long parentId, Range range, Status status, long version,
            Instant submittedAt, Instant scheduledFor, Instant inspectedAt, Instant decidedAt,
            String rejectionCategory, String rejectionNote, int number, long packageId,
            long layerId, long contractorId, String packageCode, int packageLength,
            String layerCode, int layerSeq, String contractorName, Range approval,
            Instant revokedAt, String revokeNote, boolean revised, Alignment road) {

        /** The approved stretch, unless the approval has been revoked. */
        Range approved() {
            return revokedAt == null ? approval : null;
        }

        String reference() {
            String base = "%s/%s/%04d".formatted(packageCode, layerCode, number);
            return revNo == 0 ? base : base + "/R" + revNo;
        }
    }

    private record Package(long id, String code, int length, Alignment road) {}

    private record Layer(long id, String code, int seq) {}

    private final Db db;
    private final Transactions tx;
    private final Clock clock;

    public RfiService(Db db, Transactions tx, Clock clock) {
        this.db = db;
        this.tx = tx;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- reading

    public Actor actor(long userId) {
        return db.queryOne(
                        "SELECT id, full_name, role FROM app_user WHERE id = ? AND active",
                        row -> new Actor(row.getLong("id"), row.getString("full_name"),
                                Role.valueOf(row.getString("role"))),
                        userId)
                .orElseThrow(() -> AppException.unauthorized("This account is not active"));
    }

    public RevisionView get(long actorId, long revisionId) {
        Actor actor = actor(actorId);
        Revision revision = load(revisionId);
        requireVisible(actor, revision);
        return view(actor, revision);
    }

    /** Contractors see only their own RFIs. Both filters are optional. */
    public List<RevisionView> list(long actorId, String packageCode, Status status) {
        Actor actor = actor(actorId);
        StringBuilder sql = new StringBuilder(SELECT_REVISION).append(" WHERE true");
        List<Object> args = new ArrayList<>();
        if (actor.role() == Role.CONTRACTOR) {
            sql.append(" AND r.contractor_id = ?");
            args.add(actor.id());
        }
        if (packageCode != null) {
            sql.append(" AND p.code = ?");
            args.add(packageCode);
        }
        if (status != null) {
            sql.append(" AND v.status = ?");
            args.add(status.name());
        }
        sql.append(" ORDER BY p.code, l.seq, r.number, v.rev_no");
        Map<Long, Map<Long, String>> risks = new HashMap<>(); // worked out once per package
        return db.query(sql.toString(), RfiService::mapRevision, args.toArray()).stream()
                .map(revision -> view(actor, revision,
                        risks.computeIfAbsent(revision.packageId(), this::risks)))
                .toList();
    }

    /** The audit trail of every revision under the same RFI number. */
    public List<AuditEntry> history(long actorId, long revisionId) {
        Actor actor = actor(actorId);
        Revision revision = load(revisionId);
        requireVisible(actor, revision);
        Alignment road = revision.road();
        return db.query("""
                        SELECT a.entity_id, u.full_name, a.field, a.old_value, a.new_value, a.at
                        FROM audit_log a
                        JOIN app_user u ON u.id = a.actor_id
                        JOIN rfi_revision v ON v.id = a.entity_id
                        WHERE a.entity_type = 'RFI_REVISION' AND v.rfi_id = ?
                        ORDER BY a.id
                        """,
                row -> {
                    String field = row.getString("field");
                    return new AuditEntry(row.getLong("entity_id"), row.getString("full_name"),
                            field, readable(road, field, row.getString("old_value")),
                            readable(road, field, row.getString("new_value")),
                            instant(row, "at"));
                },
                revision.rfiId());
    }

    /** Positions are stored in metres of road, but people read chainage. */
    private static String readable(Alignment road, String field, String value) {
        if (value == null) {
            return null;
        }
        return switch (field) {
            case "from_m" -> road.start(Integer.parseInt(value));
            case "to_m" -> road.end(Integer.parseInt(value));
            default -> value;
        };
    }

    // ---------------------------------------------------------------- contractor

    /** Creates a draft, and submits it in the same transaction if {@code submit} is set. */
    public RevisionView create(long actorId, String packageCode, String layerCode,
            String from, String to, boolean submit) {
        return tx.run(() -> {
            Actor actor = actor(actorId);
            if (actor.role() != Role.CONTRACTOR) {
                throw AppException.forbidden("Only the contractor role can raise an RFI");
            }
            Package pkg = db.queryOne(
                            // The lock also makes RFI numbering safe.
                            "SELECT id, code, length_m, realign_at_m, realign_to_m "
                                    + "FROM road_package WHERE code = ? FOR UPDATE",
                            row -> new Package(row.getLong("id"), row.getString("code"),
                                    row.getInt("length_m"), Alignment.read(row)),
                            packageCode)
                    .orElseThrow(() -> AppException.notFound("Unknown package " + packageCode));
            Range range = checked(() -> pkg.road().parse(from, to));
            Layer layer = db.queryOne(
                            "SELECT id, code, seq FROM layer WHERE code = ?",
                            row -> new Layer(row.getLong("id"), row.getString("code"),
                                    row.getInt("seq")),
                            layerCode)
                    .orElseThrow(() -> AppException.notFound("Unknown layer " + layerCode));
            checkRules(pkg.road(), pkg.id(), pkg.length(), layer.seq(), layer.id(), range,
                    0, false);

            int number = db.queryOne(
                            "SELECT COALESCE(MAX(number), 0) + 1 AS n FROM rfi "
                                    + "WHERE package_id = ? AND layer_id = ?",
                            row -> row.getInt("n"), pkg.id(), layer.id())
                    .orElseThrow();
            long rfiId = db.queryOne(
                            "INSERT INTO rfi (package_id, layer_id, number, contractor_id, created_at) "
                                    + "VALUES (?, ?, ?, ?, ?) RETURNING id",
                            row -> row.getLong("id"),
                            pkg.id(), layer.id(), number, actor.id(), clock.instant())
                    .orElseThrow();
            long revisionId = insertDraft(actor, rfiId, 0, null, range, pkg.road());
            if (submit) {
                doSubmit(actor, load(revisionId));
            }
            return view(actor, load(revisionId));
        });
    }

    public RevisionView editDraft(long actorId, long revisionId, long version,
            String from, String to) {
        return locked(actorId, revisionId, version, Role.CONTRACTOR, (actor, revision) -> {
            if (revision.status() != Status.DRAFT) {
                throw AppException.conflict("Only a draft can be edited. This RFI is "
                        + revision.status().label());
            }
            Range range = checked(() -> revision.road().parse(from, to));
            if (revision.parentId() != null) {
                Range original = correctedStretch(revision);
                if (!original.contains(range)) {
                    throw AppException.rule(
                            "A revision must stay within the range it corrects: "
                                    + revision.road().format(original));
                }
            }
            checkRules(revision.road(), revision.packageId(), revision.packageLength(),
                    revision.layerSeq(), revision.layerId(), range, revision.id(),
                    isRejectedPiece(revision, range));
            Map<String, Object> changes = new LinkedHashMap<>();
            changes.put("from_m", range.from());
            changes.put("to_m", range.to());
            save(actor, revision, changes);
            return view(actor, load(revisionId));
        });
    }

    public RevisionView submit(long actorId, long revisionId, long version) {
        return act(actorId, revisionId, version, Action.SUBMIT, (actor, revision) -> {
            doSubmit(actor, revision);
            return view(actor, load(revisionId));
        });
    }

    /** Starts the next revision of a rejected RFI, under the same number. */
    public RevisionView revise(long actorId, long revisionId, long version) {
        return act(actorId, revisionId, version, Action.REVISE, (actor, revision) -> {
            if (revision.revised()) {
                throw AppException.conflict(revision.reference() + " has already been revised");
            }
            // After a revocation, only the revoked stretch needs doing again.
            Range again = revision.status() == Status.REVOKED
                    ? revision.approval() : revision.range();
            long next = insertDraft(actor, revision.rfiId(), nextRevNo(revision.rfiId()),
                    revision.id(), again, revision.road());
            auditRisk(actor, next, null, risks(revision.packageId()).get(next));
            return view(actor, load(next));
        });
    }

    // ---------------------------------------------------------------- engineer

    public RevisionView schedule(long actorId, long revisionId, long version, OffsetDateTime when) {
        return act(actorId, revisionId, version, Action.SCHEDULE, (actor, revision) -> {
            if (when == null) {
                throw AppException.rule("Choose the inspection date and time");
            }
            Map<String, Object> changes = statusChange(Action.SCHEDULE);
            changes.put("scheduled_for", when);
            save(actor, revision, changes);
            return view(actor, load(revisionId));
        });
    }

    public RevisionView inspect(long actorId, long revisionId, long version) {
        return act(actorId, revisionId, version, Action.INSPECT, (actor, revision) -> {
            Map<String, Object> changes = statusChange(Action.INSPECT);
            changes.put("inspected_at", clock.instant());
            save(actor, revision, changes);
            return view(actor, load(revisionId));
        });
    }

    public RevisionView approve(long actorId, long revisionId, long version) {
        return act(actorId, revisionId, version, Action.APPROVE, (actor, revision) -> {
            // Checked again: the layer below may have changed since submission.
            checkLayerBelow(revision.road(), revision.packageId(), revision.layerSeq(),
                    revision.range());
            Instant now = clock.instant();
            Map<Long, String> before = risks(revision.packageId());
            recordApproval(actor, revision, revision.range(), now);
            save(actor, revision, decision(Action.APPROVE, actor, now));
            auditRiskChanges(actor, revision.packageId(), before);
            return view(actor, load(revisionId));
        });
    }

    public RevisionView reject(long actorId, long revisionId, long version,
            String category, String note) {
        return act(actorId, revisionId, version, Action.REJECT, (actor, revision) -> {
            requireNote(note);
            Map<String, Object> changes = decision(Action.REJECT, actor, clock.instant());
            changes.put("rejection_category", category);
            changes.put("rejection_note", note.trim());
            save(actor, revision, changes);
            db.update("DELETE FROM layer_claim WHERE revision_id = ?", revision.id());
            return view(actor, load(revisionId));
        });
    }

    /** Approves one continuous stretch; every rejected piece becomes a new draft revision. */
    public PartialResult partlyApprove(long actorId, long revisionId, long version,
            String from, String to, String category, String note) {
        return act(actorId, revisionId, version, Action.PARTLY_APPROVE, (actor, revision) -> {
            requireNote(note);
            Alignment road = revision.road();
            PartialApproval split = checked(() -> PartialApproval.split(
                    revision.range(), road.parse(from, to), road));
            checkLayerBelow(road, revision.packageId(), revision.layerSeq(), split.approved());

            Instant now = clock.instant();
            Map<Long, String> before = risks(revision.packageId());
            recordApproval(actor, revision, split.approved(), now);
            Map<String, Object> changes = decision(Action.PARTLY_APPROVE, actor, now);
            changes.put("rejection_category", category);
            changes.put("rejection_note", note.trim());
            save(actor, revision, changes);
            // Keep only the approved road claimed, so the rest can be resubmitted.
            db.update("UPDATE layer_claim SET span = int4range(?, ?) WHERE revision_id = ?",
                    split.approved().from(), split.approved().to(), revision.id());

            List<RevisionView> drafts = new ArrayList<>();
            for (Range rejected : split.rejected()) {
                long id = insertDraft(actor, revision.rfiId(), nextRevNo(revision.rfiId()),
                        revision.id(), rejected, road);
                drafts.add(view(actor, load(id)));
            }
            auditRiskChanges(actor, revision.packageId(), before);
            return new PartialResult(view(actor, load(revisionId)), drafts);
        });
    }

    /**
     * Withdraws an approval. The road becomes free to be done again, and every RFI on a layer
     * above that stretch is at risk until it is. The original decision stays on record.
     */
    public RevisionView revoke(long actorId, long revisionId, long version, String note) {
        return act(actorId, revisionId, version, Action.REVOKE, (actor, revision) -> {
            if (note == null || note.isBlank()) {
                throw AppException.rule("Give a reason for revoking the approval");
            }
            Map<Long, String> before = risks(revision.packageId());
            db.update("UPDATE approval SET revoked_at = ?, revoked_by = ?, revoke_note = ? "
                            + "WHERE revision_id = ?",
                    clock.instant(), actor.id(), note.trim(), revision.id());
            audit(actor, revision.id(), "approval_revoked",
                    revision.road().format(revision.approval()), note.trim());
            save(actor, revision, statusChange(Action.REVOKE));
            db.update("DELETE FROM layer_claim WHERE revision_id = ?", revision.id());
            auditRiskChanges(actor, revision.packageId(), before);
            return view(actor, load(revisionId));
        });
    }

    // ---------------------------------------------------------------- shared steps

    private <T> T act(long actorId, long revisionId, long version, Action action,
            BiFunction<Actor, Revision, T> body) {
        return tx.run(() -> {
            action.requireRole(actor(actorId).role());
            return lockedInTx(actorId, revisionId, version, (actor, revision) -> {
                action.requireStatus(revision.status());
                return body.apply(actor, revision);
            });
        });
    }

    private <T> T locked(long actorId, long revisionId, long version, Role role,
            BiFunction<Actor, Revision, T> body) {
        return tx.run(() -> {
            if (actor(actorId).role() != role) {
                throw AppException.forbidden(
                        "Only the " + role.name().toLowerCase() + " role can do this");
            }
            return lockedInTx(actorId, revisionId, version, body);
        });
    }

    private <T> T lockedInTx(long actorId, long revisionId, long version,
            BiFunction<Actor, Revision, T> body) {
        Actor actor = actor(actorId);
        db.queryOne("""
                        SELECT p.id FROM road_package p
                        JOIN rfi r ON r.package_id = p.id
                        JOIN rfi_revision v ON v.rfi_id = r.id
                        WHERE v.id = ? FOR UPDATE OF p
                        """, row -> row.getLong("id"), revisionId)
                .orElseThrow(() -> AppException.notFound("RFI not found"));
        // Read only after the lock, so this sees what the previous holder committed.
        Revision revision = load(revisionId);
        requireVisible(actor, revision);
        if (revision.version() != version) {
            throw stale(revision);
        }
        return body.apply(actor, revision);
    }

    private void doSubmit(Actor actor, Revision revision) {
        checkRules(revision.road(), revision.packageId(), revision.packageLength(),
                revision.layerSeq(), revision.layerId(), revision.range(), revision.id(),
                isRejectedPiece(revision, revision.range()));
        db.update("INSERT INTO layer_claim (revision_id, package_id, layer_id, span) "
                        + "VALUES (?, ?, ?, int4range(?, ?))",
                revision.id(), revision.packageId(), revision.layerId(),
                revision.range().from(), revision.range().to());
        Map<String, Object> changes = statusChange(Action.SUBMIT);
        changes.put("submitted_at", clock.instant());
        save(actor, revision, changes);
    }

    /**
     * The stretch this revision exists to correct. Where only part of the earlier revision was
     * approved, that is the one piece (rejected, or approved and later revoked) holding this
     * revision, so two revisions of it can never grow into each other.
     */
    private Range correctedStretch(Revision revision) {
        Revision parent = load(revision.parentId());
        if (parent.approval() == null) {
            return parent.range();
        }
        List<Range> pieces = new ArrayList<>(
                Ranges.gaps(parent.range(), List.of(parent.approval())));
        pieces.add(parent.approval());
        return pieces.stream()
                .filter(piece -> piece.contains(revision.range()))
                .findFirst()
                .orElse(parent.range());
    }

    /**
     * Whether the range is exactly what an earlier revision had rejected. Such a piece may be
     * shorter than the minimum length, or it could never be corrected.
     */
    private boolean isRejectedPiece(Revision revision, Range range) {
        if (revision.parentId() == null) {
            return false;
        }
        Revision parent = load(revision.parentId());
        return switch (parent.status()) {
            case REJECTED -> range.equals(parent.range());
            case PARTLY_APPROVED ->
                    Ranges.gaps(parent.range(), List.of(parent.approval())).contains(range);
            case REVOKED -> range.equals(parent.approval())
                    || Ranges.gaps(parent.range(), List.of(parent.approval())).contains(range);
            default -> false;
        };
    }

    private void checkRules(Alignment road, long packageId, int packageLength, int layerSeq,
            long layerId, Range range, long ownRevisionId, boolean mayBeShort) {
        if (range.to() > packageLength) {
            throw AppException.rule("Range " + road.format(range)
                    + " is outside the package, which ends at " + road.end(packageLength));
        }
        if (!mayBeShort) {
            int minimum = db.queryOne("SELECT min_length_m FROM rule_setting",
                    row -> row.getInt("min_length_m")).orElseThrow();
            MinimumLength.violation(minimum, range, approvedRanges(packageId, layerId), road)
                    .ifPresent(message -> {
                        throw AppException.rule(message);
                    });
        }
        checkLayerBelow(road, packageId, layerSeq, range);
        checkCuring(road, packageId, layerSeq, range);

        List<String> clashes = db.query("""
                        SELECT c.revision_id FROM layer_claim c
                        WHERE c.package_id = ? AND c.layer_id = ?
                          AND c.span && int4range(?, ?) AND c.revision_id <> ?
                        ORDER BY lower(c.span)
                        """,
                        row -> row.getLong("revision_id"),
                        packageId, layerId, range.from(), range.to(), ownRevisionId)
                .stream()
                .map(this::load)
                .map(other -> {
                    Range held = other.approved() != null ? other.approved() : other.range();
                    return other.reference() + " (" + road.format(held) + ", "
                            + other.status().label() + ")";
                })
                .toList();
        if (!clashes.isEmpty()) {
            throw AppException.rule("Overlaps " + String.join(", ", clashes));
        }
    }

    private record Below(long id, String name) {}

    private Optional<Below> layerBelow(int layerSeq) {
        return db.queryOne(
                "SELECT id, name FROM layer WHERE seq < ? ORDER BY seq DESC LIMIT 1",
                row -> new Below(row.getLong("id"), row.getString("name")), layerSeq);
    }

    /** Applies to requests only; it is not checked again when the engineer approves. */
    private void checkCuring(Alignment road, long packageId, int layerSeq, Range range) {
        var below = layerBelow(layerSeq);
        if (below.isEmpty()) {
            return;
        }
        var hours = db.queryOne("SELECT wait_hours FROM curing_time WHERE layer_id = ?",
                row -> row.getInt("wait_hours"), below.get().id());
        if (hours.isEmpty()) {
            return;
        }
        List<CuringRule.Approved> approved = db.query("""
                        SELECT a.from_m, a.to_m, a.approved_at FROM approval a
                        JOIN rfi_revision v ON v.id = a.revision_id
                        JOIN rfi r ON r.id = v.rfi_id
                        WHERE r.package_id = ? AND r.layer_id = ? AND a.revoked_at IS NULL
                        """,
                row -> new CuringRule.Approved(
                        new Range(row.getInt("from_m"), row.getInt("to_m")),
                        instant(row, "approved_at")),
                packageId, below.get().id());
        CuringRule.violation(below.get().name(), range, approved,
                        Duration.ofHours(hours.get()), clock.instant(), road)
                .ifPresent(message -> {
                    throw AppException.rule(message);
                });
    }

    private void checkLayerBelow(Alignment road, long packageId, int layerSeq, Range range) {
        var below = layerBelow(layerSeq);
        if (below.isEmpty()) {
            return; // bottom layer
        }
        LayerRule.violation(below.get().name(), range,
                approvedRanges(packageId, below.get().id()), road).ifPresent(message -> {
                    throw AppException.rule(message);
                });
        // Approved is not enough if something further down has been revoked.
        List<Range> unsound = Ranges.gaps(range, soundByLayer(packageId).get(below.get().id()));
        if (!unsound.isEmpty()) {
            throw AppException.rule(below.get().name() + " is at risk on " + join(road, unsound)
                    + " because a layer under it is no longer approved");
        }
    }

    /** The sound stretches of every layer in a package, by layer id, bottom layer first. */
    private LinkedHashMap<Long, List<Range>> soundByLayer(long packageId) {
        List<Long> layers = db.query("SELECT id FROM layer ORDER BY seq",
                row -> row.getLong("id"));
        List<List<Range>> sound = Soundness.of(
                layers.stream().map(layer -> approvedRanges(packageId, layer)).toList());
        LinkedHashMap<Long, List<Range>> out = new LinkedHashMap<>();
        for (int i = 0; i < layers.size(); i++) {
            out.put(layers.get(i), sound.get(i));
        }
        return out;
    }

    /**
     * The open or approved revisions standing on road that the layers below no longer support:
     * revision id to the stretches concerned.
     */
    private Map<Long, String> risks(long packageId) {
        LinkedHashMap<Long, List<Range>> sound = soundByLayer(packageId);
        Map<Long, List<Range>> supportFor = new HashMap<>(); // layer id to sound road below it
        List<Range> below = null;
        for (var layer : sound.entrySet()) {
            if (below != null) {
                supportFor.put(layer.getKey(), below);
            }
            below = layer.getValue();
        }
        Map<Long, String> out = new LinkedHashMap<>();
        db.query(SELECT_REVISION + " WHERE r.package_id = ? "
                        + "AND v.status NOT IN ('REJECTED', 'REVOKED') ORDER BY v.id",
                RfiService::mapRevision, packageId)
                .forEach(revision -> {
                    List<Range> support = supportFor.get(revision.layerId());
                    if (support == null) {
                        return; // bottom layer
                    }
                    Range stands = revision.approved() != null
                            ? revision.approved() : revision.range();
                    List<Range> unsupported = Ranges.gaps(stands, support);
                    if (!unsupported.isEmpty()) {
                        out.put(revision.id(), join(revision.road(), unsupported));
                    }
                });
        return out;
    }

    private void auditRiskChanges(Actor actor, long packageId, Map<Long, String> before) {
        Map<Long, String> after = risks(packageId);
        TreeSet<Long> ids = new TreeSet<>(before.keySet());
        ids.addAll(after.keySet());
        ids.forEach(id -> auditRisk(actor, id, before.get(id), after.get(id)));
    }

    private void auditRisk(Actor actor, long revisionId, String before, String after) {
        if (!Objects.equals(before, after)) {
            audit(actor, revisionId, "at_risk", before, after);
        }
    }

    private static String join(Alignment road, List<Range> ranges) {
        return ranges.stream().map(road::format).collect(Collectors.joining(", "));
    }

    private List<Range> approvedRanges(long packageId, long layerId) {
        return db.query("""
                        SELECT a.from_m, a.to_m FROM approval a
                        JOIN rfi_revision v ON v.id = a.revision_id
                        JOIN rfi r ON r.id = v.rfi_id
                        WHERE r.package_id = ? AND r.layer_id = ? AND a.revoked_at IS NULL
                        """,
                row -> new Range(row.getInt("from_m"), row.getInt("to_m")),
                packageId, layerId);
    }

    private long insertDraft(Actor actor, long rfiId, int revNo, Long parentId, Range range,
            Alignment road) {
        long id = db.queryOne(
                        "INSERT INTO rfi_revision (rfi_id, rev_no, parent_revision_id, from_m, to_m) "
                                + "VALUES (?, ?, ?, ?, ?) RETURNING id",
                        row -> row.getLong("id"),
                        rfiId, revNo, parentId, range.from(), range.to())
                .orElseThrow();
        audit(actor, id, "status", null, Status.DRAFT.name());
        audit(actor, id, "range", null, road.format(range));
        return id;
    }

    private int nextRevNo(long rfiId) {
        return db.queryOne("SELECT MAX(rev_no) + 1 AS n FROM rfi_revision WHERE rfi_id = ?",
                        row -> row.getInt("n"), rfiId)
                .orElseThrow();
    }

    private void recordApproval(Actor actor, Revision revision, Range range, Instant at) {
        db.update("INSERT INTO approval (revision_id, from_m, to_m, approved_by, approved_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                revision.id(), range.from(), range.to(), actor.id(), at);
        audit(actor, revision.id(), "approved_range", null, revision.road().format(range));
    }

    /**
     * Updates a revision, bumps its version and audits each column that changed.
     * Column names come only from this class, never from a request.
     */
    private void save(Actor actor, Revision revision, Map<String, Object> changes) {
        List<String> columns = List.copyOf(changes.keySet());
        List<String> before = columns.stream().map(c -> read(revision.id(), c)).toList();

        StringBuilder sql = new StringBuilder("UPDATE rfi_revision SET ");
        columns.forEach(c -> sql.append(c).append(" = ?, "));
        sql.append("version = version + 1 WHERE id = ? AND version = ?");
        Object[] args = Arrays.copyOf(changes.values().toArray(), columns.size() + 2);
        args[columns.size()] = revision.id();
        args[columns.size() + 1] = revision.version();
        if (db.update(sql.toString(), args) != 1) {
            throw stale(load(revision.id()));
        }

        for (int i = 0; i < columns.size(); i++) {
            String after = read(revision.id(), columns.get(i));
            if (!Objects.equals(before.get(i), after)) {
                audit(actor, revision.id(), columns.get(i), before.get(i), after);
            }
        }
    }

    private String read(long revisionId, String column) {
        // A list holds the value because it may be null.
        return db.query("SELECT " + column + "::text AS value FROM rfi_revision WHERE id = ?",
                row -> row.getString("value"), revisionId).get(0);
    }

    private void audit(Actor actor, long revisionId, String field, String before, String after) {
        db.update("INSERT INTO audit_log "
                        + "(actor_id, entity_type, entity_id, field, old_value, new_value, at) "
                        + "VALUES (?, 'RFI_REVISION', ?, ?, ?, ?, ?)",
                actor.id(), revisionId, field, before, after, clock.instant());
    }

    private AppException stale(Revision revision) {
        String who = db.queryOne("""
                        SELECT u.full_name FROM audit_log a JOIN app_user u ON u.id = a.actor_id
                        WHERE a.entity_type = 'RFI_REVISION' AND a.entity_id = ?
                        ORDER BY a.id DESC LIMIT 1
                        """, row -> row.getString("full_name"), revision.id())
                .orElse("someone else");
        return AppException.conflict(revision.reference() + " was changed by " + who
                + " before your action. It is now " + revision.status().label()
                + ". Reload and try again.");
    }

    private static Map<String, Object> statusChange(Action action) {
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("status", action.to().name());
        return changes;
    }

    private static Map<String, Object> decision(Action action, Actor actor, Instant at) {
        Map<String, Object> changes = statusChange(action);
        changes.put("decided_at", at);
        changes.put("decided_by", actor.id());
        return changes;
    }

    private static void requireNote(String note) {
        if (note == null || note.isBlank()) {
            throw AppException.rule("Give a reason for the rejection");
        }
    }

    private static void requireVisible(Actor actor, Revision revision) {
        if (actor.role() == Role.CONTRACTOR && revision.contractorId() != actor.id()) {
            throw AppException.forbidden("This RFI belongs to another contractor");
        }
    }

    /** Turns invalid chainage input into a readable refusal. */
    private static <T> T checked(Supplier<T> parse) {
        try {
            return parse.get();
        } catch (IllegalArgumentException e) {
            throw AppException.rule(e.getMessage());
        }
    }

    private Revision load(long revisionId) {
        return db.queryOne(SELECT_REVISION + " WHERE v.id = ?", RfiService::mapRevision, revisionId)
                .orElseThrow(() -> AppException.notFound("RFI not found"));
    }

    private static Revision mapRevision(ResultSet row) throws SQLException {
        long parent = row.getLong("parent_revision_id");
        Long parentId = row.wasNull() ? null : parent;
        int approvedFrom = row.getInt("approved_from");
        Range approval = row.wasNull() ? null : new Range(approvedFrom, row.getInt("approved_to"));
        return new Revision(
                row.getLong("id"), row.getLong("rfi_id"), row.getInt("rev_no"), parentId,
                new Range(row.getInt("from_m"), row.getInt("to_m")),
                Status.valueOf(row.getString("status")), row.getLong("version"),
                instant(row, "submitted_at"), instant(row, "scheduled_for"),
                instant(row, "inspected_at"), instant(row, "decided_at"),
                row.getString("rejection_category"), row.getString("rejection_note"),
                row.getInt("number"), row.getLong("package_id"), row.getLong("layer_id"),
                row.getLong("contractor_id"), row.getString("package_code"),
                row.getInt("length_m"), row.getString("layer_code"), row.getInt("seq"),
                row.getString("contractor_name"), approval, instant(row, "revoked_at"),
                row.getString("revoke_note"), row.getBoolean("revised"), Alignment.read(row));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    /** Why a draft exists: what was wrong with the revision it corrects. */
    private String correctionReason(Revision r) {
        if (r.parentId() == null) {
            return null;
        }
        Revision parent = load(r.parentId());
        boolean redoesRevoked = parent.revokedAt() != null
                && parent.approval().contains(r.range());
        return redoesRevoked ? parent.revokeNote() : parent.rejectionNote();
    }

    private RevisionView view(Actor actor, Revision r) {
        return view(actor, r, risks(r.packageId()));
    }

    private RevisionView view(Actor actor, Revision r, Map<Long, String> risks) {
        List<Action> allowed = Arrays.stream(Action.values())
                .filter(action -> action.allows(actor.role(), r.status()))
                .filter(action -> action != Action.REVISE || !r.revised())
                .toList();
        return new RevisionView(
                r.id(), r.rfiId(), r.reference(), r.packageCode(), r.layerCode(), r.revNo(),
                r.road().start(r.range().from()), r.road().end(r.range().to()),
                r.status(), r.version(), r.contractorName(), r.submittedAt(), r.scheduledFor(),
                r.inspectedAt(), r.decidedAt(), r.rejectionCategory(), r.rejectionNote(),
                r.approved() == null ? null : r.road().start(r.approved().from()),
                r.approved() == null ? null : r.road().end(r.approved().to()),
                risks.get(r.id()), r.revokeNote(), correctionReason(r), allowed);
    }
}

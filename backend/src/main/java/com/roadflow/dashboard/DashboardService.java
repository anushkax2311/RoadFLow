package com.roadflow.dashboard;

import com.roadflow.chainage.Alignment;
import com.roadflow.chainage.Range;
import com.roadflow.chainage.Ranges;
import com.roadflow.chainage.Soundness;
import com.roadflow.dashboard.DashboardViews.LayerProgress;
import com.roadflow.dashboard.DashboardViews.PlanUploadResult;
import com.roadflow.dashboard.DashboardViews.ProgressView;
import com.roadflow.dashboard.DashboardViews.StripLayer;
import com.roadflow.dashboard.DashboardViews.StripRfi;
import com.roadflow.dashboard.DashboardViews.StripSegment;
import com.roadflow.dashboard.DashboardViews.StripView;
import com.roadflow.dashboard.DashboardViews.StuckStretch;
import com.roadflow.dashboard.DashboardViews.StuckView;
import com.roadflow.dashboard.DashboardViews.WaitingRfi;
import com.roadflow.dashboard.ReportViews.DayLayer;
import com.roadflow.dashboard.ReportViews.OnDateView;
import com.roadflow.dashboard.ReportViews.PendingView;
import com.roadflow.dashboard.ReportViews.Rejection;
import com.roadflow.dashboard.ReportViews.RejectionInsights;
import com.roadflow.dashboard.ReportViews.WeekLayer;
import com.roadflow.dashboard.ReportViews.WeeklyReport;
import com.roadflow.db.Db;
import com.roadflow.db.Transactions;
import com.roadflow.error.AppException;
import com.roadflow.rfi.Actor;
import com.roadflow.rfi.RfiService;
import com.roadflow.rfi.Role;
import com.roadflow.rfi.Status;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

/** Everything shown on the dashboard, worked out from RFIs and approvals each time. */
public class DashboardService {

    /** Dates such as "approved on" are read in Indian time. */
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Duration STUCK_AFTER = Duration.ofDays(30);
    private static final Duration INSPECTION_LIMIT = Duration.ofHours(48);

    private record Package(long id, String code, int length, String name, Alignment road) {}

    private record LayerData(Layer layer, SortedMap<YearMonth, Double> plan,
            List<PlanProgress.Approved> approvals) {

        Double plannedOn(LocalDate date) {
            return plan.isEmpty() ? null
                    : PlanProgress.round(PlanProgress.plannedKm(plan, date));
        }
    }

    private record Layer(long id, String code, String name) {}

    private record Item(long revisionId, long layerId, int number, int revNo, String layerCode,
            Range range, Status status, Instant submittedAt, Range approved, Instant approvedAt,
            Instant revokedAt, String packageCode, Instant decidedAt, String rejectionNote,
            String revokeNote, String rejectionCategory) {

        String reference() {
            String base = "%s/%s/%04d".formatted(packageCode, layerCode, number);
            return revNo == 0 ? base : base + "/R" + revNo;
        }

        boolean activeApproval() {
            return approved != null && revokedAt == null;
        }

        /** What the engineer decided at the time, even if the approval was revoked later. */
        Status decision() {
            if (status != Status.REVOKED) {
                return status;
            }
            return approved.equals(range) ? Status.APPROVED : Status.PARTLY_APPROVED;
        }

        /** The stretches turned down at inspection. */
        List<Range> rejectedRoad() {
            return switch (decision()) {
                case REJECTED -> List.of(range);
                case PARTLY_APPROVED -> Ranges.gaps(range, List.of(approved));
                default -> List.of();
            };
        }
    }

    private final Db db;
    private final Transactions tx;
    private final Clock clock;
    private final RfiService users;

    public DashboardService(Db db, Transactions tx, Clock clock, RfiService users) {
        this.db = db;
        this.tx = tx;
        this.clock = clock;
        this.users = users;
    }

    public StripView strip(long actorId, String packageCode) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        List<Item> items = items(pkg);
        List<Layer> layers = layers();
        List<List<Range>> sound = soundRoad(layers, items);
        List<StripLayer> out = new ArrayList<>();
        for (int n = 0; n < layers.size(); n++) {
            Layer layer = layers.get(n);
            List<Item> mine = items.stream().filter(i -> i.layerId() == layer.id()).toList();
            List<Range> approved = sound.get(n);
            List<Range> atRisk = new ArrayList<>();
            for (Range r : ranges(mine, Item::activeApproval, Item::approved)) {
                atRisk.addAll(Ranges.gaps(r, approved));
            }
            List<Range> open = ranges(mine, i -> i.status() == Status.SUBMITTED
                    || i.status() == Status.SCHEDULED || i.status() == Status.INSPECTED,
                    Item::range);
            List<Range> rejected = new ArrayList<>();
            for (Item i : mine) {
                // A revoked stretch shows as rejected until it is requested again.
                rejected.addAll(i.status() == Status.REVOKED
                        ? List.of(i.range()) : i.rejectedRoad());
            }
            // Open and approved road that no longer has sound support under it.
            List<Range> below = n == 0 ? null : sound.get(n - 1);
            Predicate<Item> unsupported = i -> below != null
                    && i.status() != Status.REJECTED && i.status() != Status.REVOKED
                    && !Ranges.gaps(i.activeApproval() ? i.approved() : i.range(), below)
                            .isEmpty();
            List<StripSegment> segments =
                    Strip.build(pkg.length(), approved, atRisk, open, rejected)
                            .stream()
                            .map(seg -> new StripSegment(
                                    seg.range().from(), seg.range().to(),
                                    pkg.road().start(seg.range().from()),
                                    pkg.road().end(seg.range().to()), seg.state(),
                                    mine.stream()
                                            .filter(i -> i.range().overlaps(seg.range()))
                                            .map(i -> stripRfi(pkg.road(), i,
                                                    unsupported.test(i)))
                                            .toList()))
                            .toList();
            out.add(new StripLayer(layer.code(), layer.name(),
                    Ranges.coveredMetres(approved) / 1000.0, segments));
        }
        Alignment road = pkg.road();
        return new StripView(pkg.code(), pkg.length(),
                road.hasJump() ? road.jumpAt() : null, road.hasJump() ? road.backTo() : null, out);
    }

    public ProgressView progress(long actorId, String packageCode) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        LocalDate today = today();
        List<LayerProgress> out = layerData(pkg, items(pkg)).stream()
                .map(d -> new LayerProgress(d.layer().code(), d.layer().name(),
                        PlanProgress.actualKm(d.approvals(), today),
                        d.plannedOn(today),
                        PlanProgress.daysBehind(d.plan(), d.approvals(), today),
                        PlanProgress.series(d.plan(), d.approvals(), today)))
                .toList();
        return new ProgressView(pkg.code(), today, out);
    }

    /** Km approved by the end of a past day (or today), from the approval records. */
    public OnDateView onDate(long actorId, String packageCode, String date) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        LocalDate day = pastDate(date);
        return new OnDateView(pkg.code(), day, layerData(pkg, items(pkg)).stream()
                .map(d -> new DayLayer(d.layer().code(), d.layer().name(),
                        PlanProgress.actualKm(d.approvals(), day), d.plannedOn(day)))
                .toList());
    }

    /** The seven days ending on {@code weekEnding}; today if that is empty. */
    public WeeklyReport weekly(long actorId, String packageCode, String weekEnding) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        LocalDate to = weekEnding == null || weekEnding.isBlank() ? today() : pastDate(weekEnding);
        LocalDate from = to.minusDays(6);
        List<Item> items = items(pkg);
        Predicate<Instant> inWeek = at ->
                at != null && !date(at).isBefore(from) && !date(at).isAfter(to);

        List<WeekLayer> layers = layerData(pkg, items).stream()
                .map(d -> {
                    double end = PlanProgress.actualKm(d.approvals(), to);
                    double start = PlanProgress.actualKm(d.approvals(), from.minusDays(1));
                    return new WeekLayer(d.layer().name(), PlanProgress.round(end - start), end,
                            d.plannedOn(to),
                            PlanProgress.daysBehind(d.plan(), d.approvals(), to));
                })
                .toList();
        List<Item> decided = items.stream().filter(i -> inWeek.test(i.decidedAt())).toList();
        List<Rejection> rejections = decided.stream()
                .filter(i -> !i.rejectedRoad().isEmpty())
                .map(i -> new Rejection(i.reference(),
                        String.join(", ", i.rejectedRoad().stream()
                                .map(pkg.road()::format).toList()),
                        i.rejectionNote()))
                .toList();
        List<Rejection> revocations = items.stream()
                .filter(i -> inWeek.test(i.revokedAt()))
                .map(i -> new Rejection(i.reference(), pkg.road().format(i.approved()),
                        i.revokeNote()))
                .toList();
        return new WeeklyReport(pkg.code(), pkg.name(), from, to, today(),
                (int) items.stream().filter(i -> inWeek.test(i.submittedAt())).count(),
                count(decided, Status.APPROVED), count(decided, Status.PARTLY_APPROVED),
                count(decided, Status.REJECTED), layers, rejections, revocations,
                stuck(actorId, packageCode));
    }

    private List<LayerData> layerData(Package pkg, List<Item> items) {
        List<LayerData> out = new ArrayList<>();
        List<PlanProgress.Approved> below = null;
        for (Layer layer : layers()) {
            SortedMap<YearMonth, Double> plan = new TreeMap<>();
            db.query("SELECT month, planned_km FROM monthly_plan "
                                    + "WHERE package_id = ? AND layer_id = ?",
                            row -> Map.entry(
                                    YearMonth.from(row.getObject("month", LocalDate.class)),
                                    row.getBigDecimal("planned_km").doubleValue()),
                            pkg.id(), layer.id())
                    .forEach(month -> plan.put(month.getKey(), month.getValue()));
            List<PlanProgress.Approved> approvals = items.stream()
                    .filter(i -> i.layerId() == layer.id() && i.approved() != null)
                    .map(i -> new PlanProgress.Approved(i.approved(), date(i.approvedAt()),
                            i.revokedAt() == null ? null : date(i.revokedAt())))
                    .toList();
            if (below != null) {
                approvals = PlanProgress.supported(approvals, below);
            }
            below = approvals;
            out.add(new LayerData(layer, plan, approvals));
        }
        return out;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }

    private LocalDate pastDate(String text) {
        LocalDate day;
        try {
            day = LocalDate.parse(text == null ? "" : text);
        } catch (DateTimeParseException e) {
            throw AppException.rule("Choose a date, for example 2026-11-30");
        }
        if (day.isAfter(today()) || day.getYear() < 2000) {
            throw AppException.rule("Choose a date between 2000 and today");
        }
        return day;
    }

    private static int count(List<Item> items, Status decision) {
        return (int) items.stream().filter(i -> i.decision() == decision).count();
    }

    /**
     * Stretches approved over 30 days ago where no RFI has ever been submitted for the next
     * layer, and RFIs waiting over 48 hours for inspection. Longest wait first.
     */
    public StuckView stuck(long actorId, String packageCode) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        List<Item> items = items(pkg);
        List<Layer> layers = layers();
        Instant now = clock.instant();

        List<List<Range>> sound = soundRoad(layers, items);
        List<StuckStretch> stretches = new ArrayList<>();
        for (int n = 0; n + 1 < layers.size(); n++) {
            Layer lower = layers.get(n);
            Layer upper = layers.get(n + 1);
            List<Range> started = ranges(items,
                    i -> i.layerId() == upper.id() && i.submittedAt() != null, Item::range);
            for (Item i : items) {
                if (i.layerId() != lower.id() || !i.activeApproval()
                        || Duration.between(i.approvedAt(), now).compareTo(STUCK_AFTER) <= 0) {
                    continue;
                }
                // Road at risk is not waiting for the next layer: it needs repair first.
                List<Range> usable = Ranges.common(List.of(i.approved()), sound.get(n));
                for (Range gap : usable.stream()
                        .flatMap(road -> Ranges.gaps(road, started).stream()).toList()) {
                    stretches.add(new StuckStretch(lower.name(), upper.name(),
                            pkg.road().start(gap.from()), pkg.road().end(gap.to()),
                            i.approvedAt(),
                            Duration.between(i.approvedAt(), now).toDays()));
                }
            }
        }
        stretches.sort(Comparator.comparing(StuckStretch::approvedAt));

        List<WaitingRfi> waiting = items.stream()
                .filter(i -> i.status() == Status.SUBMITTED || i.status() == Status.SCHEDULED)
                .filter(i -> Duration.between(i.submittedAt(), now)
                        .compareTo(INSPECTION_LIMIT) > 0)
                .sorted(Comparator.comparing(Item::submittedAt))
                .map(i -> new WaitingRfi(i.revisionId(), i.reference(),
                        pkg.road().start(i.range().from()), pkg.road().end(i.range().to()),
                        i.status().label(), i.submittedAt(),
                        Duration.between(i.submittedAt(), now).toHours()))
                .toList();
        return new StuckView(stretches, waiting);
    }

    /**
     * Loads a plan file. Rows replace earlier figures for the same package, layer and month;
     * other months are left alone. Nothing is saved unless every row is valid.
     */
    public PlanUploadResult uploadPlan(long actorId, String csv) {
        return tx.run(() -> {
            Actor actor = users.actor(actorId);
            if (actor.role() != Role.PM) {
                throw AppException.forbidden("Only the project manager can load the plan");
            }
            PlanCsv.Result parsed = PlanCsv.parse(csv);
            refuseIfAny(parsed.errors());

            // Locking the packages stops two uploads from mixing.
            Map<String, Package> packages = new LinkedHashMap<>();
            db.query("SELECT id, code, length_m, name, realign_at_m, realign_to_m "
                    + "FROM road_package ORDER BY id FOR UPDATE",
                    DashboardService::mapPackage).forEach(p -> packages.put(p.code(), p));
            Map<String, Layer> layers = new LinkedHashMap<>();
            for (Layer l : layers()) {
                layers.put(l.code().toUpperCase(), l);
                layers.put(l.name().toUpperCase(), l);
            }

            List<String> errors = new ArrayList<>();
            for (PlanCsv.Row row : parsed.rows()) {
                if (!packages.containsKey(row.packageCode())) {
                    errors.add("Line " + row.line() + ": unknown package " + row.packageCode());
                }
                if (!layers.containsKey(row.layer().toUpperCase())) {
                    errors.add("Line " + row.line() + ": unknown layer " + row.layer());
                }
            }
            refuseIfAny(errors);

            int added = 0;
            int changed = 0;
            int unchanged = 0;
            Map<String, Package> touched = new LinkedHashMap<>();
            Map<String, Layer> touchedLayers = new LinkedHashMap<>();
            for (PlanCsv.Row row : parsed.rows()) {
                Package pkg = packages.get(row.packageCode());
                Layer layer = layers.get(row.layer().toUpperCase());
                String key = pkg.code() + " " + layer.name();
                touched.put(key, pkg);
                touchedLayers.put(key, layer);
                LocalDate month = row.month().atDay(1);
                var old = db.queryOne("SELECT id, planned_km FROM monthly_plan "
                                + "WHERE package_id = ? AND layer_id = ? AND month = ?",
                        r -> new Object[] {r.getLong("id"), r.getBigDecimal("planned_km")},
                        pkg.id(), layer.id(), month);
                if (old.isEmpty()) {
                    long id = db.queryOne("INSERT INTO monthly_plan "
                                    + "(package_id, layer_id, month, planned_km) "
                                    + "VALUES (?, ?, ?, ?) RETURNING id",
                            r -> r.getLong("id"), pkg.id(), layer.id(), month, row.km())
                            .orElseThrow();
                    audit(actor, id, key + " " + row.month(), null, row.km().toPlainString());
                    added++;
                } else if (((BigDecimal) old.get()[1]).compareTo(row.km()) != 0) {
                    long id = (Long) old.get()[0];
                    db.update("UPDATE monthly_plan SET planned_km = ? WHERE id = ?", row.km(), id);
                    audit(actor, id, key + " " + row.month(),
                            ((BigDecimal) old.get()[1]).toPlainString(), row.km().toPlainString());
                    changed++;
                } else {
                    unchanged++;
                }
            }

            // Checked on the combined plan; a failure rolls back the whole upload.
            touched.forEach((key, pkg) -> {
                BigDecimal total = db.queryOne("SELECT SUM(planned_km) AS total FROM monthly_plan "
                                        + "WHERE package_id = ? AND layer_id = ?",
                                r -> r.getBigDecimal("total"),
                                pkg.id(), touchedLayers.get(key).id())
                        .orElseThrow();
                if (total.compareTo(BigDecimal.valueOf(pkg.length(), 3)) > 0) {
                    errors.add(key + ": the plan adds up to " + total.stripTrailingZeros()
                            .toPlainString() + " km, more than the package length");
                }
            });
            refuseIfAny(errors);
            return new PlanUploadResult(added, changed, unchanged);
        });
    }

    private static void refuseIfAny(List<String> errors) {
        if (!errors.isEmpty()) {
            String shown = String.join("; ", errors.subList(0, Math.min(5, errors.size())));
            int more = errors.size() - 5;
            throw AppException.rule("Plan not loaded. " + shown
                    + (more > 0 ? "; and " + more + " more" : ""));
        }
    }

    private void audit(Actor actor, long planId, String what, String before, String after) {
        db.update("INSERT INTO audit_log "
                        + "(actor_id, entity_type, entity_id, field, old_value, new_value, at) "
                        + "VALUES (?, 'MONTHLY_PLAN', ?, ?, ?, ?, ?)",
                actor.id(), planId, "planned_km " + what, before, after, clock.instant());
    }

    private void requireViewer(long actorId) {
        if (users.actor(actorId).role() == Role.CONTRACTOR) {
            throw AppException.forbidden("The dashboard is not available to contractors");
        }
    }

    private Package findPackage(String code) {
        return db.queryOne("SELECT id, code, length_m, name, realign_at_m, realign_to_m "
                        + "FROM road_package WHERE code = ?",
                        DashboardService::mapPackage, code)
                .orElseThrow(() -> AppException.notFound("Unknown package " + code));
    }

    private static Package mapPackage(ResultSet row) throws SQLException {
        return new Package(row.getLong("id"), row.getString("code"), row.getInt("length_m"),
                row.getString("name"), Alignment.read(row));
    }

    private List<Layer> layers() {
        return db.query("SELECT id, code, name FROM layer ORDER BY seq",
                row -> new Layer(row.getLong("id"), row.getString("code"), row.getString("name")));
    }

    /** All revisions in a package, with their approvals, in one query. */
    private List<Item> items(Package pkg) {
        return db.query("""
                        SELECT v.id, r.layer_id, r.number, v.rev_no, l.code AS layer_code,
                               v.from_m, v.to_m, v.status, v.submitted_at, v.decided_at,
                               v.rejection_note, v.rejection_category,
                               a.from_m AS approved_from, a.to_m AS approved_to,
                               a.approved_at, a.revoked_at, a.revoke_note
                        FROM rfi_revision v
                        JOIN rfi r ON r.id = v.rfi_id
                        JOIN layer l ON l.id = r.layer_id
                        LEFT JOIN approval a ON a.revision_id = v.id
                        WHERE r.package_id = ?
                        ORDER BY l.seq, r.number, v.rev_no
                        """,
                row -> {
                    int from = row.getInt("approved_from");
                    Range approved = row.wasNull()
                            ? null : new Range(from, row.getInt("approved_to"));
                    return new Item(row.getLong("id"), row.getLong("layer_id"),
                            row.getInt("number"), row.getInt("rev_no"),
                            row.getString("layer_code"),
                            new Range(row.getInt("from_m"), row.getInt("to_m")),
                            Status.valueOf(row.getString("status")),
                            instant(row, "submitted_at"), approved,
                            instant(row, "approved_at"), instant(row, "revoked_at"), pkg.code(),
                            instant(row, "decided_at"), row.getString("rejection_note"),
                            row.getString("revoke_note"), row.getString("rejection_category"));
                },
                pkg.id());
    }

    /** Throws the same refusal as every dashboard call when this user may not see the dashboard. */
    public void checkViewer(long actorId) {
        requireViewer(actorId);
    }

    /** Package codes, for questions that name no package. */
    public List<String> packageCodes() {
        return db.query("SELECT code FROM road_package ORDER BY code", row -> row.getString(1));
    }

    /** Layer code to layer name, bottom layer first. */
    public Map<String, String> layerNames() {
        Map<String, String> names = new LinkedHashMap<>();
        layers().forEach(l -> names.put(l.code(), l.name()));
        return names;
    }

    /** RFIs submitted or scheduled and not yet inspected, oldest first. */
    public PendingView pending(long actorId, String packageCode) {
        requireViewer(actorId);
        Package pkg = findPackage(packageCode);
        Instant now = clock.instant();
        List<WaitingRfi> waiting = items(pkg).stream()
                .filter(i -> i.status() == Status.SUBMITTED || i.status() == Status.SCHEDULED)
                .sorted(Comparator.comparing(Item::submittedAt))
                .map(i -> new WaitingRfi(i.revisionId(), i.reference(),
                        pkg.road().start(i.range().from()), pkg.road().end(i.range().to()),
                        i.status().label(), i.submittedAt(),
                        Duration.between(i.submittedAt(), now).toHours()))
                .toList();
        return new PendingView(pkg.code(), waiting.size(),
                (int) waiting.stream().filter(w -> w.hours() > INSPECTION_LIMIT.toHours()).count(),
                waiting);
    }

    /** Why RFIs were turned down, and how often. Without a package code: all packages. */
    public RejectionInsights rejections(long actorId, String packageCode) {
        requireViewer(actorId);
        boolean all = packageCode == null || packageCode.isBlank();
        List<Package> scope = all
                ? packageCodes().stream().map(this::findPackage).toList()
                : List.of(findPackage(packageCode));
        Map<String, String> names = layerNames();
        List<RejectionStats.Decision> decisions = new ArrayList<>();
        for (Package pkg : scope) {
            for (Item i : items(pkg)) {
                if (i.decidedAt() == null) {
                    continue;
                }
                decisions.add(new RejectionStats.Decision(pkg.code(),
                        names.getOrDefault(i.layerCode(), i.layerCode()),
                        YearMonth.from(date(i.decidedAt())), !i.rejectedRoad().isEmpty(),
                        i.rejectionCategory()));
            }
        }
        return RejectionStats.build(all ? "All packages" : scope.get(0).code(), decisions,
                List.copyOf(names.values()));
    }

    /** The sound road of each layer today, in the order of {@code layers}. */
    private static List<List<Range>> soundRoad(List<Layer> layers, List<Item> items) {
        return Soundness.of(layers.stream()
                .map(layer -> ranges(items,
                        i -> i.layerId() == layer.id() && i.activeApproval(), Item::approved))
                .toList());
    }

    private static StripRfi stripRfi(Alignment road, Item i, boolean atRisk) {
        return new StripRfi(i.revisionId(), i.reference(),
                road.start(i.range().from()), road.end(i.range().to()),
                i.status().label(),
                i.activeApproval() ? road.format(i.approved()) : null, atRisk);
    }

    private static List<Range> ranges(List<Item> items, Predicate<Item> keep,
            Function<Item, Range> range) {
        return items.stream().filter(keep).map(range).toList();
    }

    private static LocalDate date(Instant instant) {
        return LocalDate.ofInstant(instant, ZONE);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}

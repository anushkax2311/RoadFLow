package com.roadflow.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.roadflow.admin.AdminViews.LayerView;
import com.roadflow.admin.AdminViews.UserView;
import com.roadflow.db.JdbcDb;
import com.roadflow.error.AppException;
import com.roadflow.rfi.RfiService;
import com.roadflow.rfi.Role;
import com.roadflow.support.TestDatabase;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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

class AdminServiceTest {

    private static final List<String> SWAPPED = List.of("EMB", "SG", "WMM", "GSB", "DBM", "BC");

    private TestDatabase database;
    private JdbcDb db;
    private RfiService rfis;
    private AdminService admin;
    private long boss;

    @BeforeEach
    void setUp() {
        database = new TestDatabase();
        db = new JdbcDb(database);
        rfis = new RfiService(db, database, Clock.systemUTC());
        admin = new AdminService(db, database, Clock.systemUTC(), rfis, p -> "hashed:" + p);
        boss = db.queryOne("INSERT INTO app_user (username, full_name, password_hash, role) "
                        + "VALUES ('boss', 'Boss', 'x', 'ADMIN') RETURNING id",
                row -> row.getLong(1)).orElseThrow();
    }

    @AfterEach
    void tearDown() throws SQLException {
        database.close();
    }

    @Test
    void createsUsersAndStoresOnlyTheHash() {
        UserView user = create("ravi", Role.CONTRACTOR);
        assertEquals("hashed:secret123", db.queryOne(
                "SELECT password_hash FROM app_user WHERE id = ?", r -> r.getString(1),
                user.id()).orElseThrow());
        refused(422, "already taken", () -> create("ravi", Role.PM));
        refused(422, "Username must be", () -> create("Ravi K", Role.PM));
        refused(422, "Password must be",
                () -> admin.createUser(boss, "asha", "Asha", Role.PM, "short"));
    }

    @Test
    void passwordsNeverReachTheAuditLog() {
        UserView user = create("ravi", Role.CONTRACTOR);
        admin.resetPassword(boss, user.id(), "another-secret");
        assertTrue(admin.changes(boss).stream().noneMatch(c ->
                String.valueOf(c.newValue()).contains("secret")));
        assertEquals("reset", admin.changes(boss).get(0).newValue());
    }

    @Test
    void auditsOnlyWhatChanged() {
        UserView user = create("ravi", Role.CONTRACTOR);
        int before = admin.changes(boss).size();
        admin.updateUser(boss, user.id(), "ravi", Role.CONTRACTOR, false);
        var changes = admin.changes(boss);
        assertEquals(before + 1, changes.size());
        assertEquals("User ravi", changes.get(0).what());
        assertEquals("Boss", changes.get(0).who());
        assertEquals("true", changes.get(0).oldValue());
        assertEquals("false", changes.get(0).newValue());
        refused(401, "not active", () -> rfis.actor(user.id()));
    }

    @Test
    void onlyAdminsMayUseAnyOfIt() {
        long pm = create("meera", Role.PM).id();
        refused(403, "Only an admin", () -> admin.listUsers(pm));
        refused(403, "Only an admin", () -> admin.createPackage(pm, "PKG-3", "Three"));
        refused(403, "Only an admin", () -> admin.reorderLayers(pm, SWAPPED));
    }

    @Test
    void roleIsFixedOnceTheUserHasRecordedWork() {
        UserView idle = create("idle", Role.CONTRACTOR);
        assertEquals(Role.ENGINEER,
                admin.updateUser(boss, idle.id(), "Idle", Role.ENGINEER, true).role());

        UserView busy = create("busy", Role.CONTRACTOR);
        rfis.create(busy.id(), "PKG-1", "EMB", "0+000", "0+500", false);
        // Otherwise a contractor could become an engineer and approve their own work.
        refused(422, "already recorded work",
                () -> admin.updateUser(boss, busy.id(), "Busy", Role.ENGINEER, true));
        assertFalse(admin.updateUser(boss, busy.id(), "Busy", Role.CONTRACTOR, false).active());
    }

    @Test
    void anAdminCannotRemoveTheirOwnAccess() {
        refused(422, "your own role", () -> admin.updateUser(boss, boss, "Boss", Role.PM, true));
        refused(422, "your own role",
                () -> admin.updateUser(boss, boss, "Boss", Role.ADMIN, false));
    }

    @Test
    void twoAdminsCannotDeactivateEachOtherAtOnce() throws Exception {
        long other = create("second", Role.ADMIN).id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier start = new CyclicBarrier(2);
            List<Future<?>> calls = new ArrayList<>();
            calls.add(pool.submit(() -> {
                start.await();
                return admin.updateUser(boss, other, "Second", Role.ADMIN, false);
            }));
            calls.add(pool.submit(() -> {
                start.await();
                return admin.updateUser(other, boss, "Boss", Role.ADMIN, false);
            }));
            int succeeded = 0;
            for (Future<?> call : calls) {
                try {
                    call.get(30, TimeUnit.SECONDS);
                    succeeded++;
                } catch (ExecutionException e) {
                    assertTrue(e.getCause() instanceof AppException, e.toString());
                }
            }
            assertEquals(1, succeeded);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, db.queryOne(
                "SELECT count(*) FROM app_user WHERE role = 'ADMIN' AND active",
                r -> r.getInt(1)).orElseThrow());
    }

    @Test
    void newPackagesAreTwentyKmAndCodesAreUnique() {
        var setup = admin.createPackage(boss, " pkg-3 ", "Third");
        assertEquals("PKG-3", setup.packages().get(2).code());
        assertEquals("20+000", setup.packages().get(2).end());
        refused(422, "already exists", () -> admin.createPackage(boss, "PKG-3", "Again"));
        refused(422, "Code must be", () -> admin.createPackage(boss, "PKG/4", "Slash"));
        assertEquals("North", admin.renamePackage(boss, "PKG-3", "North")
                .packages().get(2).name());
    }

    @Test
    void layersCanBeReorderedBeforeAnyRfiAndTheRuleFollows() {
        var setup = admin.reorderLayers(boss, SWAPPED);
        assertEquals(SWAPPED, setup.layers().stream().map(LayerView::code).toList());
        long contractor = create("ravi", Role.CONTRACTOR).id();
        refused(422, "Subgrade not approved",
                () -> rfis.create(contractor, "PKG-1", "WMM", "0+000", "0+500", true));
        refused(422, "WMM not approved",
                () -> rfis.create(contractor, "PKG-1", "GSB", "0+000", "0+500", true));
    }

    @Test
    void layerOrderIsFixedOnceRfisExistButNewLayersGoOnTop() {
        long contractor = create("ravi", Role.CONTRACTOR).id();
        rfis.create(contractor, "PKG-1", "EMB", "0+000", "0+500", false);

        assertTrue(admin.setup(boss).layerOrderLocked());
        refused(422, "fixed once RFIs exist", () -> admin.reorderLayers(boss, SWAPPED));
        var setup = admin.createLayer(boss, "SEAL", "Seal coat");
        assertEquals("SEAL", setup.layers().get(6).code());
        refused(422, "BC not approved",
                () -> rfis.create(contractor, "PKG-1", "SEAL", "0+000", "0+500", true));
    }

    @Test
    void reorderNeedsEveryLayerOnceAndNamesStayUnambiguous() {
        refused(422, "exactly once", () -> admin.reorderLayers(boss, List.of("EMB", "SG")));
        refused(422, "exactly once", () -> admin.reorderLayers(boss,
                List.of("EMB", "EMB", "GSB", "WMM", "DBM", "BC")));
        refused(422, "already uses", () -> admin.createLayer(boss, "NEW", "gsb"));
        refused(422, "already uses", () -> admin.renameLayer(boss, "BC", "WMM"));
        refused(422, "comma", () -> admin.renameLayer(boss, "BC", "Top, final"));
        assertEquals("Bituminous Concrete",
                admin.renameLayer(boss, "BC", "Bituminous Concrete").layers().get(5).name());
    }

    @Test
    void theMinimumLengthStartsOffAndEveryChangeIsAudited() {
        assertEquals(0, admin.setup(boss).minLengthM());
        assertEquals(100, admin.setMinimumLength(boss, 100).minLengthM());
        var change = admin.changes(boss).get(0);
        assertEquals("RFI rules", change.what());
        assertEquals("0", change.oldValue());
        assertEquals("100", change.newValue());
        refused(422, "0 to 1000", () -> admin.setMinimumLength(boss, -1));
        long contractor = create("ravi", Role.CONTRACTOR).id();
        refused(403, "Only an admin", () -> admin.setMinimumLength(contractor, 0));
    }

    @Test
    void curingTimesCanBeSetChangedAndRemoved() {
        assertEquals(0, admin.setup(boss).layers().get(2).waitHours());
        assertEquals(24, admin.setCuringTime(boss, "GSB", 24).layers().get(2).waitHours());
        assertEquals(48, admin.setCuringTime(boss, "GSB", 48).layers().get(2).waitHours());
        assertEquals(0, admin.setCuringTime(boss, "GSB", 0).layers().get(2).waitHours());
        var changes = admin.changes(boss);
        assertEquals("Layer GSB", changes.get(0).what());
        assertEquals(List.of("48>0", "24>48", "0>24"), changes.stream()
                .map(c -> c.oldValue() + ">" + c.newValue()).toList());
        refused(422, "0 to 720", () -> admin.setCuringTime(boss, "GSB", 721));
        refused(404, "Unknown layer", () -> admin.setCuringTime(boss, "ZZZ", 1));
    }

    @Test
    void aRealignmentLengthensThePackageAndCanBeRemoved() {
        var pkg = admin.setRealignment(boss, "PKG-1", "14+600", "14+450").packages().get(0);
        assertEquals("20+000", pkg.end());
        assertEquals("14+600", pkg.jumpAt());
        assertEquals(20150, length("PKG-1"));
        admin.setRealignment(boss, "PKG-1", "10+000", "9+000");
        assertEquals(21000, length("PKG-1"));
        assertEquals(null, admin.setRealignment(boss, "PKG-1", "", "")
                .packages().get(0).jumpAt());
        assertEquals(20000, length("PKG-1"));
        assertEquals("10+000 back to 9+000", admin.changes(boss).get(0).oldValue());
    }

    @Test
    void aRealignmentMustBeSensibleAndComeBeforeAnyRfi() {
        refused(422, "both chainages",
                () -> admin.setRealignment(boss, "PKG-1", "14+600", " "));
        refused(422, "must jump back",
                () -> admin.setRealignment(boss, "PKG-1", "14+450", "14+600"));
        refused(422, "before the end",
                () -> admin.setRealignment(boss, "PKG-1", "20+000", "19+000"));
        refused(422, "Invalid chainage",
                () -> admin.setRealignment(boss, "PKG-1", "14600", "14+450"));
        long contractor = create("ravi", Role.CONTRACTOR).id();
        rfis.create(contractor, "PKG-1", "EMB", "0+000", "0+500", false);
        refused(422, "already has RFIs",
                () -> admin.setRealignment(boss, "PKG-1", "14+600", "14+450"));
        refused(403, "Only an admin",
                () -> admin.setRealignment(contractor, "PKG-2", "14+600", "14+450"));
    }

    // --------------------------------------------------------------- helpers

    private int length(String code) {
        return db.queryOne("SELECT length_m FROM road_package WHERE code = ?",
                row -> row.getInt(1), code).orElseThrow();
    }

    private UserView create(String username, Role role) {
        return admin.createUser(boss, username, username, role, "secret123");
    }

    private static void refused(int status, String part, Executable action) {
        AppException e = assertThrows(AppException.class, action);
        assertTrue(e.getMessage().contains(part), e.getMessage());
        assertEquals(status, e.status());
    }
}

package com.roadflow.admin;

import com.roadflow.admin.AdminViews.ChangeView;
import com.roadflow.admin.AdminViews.LayerView;
import com.roadflow.admin.AdminViews.PackageView;
import com.roadflow.admin.AdminViews.SetupView;
import com.roadflow.admin.AdminViews.UserView;
import com.roadflow.chainage.Alignment;
import com.roadflow.chainage.Chainage;
import com.roadflow.db.Db;
import com.roadflow.db.Transactions;
import com.roadflow.error.AppException;
import com.roadflow.rfi.Actor;
import com.roadflow.rfi.RfiService;
import com.roadflow.rfi.Role;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Users, packages, layers and RFI rules. Admins only, and every change is audited. */
public class AdminService {

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,30}");
    // No slash or comma: codes appear in RFI references and in the plan file.
    private static final Pattern CODE = Pattern.compile("[A-Z0-9-]{1,20}");

    private static final String SELECT_USER = """
            SELECT u.id, u.username, u.full_name, u.role, u.active,
                   (EXISTS (SELECT 1 FROM audit_log a WHERE a.actor_id = u.id)
                    OR EXISTS (SELECT 1 FROM rfi r WHERE r.contractor_id = u.id)) AS role_locked
            FROM app_user u
            """;

    private final Db db;
    private final Transactions tx;
    private final Clock clock;
    private final RfiService users;
    private final Function<String, String> hashPassword;

    public AdminService(Db db, Transactions tx, Clock clock, RfiService users,
            Function<String, String> hashPassword) {
        this.db = db;
        this.tx = tx;
        this.clock = clock;
        this.users = users;
        this.hashPassword = hashPassword;
    }

    // ---------------------------------------------------------------- reading

    public List<UserView> listUsers(long actorId) {
        requireAdmin(actorId);
        return db.query(SELECT_USER + " ORDER BY u.username", AdminService::mapUser);
    }

    public SetupView setup(long actorId) {
        requireAdmin(actorId);
        return new SetupView(
                db.query("SELECT code, name, length_m, realign_at_m, realign_to_m "
                                + "FROM road_package ORDER BY code",
                        row -> {
                            Alignment road = Alignment.read(row);
                            return new PackageView(row.getString("code"), row.getString("name"),
                                    road.start(0), road.end(row.getInt("length_m")),
                                    road.hasJump() ? Chainage.format(road.jumpAt()) : null,
                                    road.hasJump() ? Chainage.format(road.backTo()) : null);
                        }),
                layers(),
                anyRfi(),
                minimumLength());
    }

    /** The latest 200 changes to users, packages, layers, rules and plans. */
    public List<ChangeView> changes(long actorId) {
        requireAdmin(actorId);
        return db.query("""
                        SELECT a.at, u.full_name, a.field, a.old_value, a.new_value,
                               CASE a.entity_type
                                   WHEN 'USER' THEN 'User ' ||
                                       (SELECT username FROM app_user WHERE id = a.entity_id)
                                   WHEN 'PACKAGE' THEN 'Package ' ||
                                       (SELECT code FROM road_package WHERE id = a.entity_id)
                                   WHEN 'LAYER' THEN 'Layer ' ||
                                       (SELECT code FROM layer WHERE id = a.entity_id)
                                   WHEN 'RULE' THEN 'RFI rules'
                                   ELSE 'Monthly plan'
                               END AS what
                        FROM audit_log a JOIN app_user u ON u.id = a.actor_id
                        WHERE a.entity_type <> 'RFI_REVISION'
                        ORDER BY a.id DESC LIMIT 200
                        """,
                row -> new ChangeView(
                        row.getObject("at", OffsetDateTime.class).toInstant(),
                        row.getString("full_name"), row.getString("what"),
                        row.getString("field"), row.getString("old_value"),
                        row.getString("new_value")));
    }

    // ---------------------------------------------------------------- users

    public UserView createUser(long actorId, String username, String fullName, Role role,
            String password) {
        return change(actorId, actor -> {
            if (username == null || !USERNAME.matcher(username).matches()) {
                throw AppException.rule("Username must be 3 to 30 characters: "
                        + "lowercase letters, numbers, dot, dash or underscore");
            }
            String name = required(fullName, "Full name");
            if (role == null) {
                throw AppException.rule("Choose a role");
            }
            checkPassword(password);
            if (db.queryOne("SELECT 1 FROM app_user WHERE username = ?", row -> 1, username)
                    .isPresent()) {
                throw AppException.rule("The username " + username + " is already taken");
            }
            long id = db.queryOne("INSERT INTO app_user (username, full_name, password_hash, role) "
                                    + "VALUES (?, ?, ?, ?) RETURNING id",
                            row -> row.getLong("id"),
                            username, name, hashPassword.apply(password), role.name())
                    .orElseThrow();
            audit(actor, "USER", id, "username", null, username);
            audit(actor, "USER", id, "full_name", null, name);
            audit(actor, "USER", id, "role", null, role.name());
            return user(id);
        });
    }

    public UserView updateUser(long actorId, long userId, String fullName, Role role,
            boolean active) {
        return change(actorId, actor -> {
            // Waits for anything this user is doing right now, so the checks see it.
            db.query("SELECT id FROM app_user WHERE id = ? FOR UPDATE", row -> 1, userId);
            UserView before = user(userId);
            String name = required(fullName, "Full name");
            if (role == null) {
                throw AppException.rule("Choose a role");
            }
            // This also guarantees that at least one active admin always remains.
            if (userId == actor.id() && (role != before.role() || !active)) {
                throw AppException.rule("You cannot change your own role or deactivate yourself");
            }
            if (role != before.role() && before.roleLocked()) {
                throw AppException.rule("The role of " + before.username() + " cannot change "
                        + "because this account has already recorded work. "
                        + "Deactivate it and create a new one");
            }
            db.update("UPDATE app_user SET full_name = ?, role = ?, active = ? WHERE id = ?",
                    name, role.name(), active, userId);
            auditChange(actor, "USER", userId, "full_name", before.fullName(), name);
            auditChange(actor, "USER", userId, "role", before.role().name(), role.name());
            auditChange(actor, "USER", userId, "active",
                    String.valueOf(before.active()), String.valueOf(active));
            return user(userId);
        });
    }

    public UserView resetPassword(long actorId, long userId, String password) {
        return change(actorId, actor -> {
            UserView target = user(userId);
            checkPassword(password);
            db.update("UPDATE app_user SET password_hash = ? WHERE id = ?",
                    hashPassword.apply(password), userId);
            // The password itself is never recorded.
            audit(actor, "USER", userId, "password", null, "reset");
            return target;
        });
    }

    // ---------------------------------------------------------------- packages

    /** Every package runs from chainage 0+000 to 20+000. */
    public SetupView createPackage(long actorId, String code, String name) {
        change(actorId, actor -> {
            String newCode = code(code);
            String newName = required(name, "Name");
            if (db.queryOne("SELECT 1 FROM road_package WHERE code = ?", row -> 1, newCode)
                    .isPresent()) {
                throw AppException.rule("Package " + newCode + " already exists");
            }
            long id = db.queryOne(
                            "INSERT INTO road_package (code, name) VALUES (?, ?) RETURNING id",
                            row -> row.getLong("id"), newCode, newName)
                    .orElseThrow();
            audit(actor, "PACKAGE", id, "code", null, newCode);
            audit(actor, "PACKAGE", id, "name", null, newName);
            return null;
        });
        return setup(actorId);
    }

    public SetupView renamePackage(long actorId, String code, String name) {
        change(actorId, actor -> {
            String newName = required(name, "Name");
            var current = db.queryOne("SELECT id, name FROM road_package WHERE code = ?",
                            row -> new Named(row.getLong("id"), row.getString("name")), code)
                    .orElseThrow(() -> AppException.notFound("Unknown package " + code));
            db.update("UPDATE road_package SET name = ? WHERE id = ?", newName, current.id());
            auditChange(actor, "PACKAGE", current.id(), "name", current.name(), newName);
            return null;
        });
        return setup(actorId);
    }

    /**
     * Records that the chainage of a package jumps back, which adds that much road. Only before
     * the first RFI on it, so that no stored position changes its meaning.
     *
     * @param jumpAt the chainage where it jumps; leave both empty to remove the realignment
     * @param backTo the chainage it jumps back to
     */
    public SetupView setRealignment(long actorId, String code, String jumpAt, String backTo) {
        change(actorId, actor -> {
            record Current(long id, int length, Alignment road) {}
            Current current = db.queryOne("SELECT id, length_m, realign_at_m, realign_to_m "
                                    + "FROM road_package WHERE code = ? FOR UPDATE",
                            row -> new Current(row.getLong("id"), row.getInt("length_m"),
                                    Alignment.read(row)), code)
                    .orElseThrow(() -> AppException.notFound("Unknown package " + code));
            if (db.queryOne("SELECT 1 FROM rfi WHERE package_id = ? LIMIT 1", row -> 1,
                    current.id()).isPresent()) {
                throw AppException.rule("The chainage of " + code + " cannot change because it "
                        + "already has RFIs. Create a new package instead");
            }
            // The chainage at the far end stays the same; the length of road changes.
            int endChainage = current.length() - current.road().shift();
            Alignment road = alignment(jumpAt, backTo, endChainage);
            db.update("UPDATE road_package SET realign_at_m = ?, realign_to_m = ?, "
                            + "length_m = ? WHERE id = ?",
                    road.hasJump() ? road.jumpAt() : null, road.hasJump() ? road.backTo() : null,
                    endChainage + road.shift(), current.id());
            auditChange(actor, "PACKAGE", current.id(), "realignment",
                    realignmentText(current.road()), realignmentText(road));
            return null;
        });
        return setup(actorId);
    }

    private static Alignment alignment(String jumpAt, String backTo, int endChainage) {
        boolean noJump = jumpAt == null || jumpAt.isBlank();
        boolean noReturn = backTo == null || backTo.isBlank();
        if (noJump && noReturn) {
            return Alignment.NONE;
        }
        if (noJump || noReturn) {
            throw AppException.rule("Enter both chainages, or leave both empty");
        }
        Alignment road;
        try {
            road = new Alignment(Chainage.parse(jumpAt), Chainage.parse(backTo));
        } catch (IllegalArgumentException e) {
            throw AppException.rule(e.getMessage());
        }
        if (road.jumpAt() >= endChainage) {
            throw AppException.rule("The jump must be before the end of the package, "
                    + Chainage.format(endChainage));
        }
        return road;
    }

    private static String realignmentText(Alignment road) {
        return road.hasJump()
                ? Chainage.format(road.jumpAt()) + " back to " + Chainage.format(road.backTo())
                : "none";
    }

    // ---------------------------------------------------------------- layers

    /** A new layer goes on top, so it never changes what lies below an existing one. */
    public SetupView createLayer(long actorId, String code, String name) {
        change(actorId, actor -> {
            String newCode = code(code);
            String newName = layerName(name);
            requireUnusedLayerText(newCode, 0);
            requireUnusedLayerText(newName, 0);
            long id = db.queryOne("INSERT INTO layer (code, name, seq) "
                                    + "SELECT ?, ?, COALESCE(MAX(seq), 0) + 1 FROM layer "
                                    + "RETURNING id",
                            row -> row.getLong("id"), newCode, newName)
                    .orElseThrow();
            audit(actor, "LAYER", id, "code", null, newCode);
            audit(actor, "LAYER", id, "name", null, newName);
            return null;
        });
        return setup(actorId);
    }

    public SetupView renameLayer(long actorId, String code, String name) {
        change(actorId, actor -> {
            String newName = layerName(name);
            var current = db.queryOne("SELECT id, name FROM layer WHERE code = ?",
                            row -> new Named(row.getLong("id"), row.getString("name")), code)
                    .orElseThrow(() -> AppException.notFound("Unknown layer " + code));
            requireUnusedLayerText(newName, current.id());
            db.update("UPDATE layer SET name = ? WHERE id = ?", newName, current.id());
            auditChange(actor, "LAYER", current.id(), "name", current.name(), newName);
            return null;
        });
        return setup(actorId);
    }

    /** @param codes every layer code, bottom of the road first */
    public SetupView reorderLayers(long actorId, List<String> codes) {
        change(actorId, actor -> {
            // New RFIs lock their package, so none can appear while we check.
            db.query("SELECT id FROM road_package ORDER BY id FOR UPDATE", row -> 1);
            if (anyRfi()) {
                throw AppException.rule("The layer order is fixed once RFIs exist, because "
                        + "earlier approvals depend on it. New layers can still be added on top");
            }
            List<LayerView> current = layers();
            if (codes == null || codes.size() != current.size()
                    || !new HashSet<>(codes).equals(
                            new HashSet<>(current.stream().map(LayerView::code).toList()))) {
                throw AppException.rule("List every layer exactly once");
            }
            // Move out of the way first: positions must stay unique after every statement.
            db.update("UPDATE layer SET seq = seq + 1000000");
            for (int i = 0; i < codes.size(); i++) {
                db.update("UPDATE layer SET seq = ? WHERE code = ?", i + 1, codes.get(i));
            }
            for (LayerView before : current) {
                int now = codes.indexOf(before.code()) + 1;
                int was = current.indexOf(before) + 1;
                if (now != was) {
                    long id = db.queryOne("SELECT id FROM layer WHERE code = ?",
                            row -> row.getLong("id"), before.code()).orElseThrow();
                    audit(actor, "LAYER", id, "position",
                            String.valueOf(was), String.valueOf(now));
                }
            }
            return null;
        });
        return setup(actorId);
    }

    // ---------------------------------------------------------------- RFI rules

    /** Applies to RFIs raised or submitted from now on. @param metres 0 for no minimum */
    public SetupView setMinimumLength(long actorId, int metres) {
        change(actorId, actor -> {
            if (metres < 0 || metres > 1000) {
                throw AppException.rule("The minimum length must be 0 to 1000 metres");
            }
            int before = minimumLength();
            db.update("UPDATE rule_setting SET min_length_m = ?", metres);
            auditChange(actor, "RULE", 1, "min_length_m",
                    String.valueOf(before), String.valueOf(metres));
            return null;
        });
        return setup(actorId);
    }

    /**
     * The wait after approving this layer before the next one may be requested on that road.
     *
     * @param hours 0 for no wait
     */
    public SetupView setCuringTime(long actorId, String layerCode, int hours) {
        change(actorId, actor -> {
            if (hours < 0 || hours > 720) {
                throw AppException.rule("The curing time must be 0 to 720 hours");
            }
            var current = db.queryOne("SELECT l.id, COALESCE(c.wait_hours, 0) AS wait_hours "
                                    + "FROM layer l LEFT JOIN curing_time c ON c.layer_id = l.id "
                                    + "WHERE l.code = ?",
                            row -> new int[] {row.getInt("id"), row.getInt("wait_hours")},
                            layerCode)
                    .orElseThrow(() -> AppException.notFound("Unknown layer " + layerCode));
            if (hours == 0) {
                db.update("DELETE FROM curing_time WHERE layer_id = ?", current[0]);
            } else {
                db.update("INSERT INTO curing_time (layer_id, wait_hours) VALUES (?, ?) "
                                + "ON CONFLICT (layer_id) DO UPDATE SET wait_hours = ?",
                        current[0], hours, hours);
            }
            auditChange(actor, "LAYER", current[0], "curing_hours",
                    String.valueOf(current[1]), String.valueOf(hours));
            return null;
        });
        return setup(actorId);
    }

    // ---------------------------------------------------------------- shared

    private record Named(long id, String name) {}

    private interface Change<T> {
        T apply(Actor actor);
    }

    /** One admin change at a time: the admin rows are locked before anything is read. */
    private <T> T change(long actorId, Change<T> change) {
        return tx.run(() -> {
            db.query("SELECT id FROM app_user WHERE role = 'ADMIN' ORDER BY id FOR UPDATE",
                    row -> 1);
            return change.apply(requireAdmin(actorId));
        });
    }

    private Actor requireAdmin(long actorId) {
        Actor actor = users.actor(actorId);
        if (actor.role() != Role.ADMIN) {
            throw AppException.forbidden("Only an admin can do this");
        }
        return actor;
    }

    private UserView user(long id) {
        return db.queryOne(SELECT_USER + " WHERE u.id = ?", AdminService::mapUser, id)
                .orElseThrow(() -> AppException.notFound("User not found"));
    }

    private List<LayerView> layers() {
        return db.query("SELECT l.code, l.name, l.seq, COALESCE(c.wait_hours, 0) AS wait_hours "
                        + "FROM layer l LEFT JOIN curing_time c ON c.layer_id = l.id "
                        + "ORDER BY l.seq",
                row -> new LayerView(row.getString("code"), row.getString("name"),
                        row.getInt("seq"), row.getInt("wait_hours")));
    }

    private int minimumLength() {
        return db.queryOne("SELECT min_length_m FROM rule_setting",
                row -> row.getInt("min_length_m")).orElseThrow();
    }

    private boolean anyRfi() {
        return db.queryOne("SELECT 1 FROM rfi LIMIT 1", row -> 1).isPresent();
    }

    /** The plan file accepts a layer's code or name, so neither may be ambiguous. */
    private void requireUnusedLayerText(String text, long ownId) {
        if (db.queryOne("SELECT 1 FROM layer WHERE id <> ? "
                        + "AND (upper(code) = upper(?) OR upper(name) = upper(?))",
                row -> 1, ownId, text, text).isPresent()) {
            throw AppException.rule("Another layer already uses " + text);
        }
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank() || value.trim().length() > 80) {
            throw AppException.rule(label + " is required, up to 80 characters");
        }
        return value.trim();
    }

    private static String layerName(String value) {
        String name = required(value, "Name");
        if (name.contains(",")) {
            throw AppException.rule("A layer name cannot contain a comma");
        }
        return name;
    }

    private static String code(String value) {
        String code = value == null ? "" : value.trim().toUpperCase();
        if (!CODE.matcher(code).matches()) {
            throw AppException.rule("Code must be up to 20 letters, numbers or dashes");
        }
        return code;
    }

    private static void checkPassword(String password) {
        // BCrypt ignores everything past 72 bytes.
        if (password == null || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw AppException.rule("Password must be 8 to 72 characters");
        }
    }

    private void auditChange(Actor actor, String type, long id, String field, String before,
            String after) {
        if (!Objects.equals(before, after)) {
            audit(actor, type, id, field, before, after);
        }
    }

    private void audit(Actor actor, String type, long id, String field, String before,
            String after) {
        db.update("INSERT INTO audit_log "
                        + "(actor_id, entity_type, entity_id, field, old_value, new_value, at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                actor.id(), type, id, field, before, after, clock.instant());
    }

    private static UserView mapUser(java.sql.ResultSet row) throws java.sql.SQLException {
        return new UserView(row.getLong("id"), row.getString("username"),
                row.getString("full_name"), Role.valueOf(row.getString("role")),
                row.getBoolean("active"), row.getBoolean("role_locked"));
    }
}

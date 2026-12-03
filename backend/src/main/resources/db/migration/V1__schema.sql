-- All chainage values are whole metres. Ranges are half-open: [from_m, to_m).
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE app_user (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username      text NOT NULL UNIQUE,
    full_name     text NOT NULL,
    password_hash text NOT NULL,
    role          text NOT NULL CHECK (role IN ('CONTRACTOR', 'ENGINEER', 'PM', 'ADMIN')),
    active        boolean NOT NULL DEFAULT true
);

CREATE TABLE road_package (
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code     text NOT NULL UNIQUE,
    name     text NOT NULL,
    length_m integer NOT NULL DEFAULT 20000 CHECK (length_m > 0)
);

-- seq 1 is the bottom layer.
CREATE TABLE layer (
    id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code text NOT NULL UNIQUE,
    name text NOT NULL,
    seq  integer NOT NULL UNIQUE CHECK (seq > 0)
);

CREATE TABLE rfi (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    package_id    bigint NOT NULL REFERENCES road_package (id),
    layer_id      bigint NOT NULL REFERENCES layer (id),
    number        integer NOT NULL CHECK (number > 0),
    contractor_id bigint NOT NULL REFERENCES app_user (id),
    created_at    timestamptz NOT NULL DEFAULT now(),
    UNIQUE (package_id, layer_id, number)
);

CREATE TABLE rfi_revision (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rfi_id             bigint NOT NULL REFERENCES rfi (id),
    rev_no             integer NOT NULL CHECK (rev_no >= 0),
    parent_revision_id bigint REFERENCES rfi_revision (id),
    from_m             integer NOT NULL CHECK (from_m >= 0),
    to_m               integer NOT NULL,
    status             text NOT NULL DEFAULT 'DRAFT' CHECK (status IN
        ('DRAFT', 'SUBMITTED', 'SCHEDULED', 'INSPECTED', 'APPROVED', 'REJECTED', 'PARTLY_APPROVED')),
    submitted_at       timestamptz,
    scheduled_for      timestamptz,
    inspected_at       timestamptz,
    decided_at         timestamptz,
    decided_by         bigint REFERENCES app_user (id),
    rejection_category text,
    rejection_note     text,
    version            bigint NOT NULL DEFAULT 0,
    UNIQUE (rfi_id, rev_no),
    -- stops the same rejected stretch being revised twice
    UNIQUE (parent_revision_id, from_m),
    CHECK (from_m < to_m)
);

CREATE INDEX rfi_revision_status_idx ON rfi_revision (status, submitted_at);

-- The only source of progress.
CREATE TABLE approval (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    revision_id bigint NOT NULL UNIQUE REFERENCES rfi_revision (id),
    from_m      integer NOT NULL CHECK (from_m >= 0),
    to_m        integer NOT NULL,
    approved_by bigint NOT NULL REFERENCES app_user (id),
    approved_at timestamptz NOT NULL,
    revoked_by  bigint REFERENCES app_user (id),
    revoked_at  timestamptz,
    CHECK (from_m < to_m),
    CHECK ((revoked_at IS NULL) = (revoked_by IS NULL))
);

-- Road held by open or approved RFIs. The database refuses overlaps, even under a race.
CREATE TABLE layer_claim (
    revision_id bigint PRIMARY KEY REFERENCES rfi_revision (id),
    package_id  bigint NOT NULL REFERENCES road_package (id),
    layer_id    bigint NOT NULL REFERENCES layer (id),
    span        int4range NOT NULL CHECK (NOT isempty(span)),
    CONSTRAINT layer_claim_no_overlap
        EXCLUDE USING gist (package_id WITH =, layer_id WITH =, span WITH &&)
);

CREATE TABLE monthly_plan (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    package_id bigint NOT NULL REFERENCES road_package (id),
    layer_id   bigint NOT NULL REFERENCES layer (id),
    month      date NOT NULL CHECK (EXTRACT(day FROM month) = 1),
    planned_km numeric(6, 3) NOT NULL CHECK (planned_km >= 0),
    UNIQUE (package_id, layer_id, month)
);

CREATE TABLE audit_log (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id    bigint NOT NULL REFERENCES app_user (id),
    entity_type text NOT NULL,
    entity_id   bigint NOT NULL,
    field       text NOT NULL,
    old_value   text,
    new_value   text,
    at          timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX audit_log_entity_idx ON audit_log (entity_type, entity_id);

CREATE FUNCTION audit_log_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only';
END $$;

CREATE TRIGGER audit_log_no_change
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_append_only();

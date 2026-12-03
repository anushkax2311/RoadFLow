-- Demo data only (profile "demo"). All demo users have the password: password123
-- Dates are relative to the day the data is loaded.

INSERT INTO app_user (username, full_name, password_hash, role) VALUES
    ('contractor', 'Demo Contractor',  '$2a$10$m4ULW3zFFVY6kIhUSO..Fu3emI1J2u9X39B1IzUqxoQ4u7YuDNXVG', 'CONTRACTOR'),
    ('engineer1',  'Demo Engineer One', '$2a$10$m4ULW3zFFVY6kIhUSO..Fu3emI1J2u9X39B1IzUqxoQ4u7YuDNXVG', 'ENGINEER'),
    ('engineer2',  'Demo Engineer Two', '$2a$10$m4ULW3zFFVY6kIhUSO..Fu3emI1J2u9X39B1IzUqxoQ4u7YuDNXVG', 'ENGINEER'),
    ('pm',         'Demo Manager',     '$2a$10$m4ULW3zFFVY6kIhUSO..Fu3emI1J2u9X39B1IzUqxoQ4u7YuDNXVG', 'PM'),
    ('admin',      'Demo Admin',       '$2a$10$m4ULW3zFFVY6kIhUSO..Fu3emI1J2u9X39B1IzUqxoQ4u7YuDNXVG', 'ADMIN')
ON CONFLICT (username) DO NOTHING;

-- Creates one RFI with its revision, claim, approval (if approved) and audit entry.
CREATE OR REPLACE FUNCTION pg_temp.seed_rfi(
    p_package text, p_layer text, p_from int, p_to int, p_status text, p_age interval)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_package    bigint := (SELECT id FROM road_package WHERE code = p_package);
    v_layer      bigint := (SELECT id FROM layer WHERE code = p_layer);
    v_contractor bigint := (SELECT id FROM app_user WHERE username = 'contractor');
    v_engineer   bigint := (SELECT id FROM app_user WHERE username = 'engineer1');
    v_when       timestamptz := now() - p_age;
    v_approved   boolean := p_status = 'APPROVED';
    v_rfi        bigint;
    v_revision   bigint;
BEGIN
    INSERT INTO rfi (package_id, layer_id, number, contractor_id, created_at)
    SELECT v_package, v_layer, COALESCE(MAX(number), 0) + 1, v_contractor, v_when - interval '2 days'
    FROM rfi WHERE package_id = v_package AND layer_id = v_layer
    RETURNING id INTO v_rfi;

    INSERT INTO rfi_revision (rfi_id, rev_no, from_m, to_m, status,
                              submitted_at, scheduled_for, inspected_at, decided_at, decided_by)
    VALUES (v_rfi, 0, p_from, p_to, p_status,
            CASE WHEN v_approved THEN v_when - interval '1 day' ELSE v_when END,
            CASE WHEN v_approved THEN v_when END,
            CASE WHEN v_approved THEN v_when END,
            CASE WHEN v_approved THEN v_when END,
            CASE WHEN v_approved THEN v_engineer END)
    RETURNING id INTO v_revision;

    INSERT INTO layer_claim (revision_id, package_id, layer_id, span)
    VALUES (v_revision, v_package, v_layer, int4range(p_from, p_to));

    IF v_approved THEN
        INSERT INTO approval (revision_id, from_m, to_m, approved_by, approved_at)
        VALUES (v_revision, p_from, p_to, v_engineer, v_when);
    END IF;

    INSERT INTO audit_log (actor_id, entity_type, entity_id, field, old_value, new_value, at)
    VALUES (CASE WHEN v_approved THEN v_engineer ELSE v_contractor END,
            'RFI_REVISION', v_revision, 'status', NULL, p_status, v_when);
END $$;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM rfi) THEN
        RETURN;  -- never add demo RFIs on top of existing data
    END IF;

    -- Panel scenario on PKG-1
    PERFORM pg_temp.seed_rfi('PKG-1', 'EMB',  9000, 12000, 'APPROVED', interval '50 days');
    PERFORM pg_temp.seed_rfi('PKG-1', 'SG',   9000, 12000, 'APPROVED', interval '40 days');
    PERFORM pg_temp.seed_rfi('PKG-1', 'GSB', 10000, 10500, 'APPROVED', interval '10 days');
    PERFORM pg_temp.seed_rfi('PKG-1', 'GSB', 10700, 11000, 'APPROVED', interval '8 days');

    -- An inspection request waiting more than 48 hours, on PKG-2
    PERFORM pg_temp.seed_rfi('PKG-2', 'EMB',  0, 500, 'SUBMITTED', interval '3 days');
END $$;

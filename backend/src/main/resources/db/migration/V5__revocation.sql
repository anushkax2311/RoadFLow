-- Variant B: an engineer can revoke an approval.
ALTER TABLE rfi_revision DROP CONSTRAINT rfi_revision_status_check;
ALTER TABLE rfi_revision ADD CONSTRAINT rfi_revision_status_check CHECK (status IN
    ('DRAFT', 'SUBMITTED', 'SCHEDULED', 'INSPECTED', 'APPROVED', 'REJECTED', 'PARTLY_APPROVED',
     'REVOKED'));

ALTER TABLE approval ADD COLUMN revoke_note text;
ALTER TABLE approval ADD CONSTRAINT approval_revoke_reason
    CHECK ((revoked_at IS NULL) = (revoke_note IS NULL));

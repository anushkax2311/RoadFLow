export const STATUS = {
  DRAFT: { label: 'Draft', color: 'default' },
  SUBMITTED: { label: 'Submitted', color: 'info' },
  SCHEDULED: { label: 'Scheduled', color: 'info' },
  INSPECTED: { label: 'Inspected', color: 'warning' },
  APPROVED: { label: 'Approved', color: 'success' },
  REJECTED: { label: 'Rejected', color: 'error' },
  PARTLY_APPROVED: { label: 'Partly approved', color: 'warning' },
  REVOKED: { label: 'Revoked', color: 'error' },
};

export const CATEGORIES = {
  COMPACTION: 'Poor compaction',
  LEVELS: 'Incorrect levels',
  THICKNESS: 'Insufficient thickness',
  MATERIAL: 'Material quality',
  INCOMPLETE: 'Incomplete work',
  OTHER: 'Other',
};

export function dateTime(value) {
  if (!value) return '';
  return new Date(value).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' });
}

import { useEffect, useState } from 'react';
import {
  Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, LinearProgress, MenuItem,
  Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField,
  Typography,
} from '@mui/material';
import { ExplainRefusal, RfiFromText } from './AiHelp.jsx';
import { CATEGORIES, STATUS, dateTime } from './format.js';

/** A dialog with a form. It stays open and shows the reason if the server refuses. */
export function FormDialog({ title, onClose, actions, children }) {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function run(action) {
    setBusy(true);
    setError('');
    try {
      await action();
      onClose();
    } catch (e) {
      // A conflict means this dialog is out of date; the page shows that message instead.
      if (e.status === 409) onClose();
      else setError(e.message);
      setBusy(false);
    }
  }

  return (
    <Dialog open onClose={busy ? undefined : onClose} fullWidth maxWidth="xs">
      <form onSubmit={(e) => { e.preventDefault(); run(actions[actions.length - 1].run); }}>
        <DialogTitle>{title}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            {error && <Alert severity="error">{error}</Alert>}
            {error && <ExplainRefusal key={error} text={error} />}
            {children}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose} disabled={busy}>Cancel</Button>
          {actions.map((action, i) => {
            const primary = i === actions.length - 1;
            return (
              <Button key={action.label} disabled={busy}
                type={primary ? 'submit' : 'button'}
                variant={primary ? 'contained' : 'outlined'}
                color={action.color ?? 'primary'}
                onClick={primary ? undefined : () => run(action.run)}>
                {action.label}
              </Button>
            );
          })}
        </DialogActions>
      </form>
    </Dialog>
  );
}

function ChainageFields({ from, to, setFrom, setTo }) {
  return (
    <Stack direction="row" spacing={2}>
      <TextField label="From" placeholder="10+000" value={from} required fullWidth
        onChange={(e) => setFrom(e.target.value)} />
      <TextField label="To" placeholder="10+500" value={to} required fullWidth
        onChange={(e) => setTo(e.target.value)} />
    </Stack>
  );
}

export function NewRfiDialog({ packages, layers, onCreate, onClose }) {
  const [packageCode, setPackage] = useState(packages[0]?.code ?? '');
  const [layerCode, setLayer] = useState(layers[0]?.code ?? '');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const create = (submit) => () => onCreate({ packageCode, layerCode, from, to, submit });
  // Only values the server found are used; the person still checks and saves.
  const fill = (draft) => {
    if (draft.packageCode && packages.some((p) => p.code === draft.packageCode)) setPackage(draft.packageCode);
    if (draft.layerCode && layers.some((l) => l.code === draft.layerCode)) setLayer(draft.layerCode);
    if (draft.from) setFrom(draft.from);
    if (draft.to) setTo(draft.to);
  };
  const realignment = packages.find((p) => p.code === packageCode)?.realignment;

  return (
    <FormDialog title="New RFI" onClose={onClose} actions={[
      { label: 'Save draft', run: create(false) },
      { label: 'Submit', run: create(true) },
    ]}>
      <RfiFromText onFill={fill} />
      <TextField select label="Package" value={packageCode}
        onChange={(e) => setPackage(e.target.value)}>
        {packages.map((p) => (
          <MenuItem key={p.code} value={p.code}>{p.code} ({p.start} to {p.end})</MenuItem>
        ))}
      </TextField>
      <TextField select label="Layer" value={layerCode}
        onChange={(e) => setLayer(e.target.value)}>
        {layers.map((l) => <MenuItem key={l.code} value={l.code}>{l.name}</MenuItem>)}
      </TextField>
      {realignment && <Alert severity="info">{realignment}.</Alert>}
      <ChainageFields from={from} to={to} setFrom={setFrom} setTo={setTo} />
    </FormDialog>
  );
}

export function EditDialog({ rfi, onSave, onClose }) {
  const [from, setFrom] = useState(rfi.from);
  const [to, setTo] = useState(rfi.to);
  return (
    <FormDialog title={`Edit ${rfi.reference}`} onClose={onClose}
      actions={[{ label: 'Save', run: () => onSave({ from, to }) }]}>
      <ChainageFields from={from} to={to} setFrom={setFrom} setTo={setTo} />
    </FormDialog>
  );
}

export function ScheduleDialog({ rfi, onSave, onClose }) {
  const [when, setWhen] = useState('');
  return (
    <FormDialog title={`Schedule ${rfi.reference}`} onClose={onClose} actions={[{
      label: 'Schedule',
      run: () => onSave({ scheduledFor: new Date(when).toISOString() }),
    }]}>
      <TextField label="Inspection date and time" type="datetime-local" value={when} required
        slotProps={{ inputLabel: { shrink: true } }} onChange={(e) => setWhen(e.target.value)} />
    </FormDialog>
  );
}

export function ApproveDialog({ rfi, onSave, onClose }) {
  return (
    <FormDialog title={`Approve ${rfi.reference}?`} onClose={onClose}
      actions={[{ label: 'Approve', color: 'success', run: () => onSave({}) }]}>
      <Typography>
        {rfi.layerCode} from {rfi.from} to {rfi.to} will count as progress.
      </Typography>
    </FormDialog>
  );
}

export function RevokeDialog({ rfi, onSave, onClose }) {
  const [note, setNote] = useState('');
  return (
    <FormDialog title={`Revoke approval of ${rfi.reference}`} onClose={onClose}
      actions={[{ label: 'Revoke approval', color: 'error', run: () => onSave({ note }) }]}>
      <Typography variant="body2">
        {rfi.layerCode} from {rfi.approvedFrom} to {rfi.approvedTo} will stop counting as progress,
        and RFIs on the layers above that stretch will be flagged at risk.
      </Typography>
      <TextField label="Reason for revoking" value={note} required multiline minRows={2}
        onChange={(e) => setNote(e.target.value)} />
    </FormDialog>
  );
}

function ReasonFields({ category, setCategory, note, setNote }) {
  return (
    <>
      <TextField select label="Category (optional)" value={category}
        onChange={(e) => setCategory(e.target.value)}>
        <MenuItem value="">None</MenuItem>
        {Object.entries(CATEGORIES).map(([value, label]) => (
          <MenuItem key={value} value={value}>{label}</MenuItem>
        ))}
      </TextField>
      <TextField label="Reason for rejection" value={note} required multiline minRows={2}
        onChange={(e) => setNote(e.target.value)} />
    </>
  );
}

export function RejectDialog({ rfi, onSave, onClose }) {
  const [category, setCategory] = useState('');
  const [note, setNote] = useState('');
  return (
    <FormDialog title={`Reject ${rfi.reference}`} onClose={onClose} actions={[{
      label: 'Reject', color: 'error',
      run: () => onSave({ category: category || null, note }),
    }]}>
      <ReasonFields {...{ category, setCategory, note, setNote }} />
    </FormDialog>
  );
}

export function PartialDialog({ rfi, onSave, onClose }) {
  const [from, setFrom] = useState(rfi.from);
  const [to, setTo] = useState(rfi.to);
  const [category, setCategory] = useState('');
  const [note, setNote] = useState('');
  return (
    <FormDialog title={`Partly approve ${rfi.reference}`} onClose={onClose} actions={[{
      label: 'Partly approve',
      run: () => onSave({ from, to, category: category || null, note }),
    }]}>
      <Typography variant="body2">
        Requested {rfi.from} to {rfi.to}. Enter the stretch you approve. The rest goes back to
        the contractor as a new draft.
      </Typography>
      <ChainageFields from={from} to={to} setFrom={setFrom} setTo={setTo} />
      <ReasonFields {...{ category, setCategory, note, setNote }} />
    </FormDialog>
  );
}

const FIELDS = {
  status: 'Status',
  range: 'Range requested',
  approved_range: 'Range approved',
  from_m: 'Start',
  to_m: 'End',
  submitted_at: 'Submitted at',
  scheduled_for: 'Inspection set for',
  inspected_at: 'Inspected at',
  decided_at: 'Decided at',
  rejection_category: 'Rejection category',
  rejection_note: 'Rejection reason',
  approval_revoked: 'Approval revoked (stretch, reason)',
  at_risk: 'At risk on',
};

function auditValue(field, value) {
  if (value === null) return '–';
  if (field === 'status') return STATUS[value]?.label ?? value;
  if (field === 'rejection_category') return CATEGORIES[value] ?? value;
  // PostgreSQL writes "2026-12-01 10:00:00+00"; browsers expect "T" and "+00:00".
  if (field.endsWith('_at') || field === 'scheduled_for') {
    return dateTime(value.replace(' ', 'T').replace(/([+-]\d\d)$/, '$1:00'));
  }
  return value;
}

export function HistoryDialog({ api, rfi, rows, onClose }) {
  const [entries, setEntries] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    api(`/api/rfis/revisions/${rfi.id}/history`)
      .then(setEntries)
      .catch((e) => setError(e.message));
  }, [api, rfi.id]);

  const reference = (id) => rows.find((r) => r.id === id)?.reference ?? '';

  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>History of {rfi.reference.replace(/\/R\d+$/, '')}</DialogTitle>
      <DialogContent>
        {error && <Alert severity="error">{error}</Alert>}
        {!entries && !error && <LinearProgress />}
        {entries && (
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  {['When', 'Who', 'Revision', 'Change', 'Old', 'New'].map((h) => (
                    <TableCell key={h}>{h}</TableCell>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {/* decided_by repeats the "Who" column. */}
                {entries.filter((e) => e.field !== 'decided_by').map((e, i) => (
                  <TableRow key={i}>
                    <TableCell sx={{ whiteSpace: 'nowrap' }}>{dateTime(e.at)}</TableCell>
                    <TableCell>{e.who}</TableCell>
                    <TableCell>{reference(e.revisionId)}</TableCell>
                    <TableCell>{FIELDS[e.field] ?? e.field}</TableCell>
                    <TableCell>{auditValue(e.field, e.oldValue)}</TableCell>
                    <TableCell>{auditValue(e.field, e.newValue)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Close</Button>
      </DialogActions>
    </Dialog>
  );
}

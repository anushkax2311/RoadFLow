import { useCallback, useEffect, useState } from 'react';
import {
  Alert, Box, Button, Chip, LinearProgress, MenuItem, Paper, Stack, Table, TableBody,
  TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from '@mui/material';
import { ExplainRefusal } from './AiHelp.jsx';
import { STATUS, dateTime } from './format.js';
import {
  ApproveDialog, EditDialog, HistoryDialog, NewRfiDialog, PartialDialog, RejectDialog,
  RevokeDialog, ScheduleDialog,
} from './dialogs.jsx';

// Button for each action the server says this user may take.
const ACTIONS = {
  SUBMIT: { label: 'Submit', path: 'submit' },
  SCHEDULE: { label: 'Schedule', dialog: ScheduleDialog, path: 'schedule' },
  INSPECT: { label: 'Mark inspected', path: 'inspect' },
  APPROVE: { label: 'Approve', dialog: ApproveDialog, path: 'approve', color: 'success' },
  PARTLY_APPROVE: { label: 'Partly approve', dialog: PartialDialog, path: 'partial-approve' },
  REJECT: { label: 'Reject', dialog: RejectDialog, path: 'reject', color: 'error' },
  REVOKE: { label: 'Revoke approval', dialog: RevokeDialog, path: 'revoke', color: 'error' },
  REVISE: { label: 'Revise', path: 'revise' },
};

export default function RfiPage({ api, user }) {
  const [rows, setRows] = useState(null);
  const [packages, setPackages] = useState([]);
  const [layers, setLayers] = useState([]);
  const [packageFilter, setPackageFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [message, setMessage] = useState(null);
  const [open, setOpen] = useState(null); // { dialog, rfi, action }
  const [busy, setBusy] = useState(false);

  const refresh = useCallback(async () => {
    try {
      setRows(await api('/api/rfis'));
    } catch (e) {
      setMessage({ severity: 'error', text: e.message });
    }
  }, [api]);

  useEffect(() => {
    refresh();
    Promise.all([api('/api/packages'), api('/api/layers')])
      .then(([p, l]) => { setPackages(p); setLayers(l); })
      .catch((e) => setMessage({ severity: 'error', text: e.message }));
  }, [api, refresh]);

  /** Sends a change, then reloads. The row's version goes along, so stale screens are refused. */
  async function change(path, body, success, method = 'POST') {
    setMessage(null);
    try {
      const result = await api(path, { method, body });
      setMessage({ severity: 'success', text: success(result) });
    } catch (e) {
      // A conflict closes any dialog, so show it on the page. Dialogs show other errors.
      if (e.status === 409) {
        setMessage({ severity: 'error', text: e.message });
        await refresh();
      }
      throw e;
    }
    await refresh();
  }

  function act(rfi, action, extra) {
    return change(
      `/api/rfis/revisions/${rfi.id}/${ACTIONS[action].path}`,
      { version: rfi.version, ...extra },
      (result) => {
        if (action === 'PARTLY_APPROVE') {
          const drafts = result.newRevisions.map((r) => r.reference).join(', ');
          return `${rfi.reference} partly approved. New draft for the contractor: ${drafts}`;
        }
        if (action === 'REVISE') return `Draft ${result.reference} created`;
        return `${result.reference} is now ${STATUS[result.status].label}`;
      },
    );
  }

  async function click(rfi, action) {
    if (ACTIONS[action].dialog) {
      setOpen({ dialog: ACTIONS[action].dialog, rfi, action });
      return;
    }
    setBusy(true);
    await act(rfi, action).catch((e) => setMessage({ severity: 'error', text: e.message }));
    setBusy(false);
  }

  const create = (body) => change('/api/rfis', body,
    (r) => `${r.reference} saved as ${STATUS[r.status].label}`);

  const edit = (rfi) => (body) => change(`/api/rfis/revisions/${rfi.id}`,
    { version: rfi.version, ...body }, (r) => `${r.reference} updated`, 'PUT');

  const shown = (rows ?? []).filter((r) =>
    (!packageFilter || r.packageCode === packageFilter)
    && (!statusFilter || r.status === statusFilter));

  const close = () => setOpen(null);
  const Dialog = open?.dialog;

  return (
    <Stack spacing={2}>
      <Stack direction="row" spacing={2} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
        <Typography variant="h5" component="h1" sx={{ flexGrow: 1 }}>
          {user.role === 'CONTRACTOR' ? 'My RFIs' : 'RFIs'}
        </Typography>
        <TextField select size="small" label="Package" value={packageFilter} sx={{ minWidth: 140 }}
          onChange={(e) => setPackageFilter(e.target.value)}>
          <MenuItem value="">All</MenuItem>
          {packages.map((p) => <MenuItem key={p.code} value={p.code}>{p.code}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Status" value={statusFilter} sx={{ minWidth: 170 }}
          onChange={(e) => setStatusFilter(e.target.value)}>
          <MenuItem value="">All</MenuItem>
          {Object.entries(STATUS).map(([value, s]) => (
            <MenuItem key={value} value={value}>{s.label}</MenuItem>
          ))}
        </TextField>
        <Button variant="outlined" onClick={refresh}>Refresh</Button>
        {user.role === 'CONTRACTOR' && (
          <Button variant="contained" disabled={!packages.length || !layers.length}
            onClick={() => setOpen({ dialog: NewRfiDialog })}>
            New RFI
          </Button>
        )}
      </Stack>

      {message && (
        <Alert severity={message.severity} onClose={() => setMessage(null)}>{message.text}</Alert>
      )}
      {message?.severity === 'error' && <ExplainRefusal key={message.text} text={message.text} />}

      <TableContainer component={Paper}>
        {rows === null && <LinearProgress />}
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>RFI</TableCell>
              <TableCell>Stretch</TableCell>
              <TableCell>Status</TableCell>
              <TableCell>Details</TableCell>
              <TableCell>Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {shown.map((r) => {
              // A draft shows why the revision it corrects was turned down.
              const reason = r.status === 'DRAFT' ? r.correctionReason : r.rejectionNote;
              return (
                <TableRow key={r.id} hover>
                  <TableCell sx={{ whiteSpace: 'nowrap' }}>{r.reference}</TableCell>
                  <TableCell sx={{ whiteSpace: 'nowrap' }}>{r.from} to {r.to}</TableCell>
                  <TableCell>
                    <Chip size="small" label={STATUS[r.status].label} color={STATUS[r.status].color} />
                  </TableCell>
                  <TableCell sx={{ minWidth: 220 }}>
                    <Typography variant="body2">{r.contractorName}</Typography>
                    {r.status === 'SUBMITTED' && (
                      <Typography variant="caption" component="div">Submitted {dateTime(r.submittedAt)}</Typography>
                    )}
                    {r.status === 'SCHEDULED' && (
                      <Typography variant="caption" component="div">Inspection {dateTime(r.scheduledFor)}</Typography>
                    )}
                    {r.approvedFrom && (
                      <Typography variant="caption" component="div">Approved {r.approvedFrom} to {r.approvedTo}</Typography>
                    )}
                    {reason && (
                      <Typography variant="caption" component="div" color="error">
                        {r.status === 'DRAFT' ? 'To correct' : 'Rejected'}: {reason}
                      </Typography>
                    )}
                    {r.revocationNote && (
                      <Typography variant="caption" component="div" color="error">
                        Approval revoked: {r.revocationNote}
                      </Typography>
                    )}
                    {r.atRisk && (
                      <Chip size="small" color="warning" label={`At risk on ${r.atRisk}`}
                        sx={{ height: 'auto', '& .MuiChip-label': { whiteSpace: 'normal', py: 0.25 } }} />
                    )}
                  </TableCell>
                  <TableCell>
                    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
                      {r.allowedActions.map((a) => (
                        <Button key={a} size="small" variant="outlined" disabled={busy}
                          color={ACTIONS[a].color ?? 'primary'} onClick={() => click(r, a)}>
                          {ACTIONS[a].label}
                        </Button>
                      ))}
                      {user.role === 'CONTRACTOR' && r.status === 'DRAFT' && (
                        <Button size="small" onClick={() => setOpen({ dialog: EditDialog, rfi: r })}>Edit</Button>
                      )}
                      <Button size="small" onClick={() => setOpen({ dialog: HistoryDialog, rfi: r })}>History</Button>
                    </Box>
                  </TableCell>
                </TableRow>
              );
            })}
            {rows !== null && shown.length === 0 && (
              <TableRow><TableCell colSpan={5}>No RFIs to show.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      {Dialog === NewRfiDialog && (
        <NewRfiDialog packages={packages} layers={layers} onCreate={create} onClose={close} />
      )}
      {Dialog === EditDialog && <EditDialog rfi={open.rfi} onSave={edit(open.rfi)} onClose={close} />}
      {Dialog === HistoryDialog && (
        <HistoryDialog api={api} rfi={open.rfi} rows={rows} onClose={close} />
      )}
      {open?.action && (
        <Dialog rfi={open.rfi} onClose={close}
          onSave={(extra) => act(open.rfi, open.action, extra)} />
      )}
    </Stack>
  );
}

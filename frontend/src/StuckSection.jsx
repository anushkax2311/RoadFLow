import {
  Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography,
} from '@mui/material';
import { dateTime } from './format.js';

function List({ title, note, columns, rows, empty, testId }) {
  return (
    <Paper sx={{ p: 2 }} data-testid={testId}>
      <Typography variant="h6" component="h2">{title} ({rows.length})</Typography>
      <Typography variant="body2" color="text.secondary" gutterBottom>{note}</Typography>
      {rows.length === 0 ? <Typography variant="body2">{empty}</Typography> : (
        <TableContainer sx={{ maxHeight: 360 }}>
          <Table size="small" stickyHeader>
            <TableHead>
              <TableRow>{columns.map((c) => <TableCell key={c}>{c}</TableCell>)}</TableRow>
            </TableHead>
            <TableBody>
              {rows.map((cells, i) => (
                <TableRow key={i}>
                  {cells.map((cell, j) => <TableCell key={j}>{cell}</TableCell>)}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Paper>
  );
}

export default function StuckSection({ stuck }) {
  return (
    <Stack spacing={2}>
      <List testId="stuck-stretches" title="Stuck stretches"
        note="A layer was approved over 30 days ago and no RFI has been submitted for the next one."
        columns={['Stretch', 'Waiting for', 'Approved layer', 'Approved on', 'Days']}
        empty="No stuck stretches."
        rows={stuck.stretches.map((s) => [
          `${s.from} to ${s.to}`, s.waitingLayer, s.approvedLayer, dateTime(s.approvedAt), s.days,
        ])} />
      <List testId="waiting-rfis" title="Waiting for inspection"
        note="RFIs submitted over 48 hours ago and not yet inspected."
        columns={['RFI', 'Stretch', 'Status', 'Submitted', 'Hours']}
        empty="No RFI has waited more than 48 hours."
        rows={stuck.waiting.map((w) => [
          w.reference, `${w.from} to ${w.to}`, w.status, dateTime(w.submittedAt), w.hours,
        ])} />
    </Stack>
  );
}

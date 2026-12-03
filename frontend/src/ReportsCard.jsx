import { useState } from 'react';
import {
  Alert, Box, Button, Checkbox, FormControlLabel, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from '@mui/material';
import { WeekSummary, useAi } from './AiHelp.jsx';
import { saveBlob } from './stripCommon.js';

function DateField({ label, value, max, onChange }) {
  return (
    <TextField label={label} type="date" size="small" value={value}
      slotProps={{ inputLabel: { shrink: true }, htmlInput: { max, min: '2000-01-01' } }}
      onChange={(e) => onChange(e.target.value)} />
  );
}

const row = { flexWrap: 'wrap', alignItems: 'center' };

export default function ReportsCard({ api, packageCode, today }) {
  const [date, setDate] = useState(today);
  const [weekEnding, setWeekEnding] = useState(today);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [withSummary, setWithSummary] = useState(false);
  const { enabled } = useAi();
  const query = (extra) => new URLSearchParams({ packageCode, ...extra }).toString();

  async function run(work) {
    setBusy(true);
    setError('');
    try {
      await work();
    } catch (e) {
      setError(e.message);
    }
    setBusy(false);
  }

  const showKm = () => run(async () => {
    setResult(null);
    setResult(await api(`/api/dashboard/km?${query({ date })}`));
  });

  const download = () => run(async () => {
    const pdf = await api(`/api/reports/weekly?${query(withSummary ? { weekEnding, aiSummary: 'true' } : { weekEnding })}`, { file: true });
    saveBlob(pdf, `roadflow-${packageCode}-week-${weekEnding}.pdf`);
  });

  return (
    <Paper sx={{ p: 2 }} data-testid="reports">
      <Stack spacing={2}>
        <Typography variant="h6" component="h2">Past progress and weekly report</Typography>
        {error && <Alert severity="error">{error}</Alert>}

        <Stack direction="row" spacing={2} useFlexGap sx={row}>
          <DateField label="Km done on" value={date} max={today} onChange={setDate} />
          <Button variant="outlined" disabled={busy || !date} onClick={showKm}>Show km</Button>
        </Stack>
        {result && (
          <Box>
            <Typography variant="subtitle2">Approved by the end of {result.date}</Typography>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>Layer</TableCell>
                    <TableCell align="right">Approved km</TableCell>
                    <TableCell align="right">Planned km</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {result.layers.map((l) => (
                    <TableRow key={l.code} data-testid={`past-${l.code}`}>
                      <TableCell>{l.name}</TableCell>
                      <TableCell align="right">{l.actualKm.toFixed(3)}</TableCell>
                      <TableCell align="right">{l.plannedKm?.toFixed(3) ?? '–'}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        <Stack direction="row" spacing={2} useFlexGap sx={row}>
          <DateField label="Week ending" value={weekEnding} max={today} onChange={setWeekEnding} />
          <Button variant="contained" disabled={busy || !weekEnding} onClick={download}>
            Download weekly PDF
          </Button>
          {enabled && (
            <FormControlLabel label="Include an AI summary in the PDF"
              control={<Checkbox checked={withSummary} onChange={(e) => setWithSummary(e.target.checked)} />} />
          )}
        </Stack>
        <WeekSummary key={`${packageCode}-${weekEnding}`} packageCode={packageCode}
          weekEnding={weekEnding} disabled={busy || !weekEnding} />
      </Stack>
    </Paper>
  );
}

import { useEffect, useState } from 'react';
import {
  Alert, Chip, LinearProgress, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from '@mui/material';
import {
  Bar, BarChart, CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts';
import { RejectionSummary } from './AiHelp.jsx';

const COLOUR = '#257de0';

const TREND = {
  IMPROVING: { label: 'Rejection rate is improving', color: 'success' },
  WORSENING: { label: 'Rejection rate is getting worse', color: 'error' },
  STEADY: { label: 'Rejection rate is steady', color: 'default' },
  NOT_ENOUGH_DATA: { label: 'Not enough history for a trend yet', color: 'default' },
};

function RateTable({ title, rows }) {
  return (
    <TableContainer>
      <Typography variant="subtitle2">{title}</Typography>
      <Table size="small">
        <TableHead>
          <TableRow>
            <TableCell>Name</TableCell>
            <TableCell align="right">Rejected</TableCell>
            <TableCell align="right">Decided</TableCell>
            <TableCell align="right">Rate</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {rows.filter((r) => r.decided > 0).map((r) => (
            <TableRow key={r.name} data-testid={`rate-${r.name}`}>
              <TableCell>{r.name}</TableCell>
              <TableCell align="right">{r.rejected}</TableCell>
              <TableCell align="right">{r.decided}</TableCell>
              <TableCell align="right">{r.percent.toFixed(1)}%</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
}

/** Why RFIs are turned down, and whether it is getting better. Figures come from the database. */
export default function RejectionInsights({ api, packageCode }) {
  const [scope, setScope] = useState(packageCode);
  const [data, setData] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    let stale = false;
    setData(null);
    const query = scope ? `?packageCode=${encodeURIComponent(scope)}` : '';
    api(`/api/dashboard/rejections${query}`)
      .then((d) => !stale && setData(d))
      .catch((e) => !stale && setError(e.message));
    return () => { stale = true; };
  }, [api, scope]);

  const trend = data && TREND[data.trend];
  return (
    <Paper sx={{ p: 2 }} data-testid="rejections">
      <Stack spacing={2}>
        <Stack direction="row" spacing={2} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
          <Typography variant="h6" component="h2" sx={{ flexGrow: 1 }}>Rejection insights</Typography>
          <TextField select size="small" label="Show" value={scope} sx={{ minWidth: 150 }}
            onChange={(e) => setScope(e.target.value)}>
            <MenuItem value="">All packages</MenuItem>
            <MenuItem value={packageCode}>{packageCode} only</MenuItem>
          </TextField>
        </Stack>
        {error && <Alert severity="error">{error}</Alert>}
        {!data && !error && <LinearProgress />}
        {data && data.decided === 0 && <Typography>No RFIs have been decided yet.</Typography>}
        {data && data.decided > 0 && (
          <>
            <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
              <Typography data-testid="rejection-total">
                {data.rejected} of {data.decided} decided RFIs had road rejected ({data.percent.toFixed(1)}%).
              </Typography>
              <Chip size="small" label={trend.label} color={trend.color} data-testid="rejection-trend" />
            </Stack>
            {data.categories.length > 0 && (
              <>
                <Typography variant="subtitle2">Rejections by reason</Typography>
                <div role="img" aria-label={`Rejections by reason: ${data.categories
                  .map((c) => `${c.category} ${c.count}`).join(', ')}`}
                  style={{ width: '100%', height: 30 + 38 * data.categories.length }}>
                  <ResponsiveContainer>
                    <BarChart data={data.categories} layout="vertical" margin={{ left: 24, right: 16 }}>
                      <CartesianGrid horizontal={false} stroke="#e6e8ec" />
                      <XAxis type="number" allowDecimals={false} />
                      <YAxis type="category" dataKey="category" width={150} />
                      <Tooltip />
                      <Bar dataKey="count" name="Rejections" fill={COLOUR} barSize={18}
                        radius={[0, 4, 4, 0]} isAnimationActive={false} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              </>
            )}
            {data.months.length > 1 && (
              <>
                <Typography variant="subtitle2">Rejection rate by month, %</Typography>
                <div role="img" aria-label={`Rejection rate by month: ${data.months
                  .map((m) => `${m.name} ${m.percent}%`).join(', ')}`}
                  style={{ width: '100%', height: 190 }}>
                  <ResponsiveContainer>
                    <LineChart data={data.months} margin={{ left: 0, right: 16 }}>
                      <CartesianGrid vertical={false} stroke="#e6e8ec" />
                      <XAxis dataKey="name" />
                      <YAxis domain={[0, 100]} unit="%" />
                      <Tooltip formatter={(v) => `${v}%`} />
                      <Line dataKey="percent" name="Rate" stroke={COLOUR} strokeWidth={2}
                        dot={{ r: 4 }} isAnimationActive={false} />
                    </LineChart>
                  </ResponsiveContainer>
                </div>
              </>
            )}
            <Stack direction={{ xs: 'column', md: 'row' }} spacing={3}>
              <RateTable title="By layer" rows={data.layers} />
              {data.packages.length > 1 && <RateTable title="By package" rows={data.packages} />}
            </Stack>
            <RejectionSummary packageCode={scope} enough={data.decided >= 5} />
          </>
        )}
      </Stack>
    </Paper>
  );
}

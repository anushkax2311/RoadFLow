import {
  Box, Chip, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow,
  Typography,
} from '@mui/material';
import {
  CartesianGrid, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts';

const ACTUAL = '#257de0';
const PLANNED = '#f47230';

const time = (date) => Date.parse(`${date}T00:00:00Z`);
const format = (options) => (t) =>
  new Intl.DateTimeFormat('en-IN', { timeZone: 'UTC', ...options }).format(t);
// "Dec ’26", so the year is not mistaken for a day of the month.
const shortMonth = format({ month: 'short' });
const monthLabel = (t) => `${shortMonth(t)} ’${String(new Date(t).getUTCFullYear()).slice(2)}`;
const dayLabel = format({ day: 'numeric', month: 'short', year: 'numeric' });

function Behind({ days }) {
  if (days === null) return <Chip size="small" label="No plan" variant="outlined" />;
  if (days === 0) return <Chip size="small" label="On or ahead of plan" color="success" />;
  return <Chip size="small" label={`${days} ${days === 1 ? 'day' : 'days'} behind`} color="error" />;
}

function monthStarts(from, to) {
  const out = [];
  const d = new Date(from);
  d.setUTCDate(1);
  while (d.getTime() <= to) {
    if (d.getTime() >= from) out.push(d.getTime());
    d.setUTCMonth(d.getUTCMonth() + 1);
  }
  return out;
}

/** Stretches a layer's lines across the shared time axis. */
function chartData(layer, from, to) {
  const data = layer.series.map((p) => ({ ...p, t: time(p.date) }));
  // Nothing was planned or approved before a layer's first point.
  if (data[0].t > from) data.unshift({ t: from, plannedKm: 0, actualKm: 0 });
  const last = data[data.length - 1];
  if (last.t < to) data.push({ t: to, plannedKm: last.plannedKm, actualKm: null });
  return data;
}

function Key({ colour, dashed, label }) {
  return (
    <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
      <svg width="24" height="8" aria-hidden="true">
        <line x1="0" y1="4" x2="24" y2="4" stroke={colour} strokeWidth="2"
          strokeDasharray={dashed ? '5 3' : undefined} />
      </svg>
      <Typography variant="body2">{label}</Typography>
    </Stack>
  );
}

export default function ProgressSection({ progress }) {
  // All charts share both axes, so layers can be compared.
  const points = progress.layers.flatMap((l) => l.series);
  const times = points.map((p) => time(p.date));
  const from = Math.min(...times);
  const to = Math.max(...times);
  const top = Math.max(1, Math.ceil(
    Math.max(...points.map((p) => Math.max(p.plannedKm, p.actualKm ?? 0)))));
  const ticks = monthStarts(from, to);

  return (
    <Paper sx={{ p: 2 }}>
      <Stack spacing={2}>
        <Typography variant="h6" component="h2">
          Planned against actual, as of {dayLabel(time(progress.today))}
        </Typography>
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>Layer</TableCell>
                <TableCell align="right">Approved km</TableCell>
                <TableCell align="right">Planned to date, km</TableCell>
                <TableCell>Schedule</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {progress.layers.map((l) => (
                <TableRow key={l.code} data-testid={`progress-${l.code}`}>
                  <TableCell>{l.name}</TableCell>
                  <TableCell align="right">{l.actualKm.toFixed(3)}</TableCell>
                  <TableCell align="right">{l.plannedKm?.toFixed(3) ?? '–'}</TableCell>
                  <TableCell><Behind days={l.daysBehind} /></TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>

        <Stack direction="row" spacing={3}>
          <Key colour={ACTUAL} label="Approved (actual)" />
          <Key colour={PLANNED} dashed label="Planned" />
        </Stack>
        <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr', lg: '1fr 1fr 1fr' } }}>
          {progress.layers.map((l) => (
            <Box key={l.code} sx={{ minWidth: 0 }}>
              <Typography variant="subtitle2">{l.name}, cumulative km</Typography>
              <ResponsiveContainer width="100%" height={180}>
                <LineChart data={chartData(l, from, to)}
                  margin={{ top: 8, right: 12, bottom: 0, left: 0 }}>
                  <CartesianGrid stroke="#eee" vertical={false} />
                  <XAxis dataKey="t" type="number" scale="time" domain={[from, to]} ticks={ticks}
                    tickFormatter={monthLabel} fontSize={11} minTickGap={8} />
                  <YAxis domain={[0, top]} width={32} fontSize={11} />
                  <Tooltip labelFormatter={dayLabel} formatter={(v) => `${v} km`} />
                  <ReferenceLine x={time(progress.today)} stroke="#999" strokeDasharray="2 2" />
                  {l.plannedKm !== null && (
                    <Line dataKey="plannedKm" name="Planned" stroke={PLANNED} strokeWidth={2}
                      strokeDasharray="5 3" dot={false} isAnimationActive={false} />
                  )}
                  <Line dataKey="actualKm" name="Approved" stroke={ACTUAL} strokeWidth={2}
                    type="stepAfter" dot={false} isAnimationActive={false} />
                </LineChart>
              </ResponsiveContainer>
            </Box>
          ))}
        </Box>
        <Typography variant="caption" color="text.secondary">
          Each month&apos;s plan is spread evenly over its days. Days behind counts the days on
          which the plan was already ahead of what is approved today. The grey dashed line is today.
        </Typography>
      </Stack>
    </Paper>
  );
}

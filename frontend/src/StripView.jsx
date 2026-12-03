import { useState } from 'react';
import {
  Alert, Box, Button, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow,
  ToggleButton, ToggleButtonGroup, Typography,
} from '@mui/material';
import { HATCH, STATES, axisTicks, jumpLabel, kmLabel } from './stripCommon.js';
import { exportStripPng } from './stripExport.js';

const ROW = 34;
const BAR = 24;
const TICK_METRES = { 1: 2000, 4: 1000, 10: 500 };
const HEAD = 18; // room above the bars for the realignment label

function Hatch() {
  return (
    <defs>
      <pattern id="rejected-hatch" width="6" height="6" patternUnits="userSpaceOnUse"
        patternTransform="rotate(45)">
        <rect width="6" height="6" fill={HATCH.colour} />
        <line x1="0" y1="0" x2="0" y2="6" stroke={HATCH.stripe} strokeWidth="2.5" />
      </pattern>
    </defs>
  );
}

export default function StripView({ strip }) {
  const [zoom, setZoom] = useState(1);
  const [picked, setPicked] = useState(null); // { code, metre }
  const [exportError, setExportError] = useState('');

  // The top of the road is shown at the top.
  const layers = [...strip.layers].reverse();
  const percent = (m) => `${(m / strip.lengthM) * 100}%`;
  const ticks = axisTicks(strip, TICK_METRES[zoom], TICK_METRES[zoom] / 4);
  const jump = jumpLabel(strip);
  const head = jump ? HEAD : 0;

  const layer = layers.find((l) => l.code === picked?.code);
  // Found by position, so the selection survives a refresh that changes the segments.
  const segment = layer?.segments.find((s) => s.fromM <= picked.metre && picked.metre < s.toM);

  return (
    <Paper sx={{ p: 2 }}>
      <Stack spacing={2}>
        <Stack direction="row" useFlexGap spacing={2} sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
          <Typography variant="h6" component="h2" sx={{ flexGrow: 1 }}>Strip view</Typography>
          <ToggleButtonGroup size="small" exclusive value={zoom} aria-label="Zoom"
            onChange={(_, value) => value && setZoom(value)}>
            {[1, 4, 10].map((z) => <ToggleButton key={z} value={z}>{z}×</ToggleButton>)}
          </ToggleButtonGroup>
          <Button size="small" variant="outlined" onClick={() => {
            setExportError('');
            exportStripPng(strip).catch((e) => setExportError(e.message));
          }}>
            Export PNG
          </Button>
        </Stack>
        {exportError && <Alert severity="error">{exportError}</Alert>}

        <Box sx={{ display: 'flex', gap: 1 }}>
          <Box sx={{ flexShrink: 0 }}>
            <Box sx={{ height: head }} />
            {layers.map((l) => (
              <Typography key={l.code} variant="body2" sx={{ height: ROW, lineHeight: `${BAR}px` }}>
                {l.name}
              </Typography>
            ))}
          </Box>
          <Box sx={{ overflowX: 'auto', flexGrow: 1, minWidth: 0 }}>
            <Box sx={{ width: `${zoom * 100}%`, minWidth: 480, px: 3, boxSizing: 'border-box' }}>
              <svg width="100%" height={head + layers.length * ROW + 20} style={{ overflow: 'visible', display: 'block' }}>
                <Hatch />
                <svg y={head} width="100%" style={{ overflow: 'visible' }}>
                {layers.map((l, row) => l.segments.map((s) => {
                  const text = `${l.name} ${s.from} to ${s.to}: ${STATES[s.state].label}`;
                  const selected = layer?.code === l.code && segment?.fromM === s.fromM;
                  const pick = () => setPicked({ code: l.code, metre: s.fromM });
                  return (
                    <rect key={`${l.code}-${s.fromM}`} x={percent(s.fromM)} y={row * ROW}
                      width={percent(s.toM - s.fromM)} height={BAR} fill={STATES[s.state].fill}
                      stroke={selected ? '#191919' : '#fff'} strokeWidth={selected ? 3 : 1}
                      role="button" tabIndex={0} aria-label={text} aria-pressed={selected}
                      style={{ cursor: 'pointer' }} onClick={pick}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); pick(); }
                      }}>
                      <title>{text}</title>
                    </rect>
                  );
                }))}
                {ticks.map((t) => (
                  <text key={t.m} x={percent(t.m)} y={layers.length * ROW + 12} textAnchor="middle"
                    fontSize="11" fill="#666">
                    {t.label}
                  </text>
                ))}
                {jump && (
                  <g data-testid="realignment">
                    <line x1={percent(strip.jumpAtM)} x2={percent(strip.jumpAtM)} y1={-4}
                      y2={layers.length * ROW - 6} stroke="#191919" strokeWidth="1.5"
                      strokeDasharray="4 3" pointerEvents="none" />
                    <text x={percent(strip.jumpAtM)} y={-7} textAnchor="middle" fontSize="11"
                      fill="#191919">
                      {jump}
                    </text>
                  </g>
                )}
                </svg>
              </svg>
            </Box>
          </Box>
          <Box sx={{ flexShrink: 0, textAlign: 'right' }}>
            <Box sx={{ height: head }} />
            {layers.map((l) => (
              <Typography key={l.code} variant="body2" data-testid={`km-${l.code}`}
                sx={{ height: ROW, lineHeight: `${BAR}px` }}>
                {kmLabel(l.approvedKm)}
              </Typography>
            ))}
          </Box>
        </Box>

        <Stack direction="row" useFlexGap spacing={2} sx={{ flexWrap: 'wrap' }}>
          {Object.entries(STATES).map(([key, s]) => (
            <Stack key={key} direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
              <svg width="14" height="14" aria-hidden="true"><rect width="14" height="14" fill={s.fill} /></svg>
              <Typography variant="body2">{s.label}</Typography>
            </Stack>
          ))}
        </Stack>

        {!segment && (
          <Typography variant="body2" color="text.secondary">
            Select a stretch to list its RFIs.
          </Typography>
        )}
        {segment && (
          <Box data-testid="segment-details">
            <Typography variant="subtitle1">
              {layer.name}, {segment.from} to {segment.to}: {STATES[segment.state].label}
            </Typography>
            {segment.rfis.length === 0 ? (
              <Typography variant="body2">No RFIs on this stretch.</Typography>
            ) : (
              <TableContainer>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      {['RFI', 'Requested', 'Status', 'Approved'].map((h) => <TableCell key={h}>{h}</TableCell>)}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {segment.rfis.map((r) => (
                      <TableRow key={r.revisionId}>
                        <TableCell>{r.reference}</TableCell>
                        <TableCell>{r.from} to {r.to}</TableCell>
                        <TableCell>{r.status}{r.atRisk ? ' (at risk)' : ''}</TableCell>
                        <TableCell>{r.approved ?? '–'}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </Box>
        )}
      </Stack>
    </Paper>
  );
}

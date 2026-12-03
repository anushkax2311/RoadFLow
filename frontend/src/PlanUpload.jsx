import { useState } from 'react';
import { Alert, Button, Paper, Stack, Typography } from '@mui/material';

export default function PlanUpload({ api, onLoaded }) {
  const [message, setMessage] = useState(null);
  const [busy, setBusy] = useState(false);

  async function upload(event) {
    const input = event.target;
    const file = input.files[0];
    if (!file) return;
    setBusy(true);
    setMessage(null);
    try {
      const result = await api('/api/plan', { method: 'POST', body: { csv: await file.text() } });
      setMessage({
        severity: 'success',
        text: `Plan loaded: ${result.added} added, ${result.changed} changed, ${result.unchanged} unchanged.`,
      });
      onLoaded();
    } catch (e) {
      setMessage({ severity: 'error', text: e.message });
    }
    input.value = ''; // lets the same file be chosen again
    setBusy(false);
  }

  return (
    <Paper sx={{ p: 2 }}>
      <Stack spacing={1} sx={{ alignItems: 'flex-start' }}>
        <Typography variant="h6" component="h2">Monthly plan</Typography>
        <Typography variant="body2">
          CSV columns: package,layer,month,planned_km (for example PKG-1,GSB,2026-12,1.5). Each
          row replaces that month&apos;s figure; other months are kept.
        </Typography>
        <Button variant="contained" component="label" disabled={busy}>
          Upload plan
          <input type="file" accept=".csv,text/csv" hidden onChange={upload} />
        </Button>
        {message && <Alert severity={message.severity}>{message.text}</Alert>}
      </Stack>
    </Paper>
  );
}

import { useState } from 'react';
import { Alert, Box, Button, Paper, Stack, TextField, Typography } from '@mui/material';
import { createApi } from './api.js';

export default function LoginPage({ onLogin, notice }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      const session = await createApi()('/api/auth/login', {
        method: 'POST',
        body: { username: username.trim(), password },
      });
      onLogin(session);
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  }

  return (
    <Box sx={{ display: 'flex', justifyContent: 'center', px: 2, pt: 8 }}>
      <Paper sx={{ p: 4, width: '100%', maxWidth: 380 }}>
        <Stack component="form" spacing={2} onSubmit={submit}>
          <Typography variant="h5" component="h1">RoadFlow</Typography>
          {notice && <Alert severity="info">{notice}</Alert>}
          {error && <Alert severity="error">{error}</Alert>}
          <TextField label="Username" value={username} autoFocus required
            autoComplete="username" onChange={(e) => setUsername(e.target.value)} />
          <TextField label="Password" type="password" value={password} required
            autoComplete="current-password" onChange={(e) => setPassword(e.target.value)} />
          <Button type="submit" variant="contained" disabled={busy}>Log in</Button>
        </Stack>
      </Paper>
    </Box>
  );
}

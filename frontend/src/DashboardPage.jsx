import { useEffect, useState } from 'react';
import { Alert, Button, LinearProgress, MenuItem, Stack, TextField, Typography } from '@mui/material';
import { AskPanel } from './AiHelp.jsx';
import PlanUpload from './PlanUpload.jsx';
import ProgressSection from './ProgressSection.jsx';
import RejectionInsights from './RejectionInsights.jsx';
import ReportsCard from './ReportsCard.jsx';
import StripView from './StripView.jsx';
import StuckSection from './StuckSection.jsx';

export default function DashboardPage({ api, user }) {
  const [packages, setPackages] = useState([]);
  const [packageCode, setPackageCode] = useState('');
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const refresh = () => setReload((n) => n + 1);

  useEffect(() => {
    api('/api/packages')
      .then((list) => {
        setPackages(list);
        setPackageCode((current) => current || list[0]?.code || '');
      })
      .catch((e) => setError(e.message));
  }, [api, reload]);

  useEffect(() => {
    if (!packageCode) return undefined;
    let stale = false; // ignore a slow reply for a package that is no longer selected
    const query = `?packageCode=${encodeURIComponent(packageCode)}`;
    Promise.all(['strip', 'progress', 'stuck'].map((name) => api(`/api/dashboard/${name}${query}`)))
      .then(([strip, progress, stuck]) => {
        if (stale) return;
        setData({ strip, progress, stuck });
        setError('');
      })
      .catch((e) => !stale && setError(e.message));
    return () => { stale = true; };
  }, [api, packageCode, reload]);

  const current = data?.strip.packageCode === packageCode ? data : null;

  return (
    <Stack spacing={2}>
      <Stack direction="row" spacing={2} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
        <Typography variant="h5" component="h1" sx={{ flexGrow: 1 }}>Dashboard</Typography>
        <TextField select size="small" label="Package" value={packageCode} sx={{ minWidth: 140 }}
          onChange={(e) => setPackageCode(e.target.value)}>
          {packages.map((p) => <MenuItem key={p.code} value={p.code}>{p.code}</MenuItem>)}
        </TextField>
        <Button variant="outlined" onClick={refresh}>Refresh</Button>
      </Stack>
      <AskPanel />
      {error && <Alert severity="error">{error}</Alert>}
      {!current && !error && <LinearProgress />}
      {current && (
        <>
          <StripView key={packageCode} strip={current.strip} />
          <ProgressSection progress={current.progress} />
          <StuckSection stuck={current.stuck} />
          <RejectionInsights key={`rejections-${packageCode}-${reload}`} api={api} packageCode={packageCode} />
          <ReportsCard key={`reports-${packageCode}`} api={api} packageCode={packageCode}
            today={current.progress.today} />
        </>
      )}
      {user.role === 'PM' && <PlanUpload api={api} onLoaded={refresh} />}
    </Stack>
  );
}

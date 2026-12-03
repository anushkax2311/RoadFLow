import { lazy, Suspense, useCallback, useMemo, useState } from 'react';
import {
  AppBar, Button, Container, LinearProgress, Tab, Tabs, Toolbar, Typography,
} from '@mui/material';
import { createApi, loadSession, saveSession } from './api.js';
import { AiProvider } from './AiHelp.jsx';
import LoginPage from './LoginPage.jsx';
import RfiPage from './RfiPage.jsx';

// Loaded on demand, so the chart library is not downloaded by contractors.
const DashboardPage = lazy(() => import('./DashboardPage.jsx'));
const AdminPage = lazy(() => import('./AdminPage.jsx'));

const startView = (role) => ({ PM: 'dashboard', ADMIN: 'admin' }[role] ?? 'rfis');
const PAGES = { dashboard: DashboardPage, rfis: RfiPage, admin: AdminPage };

export default function App() {
  const [session, setSession] = useState(loadSession);
  const [notice, setNotice] = useState('');
  const [chosen, setChosen] = useState(null);

  const change = useCallback((next, message = '') => {
    saveSession(next);
    setNotice(message);
    setChosen(null);
    setSession(next);
  }, []);

  const api = useMemo(
    () => createApi(session?.token,
      () => change(null, 'Your session ended. Please log in again.')),
    [session?.token, change],
  );

  if (!session) return <LoginPage onLogin={change} notice={notice} />;

  const { user, token } = session;
  const hasDashboard = user.role !== 'CONTRACTOR';
  const view = hasDashboard ? chosen ?? startView(user.role) : 'rfis';
  const Page = PAGES[view];

  return (
    <>
      <AppBar position="static">
        <Toolbar sx={{ gap: 2 }}>
          <Typography variant="h6" sx={{ flexGrow: 1 }}>RoadFlow</Typography>
          <Typography variant="body2">
            {user.fullName} ({user.role.toLowerCase()})
          </Typography>
          <Button color="inherit" onClick={() => change(null)}>Log out</Button>
        </Toolbar>
        {hasDashboard && (
          <Tabs value={view} onChange={(_, v) => setChosen(v)} textColor="inherit"
            sx={{ px: 1, '& .MuiTabs-indicator': { backgroundColor: '#fff' } }}>
            <Tab value="dashboard" label="Dashboard" />
            <Tab value="rfis" label="RFIs" />
            {user.role === 'ADMIN' && <Tab value="admin" label="Admin" />}
          </Tabs>
        )}
      </AppBar>
      <Container maxWidth="lg" sx={{ py: 3, px: 2 }}>
        <AiProvider key={token} api={api}>
          <Suspense fallback={<LinearProgress />}>
            <Page key={token} api={api} user={user} />
          </Suspense>
        </AiProvider>
      </Container>
    </>
  );
}

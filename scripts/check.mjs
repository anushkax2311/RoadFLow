// Checks a running backend (demo profile) over HTTP. Changes no data.
//   node scripts/check.mjs
const base = process.env.API_URL ?? 'http://localhost:8080';

async function call(path, { token, body } = {}) {
  const res = await fetch(base + path, {
    method: body ? 'POST' : 'GET',
    headers: {
      ...(body && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: `Bearer ${token}` }),
    },
    body: body && JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, data: text ? JSON.parse(text) : null };
}

function check(name, ok, got) {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}`);
  if (!ok) {
    console.log('      got:', got.status, JSON.stringify(got.data));
    process.exitCode = 1;
  }
}

const noToken = await call('/api/rfis');
check('requests without a token are refused', noToken.status === 401, noToken);

const wrong = await call('/api/auth/login', { body: { username: 'contractor', password: 'nope' } });
check('wrong password is refused', wrong.status === 401, wrong);

const login = await call('/api/auth/login', {
  body: { username: 'contractor', password: 'password123' },
});
check('contractor can log in', login.status === 200 && !!login.data?.token, login);
const token = login.data?.token;

const me = await call('/api/me', { token });
check('token identifies the user', me.data?.role === 'CONTRACTOR', me);

const list = await call('/api/rfis?packageCode=PKG-1', { token });
check('RFIs are listed', list.status === 200 && list.data.length >= 4, list);

const refused = await call('/api/rfis', {
  token,
  body: { packageCode: 'PKG-1', layerCode: 'WMM', from: '10+000', to: '11+000', submit: true },
});
check(
  'WMM request is refused, naming the gap',
  refused.status === 422 && refused.data?.message === 'GSB not approved on 10+500 to 10+700',
  refused,
);

const hidden = await call('/api/dashboard/strip?packageCode=PKG-1', { token });
check('contractors cannot open the dashboard', hidden.status === 403, hidden);

const manager = await call('/api/auth/login', {
  body: { username: 'pm', password: 'password123' },
});
const pm = manager.data?.token;

const strip = await call('/api/dashboard/strip?packageCode=PKG-1', { token: pm });
check('strip view lists six layers', strip.data?.layers?.length === 6, strip);

const progress = await call('/api/dashboard/progress?packageCode=PKG-1', { token: pm });
check(
  'progress has dates as text',
  /^\d{4}-\d\d-\d\d$/.test(progress.data?.today ?? ''),
  progress,
);

const stuck = await call('/api/dashboard/stuck?packageCode=PKG-1', { token: pm });
check(
  'stuck stretches include 10+500 to 10+700',
  !!stuck.data?.stretches?.some((s) => s.from === '10+500' && s.to === '10+700'),
  stuck,
);

const missing = await call('/api/dashboard/strip', { token: pm });
check('a missing package gives a readable error', missing.status === 400, missing);

const notAdmin = await call('/api/admin/users', { token: pm });
check('only admins can list users', notAdmin.status === 403, notAdmin);

const boss = await call('/api/auth/login', {
  body: { username: 'admin', password: 'password123' },
});
const users = await call('/api/admin/users', { token: boss.data?.token });
check('admin can list users', users.status === 200 && users.data.length >= 5, users);

const past = await call('/api/dashboard/km?packageCode=PKG-1&date=2000-01-01', { token: pm });
check('nothing was approved on a long-past date', past.data?.layers?.[0]?.actualKm === 0, past);

const report = await fetch(`${base}/api/reports/weekly?packageCode=PKG-1`, {
  headers: { Authorization: `Bearer ${pm}` },
});
const bytes = Buffer.from(await report.arrayBuffer());
check(
  'weekly report downloads as a PDF',
  report.status === 200 && bytes.subarray(0, 5).toString() === '%PDF-',
  { status: report.status, data: bytes.subarray(0, 200).toString() },
);

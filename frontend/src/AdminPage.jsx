import { useCallback, useEffect, useState } from 'react';
import {
  Alert, Box, Button, Chip, FormControlLabel, LinearProgress, MenuItem, Paper, Stack, Switch,
  Tab, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Tabs, TextField,
  Typography,
} from '@mui/material';
import { FormDialog } from './dialogs.jsx';
import { dateTime } from './format.js';

const ROLES = { CONTRACTOR: 'Contractor', ENGINEER: 'Engineer', PM: 'Project manager', ADMIN: 'Admin' };

function Section({ title, action, note, columns, children }) {
  return (
    <Paper sx={{ p: 2 }}>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 1 }}>
        <Typography variant="h6" component="h2" sx={{ flexGrow: 1 }}>{title}</Typography>
        {action}
      </Stack>
      {note && <Typography variant="body2" color="text.secondary" gutterBottom>{note}</Typography>}
      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>{columns.map((c) => <TableCell key={c}>{c}</TableCell>)}</TableRow>
          </TableHead>
          <TableBody>{children}</TableBody>
        </Table>
      </TableContainer>
    </Paper>
  );
}

function RoleField({ value, onChange, disabled, help }) {
  return (
    <TextField select label="Role" value={value} disabled={disabled} helperText={help}
      onChange={(e) => onChange(e.target.value)}>
      {Object.entries(ROLES).map(([role, label]) => <MenuItem key={role} value={role}>{label}</MenuItem>)}
    </TextField>
  );
}

function PasswordField({ label, value, onChange }) {
  return (
    <TextField label={label} type="password" value={value} required autoComplete="new-password"
      helperText="8 to 72 characters" onChange={(e) => onChange(e.target.value)} />
  );
}

function NewUserDialog({ onSave, onClose }) {
  const [username, setUsername] = useState('');
  const [fullName, setFullName] = useState('');
  const [role, setRole] = useState('CONTRACTOR');
  const [password, setPassword] = useState('');
  return (
    <FormDialog title="New user" onClose={onClose} actions={[{
      label: 'Create', run: () => onSave({ username, fullName, role, password }),
    }]}>
      <TextField label="Username" value={username} required autoComplete="off"
        helperText="Lowercase letters, numbers, dot, dash or underscore"
        onChange={(e) => setUsername(e.target.value)} />
      <TextField label="Full name" value={fullName} required onChange={(e) => setFullName(e.target.value)} />
      <RoleField value={role} onChange={setRole} />
      <PasswordField label="Password" value={password} onChange={setPassword} />
    </FormDialog>
  );
}

function EditUserDialog({ user, self, onSave, onClose }) {
  const [fullName, setFullName] = useState(user.fullName);
  const [role, setRole] = useState(user.role);
  const [active, setActive] = useState(user.active);
  let help;
  if (self) help = 'You cannot change your own role';
  else if (user.roleLocked) help = 'Fixed: this account has recorded work';
  return (
    <FormDialog title={`Edit ${user.username}`} onClose={onClose}
      actions={[{ label: 'Save', run: () => onSave({ fullName, role, active }) }]}>
      <TextField label="Full name" value={fullName} required onChange={(e) => setFullName(e.target.value)} />
      <RoleField value={role} onChange={setRole} disabled={self || user.roleLocked} help={help} />
      <FormControlLabel label="Active (can log in)" control={(
        <Switch checked={active} disabled={self} onChange={(e) => setActive(e.target.checked)} />
      )} />
    </FormDialog>
  );
}

function PasswordDialog({ user, onSave, onClose }) {
  const [password, setPassword] = useState('');
  return (
    <FormDialog title={`New password for ${user.username}`} onClose={onClose}
      actions={[{ label: 'Set password', run: () => onSave({ password }) }]}>
      <PasswordField label="New password" value={password} onChange={setPassword} />
    </FormDialog>
  );
}

/** Adds a package or layer, or renames one when {@code item} is given. */
function NameDialog({ kind, item, onSave, onClose }) {
  const [code, setCode] = useState(item?.code ?? '');
  const [name, setName] = useState(item?.name ?? '');
  return (
    <FormDialog title={item ? `Rename ${item.code}` : `New ${kind}`} onClose={onClose}
      actions={[{ label: 'Save', run: () => onSave(item ? { name } : { code, name }) }]}>
      <TextField label="Code" value={code} required disabled={!!item}
        helperText={item ? 'Codes cannot change, because RFI numbers use them' : 'Letters, numbers or dashes'}
        onChange={(e) => setCode(e.target.value.toUpperCase())} />
      <TextField label="Name" value={name} required onChange={(e) => setName(e.target.value)} />
    </FormDialog>
  );
}

function RealignmentDialog({ item, onSave, onClose }) {
  const [jumpAt, setJumpAt] = useState(item.jumpAt ?? '');
  const [backTo, setBackTo] = useState(item.backTo ?? '');
  return (
    <FormDialog title={`Realignment of ${item.code}`} onClose={onClose}
      actions={[{ label: 'Save', run: () => onSave({ jumpAt, backTo }) }]}>
      <Typography variant="body2">
        Where the chainage jumps back. Leave both empty if it runs straight through. This can be
        changed only before the first RFI on the package.
      </Typography>
      <TextField label="Chainage jumps at" placeholder="14+600" value={jumpAt}
        onChange={(e) => setJumpAt(e.target.value)} />
      <TextField label="Back to" placeholder="14+450" value={backTo}
        onChange={(e) => setBackTo(e.target.value)} />
    </FormDialog>
  );
}

/** Optional rules. Each is switched off by 0. */
function RulesTab({ setup, onMinimum, onCuring }) {
  return (
    <Stack spacing={2}>
      <Paper sx={{ p: 2 }}>
        <Typography variant="h6" component="h2">Minimum RFI length</Typography>
        <Typography variant="body2" color="text.secondary" gutterBottom>
          A shorter RFI is accepted only if it fills a whole gap between approved stretches, or
          resubmits exactly a piece that was rejected. 0 switches the rule off.
        </Typography>
        <NumberSetting key={setup.minLengthM} label="Minimum length (m)" value={setup.minLengthM}
          max={1000} onSave={onMinimum} />
      </Paper>
      <Section title="Curing time"
        note="Hours to wait after a layer is approved before the next layer can be requested on that stretch. 0 means no wait."
        columns={['Layer', 'Wait before the next layer']}>
        {/* The top layer has nothing above it. */}
        {setup.layers.slice(0, -1).reverse().map((l) => (
          <TableRow key={l.code}>
            <TableCell>{l.name}</TableCell>
            <TableCell>
              <NumberSetting key={l.waitHours} label={`${l.code} hours`} value={l.waitHours}
                max={720} onSave={(hours) => onCuring(l.code, hours)} />
            </TableCell>
          </TableRow>
        ))}
      </Section>
    </Stack>
  );
}

/** A whole number with its own Save button. Errors appear under the field. */
function NumberSetting({ label, value, max, onSave }) {
  const [text, setText] = useState(String(value));
  const [error, setError] = useState('');

  async function submit(e) {
    e.preventDefault();
    setError('');
    try {
      await onSave(Number(text));
    } catch (failure) {
      setError(failure.message);
    }
  }

  return (
    <Box component="form" onSubmit={submit}
      sx={{ display: 'flex', gap: 1, alignItems: 'flex-start', mt: 1 }}>
      <TextField size="small" type="number" label={label} value={text} required
        error={!!error} helperText={error} sx={{ width: 220 }}
        slotProps={{ htmlInput: { min: 0, max, step: 1 } }}
        onChange={(e) => setText(e.target.value)} />
      <Button type="submit" variant="outlined" disabled={Number(text) === value}
        aria-label={`Save ${label}`}>
        Save
      </Button>
    </Box>
  );
}

export default function AdminPage({ api, user: me }) {
  const [tab, setTab] = useState('users');
  const [data, setData] = useState(null);
  const [message, setMessage] = useState(null);
  const [dialog, setDialog] = useState(null);

  const refresh = useCallback(async () => {
    try {
      const [users, setup, changes] = await Promise.all(
        ['users', 'setup', 'changes'].map((name) => api(`/api/admin/${name}`)));
      setData({ users, setup, changes });
    } catch (e) {
      setMessage({ severity: 'error', text: e.message });
    }
  }, [api]);

  useEffect(() => { refresh(); }, [refresh]);

  async function save(path, body, success, method = 'POST') {
    setMessage(null);
    try {
      await api(`/api/admin/${path}`, { method, body });
    } catch (e) {
      if (e.status === 409) setMessage({ severity: 'error', text: e.message });
      throw e;
    }
    setMessage({ severity: 'success', text: success });
    await refresh();
  }

  function move(index, step) {
    const codes = data.setup.layers.map((l) => l.code);
    [codes[index], codes[index + step]] = [codes[index + step], codes[index]];
    save('layer-order', { codes }, 'Layer order updated', 'PUT')
      .catch((e) => setMessage({ severity: 'error', text: e.message }));
  }

  const close = () => setDialog(null);
  const add = (label, next) => <Button variant="contained" onClick={() => setDialog(next)}>{label}</Button>;
  const link = (label, next) => <Button size="small" onClick={() => setDialog(next)}>{label}</Button>;

  return (
    <Stack spacing={2}>
      <Typography variant="h5" component="h1">Admin</Typography>
      <Tabs value={tab} onChange={(_, v) => { setTab(v); setMessage(null); }} variant="scrollable">
        <Tab value="users" label="Users" />
        <Tab value="packages" label="Packages" />
        <Tab value="layers" label="Layers" />
        <Tab value="rules" label="RFI rules" />
        <Tab value="changes" label="Change log" />
      </Tabs>
      {message && <Alert severity={message.severity} onClose={() => setMessage(null)}>{message.text}</Alert>}
      {!data && <LinearProgress />}

      {data && tab === 'users' && (
        <Section title="Users" action={add('New user', { type: 'newUser' })}
          columns={['Username', 'Full name', 'Role', 'Status', 'Actions']}>
          {data.users.map((u) => (
            <TableRow key={u.id}>
              <TableCell>{u.username}</TableCell>
              <TableCell>{u.fullName}</TableCell>
              <TableCell>{ROLES[u.role]}</TableCell>
              <TableCell>
                <Chip size="small" label={u.active ? 'Active' : 'Deactivated'}
                  color={u.active ? 'success' : 'default'} />
              </TableCell>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>
                {link('Edit', { type: 'editUser', item: u })}
                {link('Password', { type: 'password', item: u })}
              </TableCell>
            </TableRow>
          ))}
        </Section>
      )}

      {data && tab === 'packages' && (
        <Section title="Packages" action={add('New package', { type: 'package' })}
          note="Every package runs from 0+000 to 20+000. A realignment adds road where the chainage jumps back."
          columns={['Code', 'Name', 'Chainage', 'Realignment', 'Actions']}>
          {data.setup.packages.map((p) => (
            <TableRow key={p.code}>
              <TableCell>{p.code}</TableCell>
              <TableCell>{p.name}</TableCell>
              <TableCell>{p.start} to {p.end}</TableCell>
              <TableCell>{p.jumpAt ? `${p.jumpAt} back to ${p.backTo}` : '–'}</TableCell>
              <TableCell>
                {link('Rename', { type: 'package', item: p })}
                {link('Realignment', { type: 'realignment', item: p })}
              </TableCell>
            </TableRow>
          ))}
        </Section>
      )}

      {data && tab === 'layers' && (
        <Section title="Layers" action={add('New layer', { type: 'layer' })}
          note={data.setup.layerOrderLocked
            ? 'The top of the road is listed first. The order is fixed because RFIs exist; new layers are added on top.'
            : 'The top of the road is listed first. Move layers before the first RFI is raised.'}
          columns={['Position', 'Code', 'Name', 'Actions']}>
          {data.setup.layers.map((l, i) => ({ ...l, i })).reverse().map(({ i, ...l }) => (
            <TableRow key={l.code}>
              <TableCell>{l.seq}</TableCell>
              <TableCell>{l.code}</TableCell>
              <TableCell>{l.name}</TableCell>
              <TableCell>
                <Box sx={{ display: 'flex', flexWrap: 'wrap' }}>
                  {link('Rename', { type: 'layer', item: l })}
                  {!data.setup.layerOrderLocked && (
                    <>
                      <Button size="small" disabled={i === data.setup.layers.length - 1}
                        aria-label={`Move ${l.code} up`} onClick={() => move(i, 1)}>Move up</Button>
                      <Button size="small" disabled={i === 0} aria-label={`Move ${l.code} down`}
                        onClick={() => move(i, -1)}>Move down</Button>
                    </>
                  )}
                </Box>
              </TableCell>
            </TableRow>
          ))}
        </Section>
      )}

      {data && tab === 'rules' && (
        <RulesTab setup={data.setup}
          onMinimum={(metres) => save('minimum-length', { metres },
            metres ? `Minimum length set to ${metres} m` : 'Minimum length switched off', 'PUT')}
          onCuring={(code, hours) => save(`layers/${code}/curing`, { hours },
            `Curing time for ${code} set to ${hours} hours`, 'PUT')} />
      )}

      {data && tab === 'changes' && (
        <Section title="Change log" note="The latest 200 changes to users, packages, layers, rules and plans. RFI changes are in each RFI's history."
          columns={['When', 'Who', 'What', 'Field', 'Old', 'New']}>
          {data.changes.map((c, i) => (
            <TableRow key={i}>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>{dateTime(c.at)}</TableCell>
              <TableCell>{c.who}</TableCell>
              <TableCell>{c.what}</TableCell>
              <TableCell>{c.field}</TableCell>
              <TableCell>{c.oldValue ?? '–'}</TableCell>
              <TableCell>{c.newValue ?? '–'}</TableCell>
            </TableRow>
          ))}
          {data.changes.length === 0 && (
            <TableRow><TableCell colSpan={6}>No changes yet.</TableCell></TableRow>
          )}
        </Section>
      )}

      {dialog?.type === 'newUser' && (
        <NewUserDialog onClose={close}
          onSave={(body) => save('users', body, `User ${body.username} created`)} />
      )}
      {dialog?.type === 'editUser' && (
        <EditUserDialog user={dialog.item} self={dialog.item.id === me.id} onClose={close}
          onSave={(body) => save(`users/${dialog.item.id}`, body, `${dialog.item.username} updated`, 'PUT')} />
      )}
      {dialog?.type === 'password' && (
        <PasswordDialog user={dialog.item} onClose={close}
          onSave={(body) => save(`users/${dialog.item.id}/password`, body, `Password changed for ${dialog.item.username}`)} />
      )}
      {dialog?.type === 'realignment' && (
        <RealignmentDialog item={dialog.item} onClose={close}
          onSave={(body) => save(`packages/${dialog.item.code}/realignment`, body,
            `Realignment of ${dialog.item.code} saved`, 'PUT')} />
      )}
      {(dialog?.type === 'package' || dialog?.type === 'layer') && (
        <NameDialog kind={dialog.type} item={dialog.item} onClose={close}
          onSave={(body) => {
            const base = `${dialog.type}s`;
            return dialog.item
              ? save(`${base}/${dialog.item.code}`, body, `${dialog.item.code} renamed`, 'PUT')
              : save(base, body, `${body.code} added`);
          }} />
      )}
    </Stack>
  );
}

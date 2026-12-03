import { createContext, useContext, useEffect, useState } from 'react';
import {
  Alert, Button, Chip, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow,
  TextField, Typography,
} from '@mui/material';

// Whether the server has a Gemini key. Without one, no AI button is shown at all.
const AiContext = createContext({ api: null, enabled: false });

export function AiProvider({ api, children }) {
  const [enabled, setEnabled] = useState(false);
  useEffect(() => {
    let current = true;
    api('/api/ai/status')
      .then((s) => current && setEnabled(s.enabled === true))
      .catch(() => current && setEnabled(false));
    return () => { current = false; };
  }, [api]);
  return <AiContext.Provider value={{ api, enabled }}>{children}</AiContext.Provider>;
}

export const useAi = () => useContext(AiContext);

/** Runs an AI request and keeps its answer or its error. The answer is shown as plain text. */
function useAiAction(call) {
  const [state, setState] = useState({ busy: false, text: '', error: '' });
  async function run() {
    setState({ busy: true, text: '', error: '' });
    try {
      const reply = await call();
      setState({ busy: false, text: reply.text, error: '' });
    } catch (e) {
      setState({ busy: false, text: '', error: e.message });
    }
  }
  return [state, run];
}

function Answer({ state, label }) {
  return (
    <>
      {state.text && (
        <Alert severity="info" icon={false} data-testid="ai-answer"
          sx={{ whiteSpace: 'pre-wrap' }}>
          {state.text}
          <br />
          <small>{label}</small>
        </Alert>
      )}
      {state.error && <Alert severity="warning" data-testid="ai-error">{state.error}</Alert>}
    </>
  );
}

/** Under a refusal message: restates it in simple words. The refusal itself stays as it was. */
export function ExplainRefusal({ text }) {
  const { api, enabled } = useContext(AiContext);
  const [state, run] = useAiAction(
    () => api('/api/ai/explain', { method: 'POST', body: { text } }));
  if (!enabled || !text) return null;
  return (
    <Stack spacing={1} sx={{ alignItems: 'flex-start' }}>
      <Button size="small" disabled={state.busy} onClick={run}>
        {state.busy ? 'Explaining…' : 'Explain simply'}
      </Button>
      <Answer state={state} label="Written by AI (Gemini) from the message above. The message is the rule." />
    </Stack>
  );
}

/** Next to the weekly PDF: a short paragraph about the week's figures. */
export function WeekSummary({ packageCode, weekEnding, disabled }) {
  const { api, enabled } = useContext(AiContext);
  const query = new URLSearchParams({ packageCode, weekEnding }).toString();
  const [state, run] = useAiAction(() => api(`/api/ai/weekly-summary?${query}`));
  if (!enabled) return null;
  return (
    <Stack spacing={1} sx={{ alignItems: 'flex-start' }}>
      <Button variant="outlined" disabled={disabled || state.busy} onClick={run}>
        {state.busy ? 'Summarising…' : 'Summarise week with AI'}
      </Button>
      <Answer state={state} label="Written by AI (Gemini) from the report figures. Check the table and PDF for the numbers." />
    </Stack>
  );
}

/** Next to the rejection charts: a short note on reasons and trends. */
export function RejectionSummary({ packageCode, enough }) {
  const { api, enabled } = useContext(AiContext);
  const query = new URLSearchParams(packageCode ? { packageCode } : {}).toString();
  const [state, run] = useAiAction(() => api(`/api/ai/rejection-summary?${query}`));
  if (!enabled) return null;
  return (
    <Stack spacing={1} sx={{ alignItems: 'flex-start' }}>
      <Button variant="outlined" disabled={!enough || state.busy} onClick={run}>
        {state.busy ? 'Summarising…' : 'Summarise trends with AI'}
      </Button>
      {!enough && (
        <Typography variant="caption" color="text.secondary">
          Needs at least 5 decided RFIs.
        </Typography>
      )}
      <Answer state={state} label="Written by AI (Gemini) from the figures above." />
    </Stack>
  );
}

/** Ask a question about the dashboard. The table under the answer is the real data. */
export function AskPanel() {
  const { api, enabled } = useContext(AiContext);
  const [question, setQuestion] = useState('');
  const [state, setState] = useState({ busy: false, answer: null, error: '' });
  if (!enabled) return null;

  async function ask(text) {
    const q = (text ?? question).trim();
    if (!q) return;
    setQuestion(q);
    setState({ busy: true, answer: null, error: '' });
    try {
      const answer = await api('/api/ai/ask', { method: 'POST', body: { question: q } });
      setState({ busy: false, answer, error: '' });
    } catch (e) {
      setState({ busy: false, answer: null, error: e.message });
    }
  }

  const { answer } = state;
  return (
    <Stack spacing={1.5} data-testid="ask">
      <Typography variant="h6" component="h2">Ask RoadFlow</Typography>
      <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap' }}>
        {['Which GSB stretches in PKG-1 are stuck?', 'How many RFIs are pending inspection?',
          'Which package has the lowest progress?', 'What is the most common rejection reason?']
          .map((q) => (
            <Chip key={q} label={q} variant="outlined" onClick={() => ask(q)} disabled={state.busy} />
          ))}
      </Stack>
      <Stack direction="row" spacing={1}>
        <TextField size="small" fullWidth label="Ask about stuck stretches, pending RFIs, km, rejections"
          value={question} onChange={(e) => setQuestion(e.target.value)}
          slotProps={{ htmlInput: { maxLength: 300 } }}
          onKeyDown={(e) => e.key === 'Enter' && ask()} />
        <Button variant="contained" disabled={state.busy || !question.trim()} onClick={() => ask()}>
          {state.busy ? 'Asking…' : 'Ask'}
        </Button>
      </Stack>
      {state.error && <Alert severity="warning" data-testid="ask-error">{state.error}</Alert>}
      {answer && (
        <Alert severity="info" icon={false} data-testid="ask-answer" sx={{ '& .MuiAlert-message': { width: '100%' } }}>
          <Typography sx={{ whiteSpace: 'pre-wrap' }}>{answer.text}</Typography>
          {answer.rows.length > 0 && (
            <Table size="small" sx={{ mt: 1 }}>
              <TableHead>
                <TableRow>{answer.columns.map((c) => <TableCell key={c}>{c}</TableCell>)}</TableRow>
              </TableHead>
              <TableBody>
                {answer.rows.map((r, i) => (
                  // Rows have no id of their own; they never reorder.
                  // eslint-disable-next-line react/no-array-index-key
                  <TableRow key={i}>{r.map((cell, j) => <TableCell key={j}>{cell}</TableCell>)}</TableRow>
                ))}
              </TableBody>
            </Table>
          )}
          <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1 }}>
            {answer.understood}. Sentence written by AI (Gemini); the table is read from the database.
          </Typography>
        </Alert>
      )}
    </Stack>
  );
}

const Recognition = typeof window === 'undefined'
  ? null : window.SpeechRecognition || window.webkitSpeechRecognition || null;

/**
 * Inside the New RFI dialog: type or speak a request and the form is filled in. Nothing is
 * saved; the person checks the fields and presses Save draft or Submit as usual.
 */
export function RfiFromText({ onFill }) {
  const { api } = useContext(AiContext);
  const [text, setText] = useState('');
  const [lang, setLang] = useState('en-IN');
  const [listening, setListening] = useState(false);
  const [state, setState] = useState({ busy: false, note: null, error: '' });

  function listen() {
    const rec = new Recognition();
    rec.lang = lang;
    rec.interimResults = false;
    rec.onresult = (e) => setText(Array.from(e.results).map((r) => r[0].transcript).join(' '));
    rec.onerror = (e) => {
      setState((s) => ({ ...s, error: `Voice input failed (${e.error}). You can type instead.` }));
      setListening(false);
    };
    rec.onend = () => setListening(false);
    setListening(true);
    setState((s) => ({ ...s, error: '' }));
    rec.start();
  }

  async function fill() {
    setState({ busy: true, note: null, error: '' });
    try {
      const draft = await api('/api/ai/rfi-draft', { method: 'POST', body: { text } });
      onFill(draft);
      setState({ busy: false, note: draft, error: '' });
    } catch (e) {
      setState({ busy: false, note: null, error: e.message });
    }
  }

  const { note } = state;
  return (
    <Stack spacing={1} data-testid="rfi-from-text"
      sx={{ p: 1.5, border: 1, borderColor: 'divider', borderRadius: 1 }}>
      <Typography variant="subtitle2">Fill from a sentence or your voice</Typography>
      <TextField size="small" multiline minRows={2} label="Your request" placeholder="GSB RFI, PKG-1, 12+000 to 12+500"
        value={text} onChange={(e) => setText(e.target.value)}
        slotProps={{ htmlInput: { maxLength: 500 } }} />
      <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
        {Recognition && (
          <>
            <TextField select size="small" label="Voice language" value={lang}
              onChange={(e) => setLang(e.target.value)} sx={{ minWidth: 150 }}>
              <MenuItem value="en-IN">English (India)</MenuItem>
              <MenuItem value="hi-IN">Hindi</MenuItem>
            </TextField>
            <Button variant="outlined" disabled={listening} onClick={listen}>
              {listening ? 'Listening…' : 'Speak'}
            </Button>
          </>
        )}
        <Button variant="contained" disabled={state.busy || !text.trim()} onClick={fill}>
          {state.busy ? 'Reading…' : 'Fill the form'}
        </Button>
      </Stack>
      {state.error && <Alert severity="warning">{state.error}</Alert>}
      {note && (
        <Alert severity={note.missing.length ? 'warning' : 'success'} data-testid="draft-note">
          {note.missing.length
            ? `Still needed: ${note.missing.join(', ')}. Check the fields below.`
            : 'Fields filled. Check them, then save as draft or submit.'}
          {note.source === 'ai' && ' Some fields were read by AI (Gemini).'}
          {note.warning && ` ${note.warning}`}
        </Alert>
      )}
    </Stack>
  );
}

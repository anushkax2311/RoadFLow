# RoadFlow

RFI workflow with layer-wise progress monitoring for a road project.

## Requirements

Java 21, Maven 3.9+, Node 22+, Docker.

## Run

```bash
docker compose up -d --wait   # the tests need this database too

cd backend
mvn test -DargLine="-Duser.timezone=Asia/Kolkata"
mvn spring-boot:run "-Dspring-boot.run.profiles=demo" "-Dspring-boot.run.jvmArguments=-Duser.timezone=Asia/Kolkata"

# second terminal
cd frontend
npm ci
npm run dev        # http://localhost:5173
```

On Windows PowerShell, quote the property: `mvn spring-boot:run "-Dspring-boot.run.profiles=demo"`.

Once you have loaded demo data, keep using the `demo` profile, or reset the database
with `docker compose down -v`.

## Demo data

| Package | Layer | Stretch | State |
|---|---|---|---|
| PKG-1 | Embankment, Subgrade | 9+000 to 12+000 | Approved |
| PKG-1 | GSB | 10+000 to 10+500 | Approved |
| PKG-1 | GSB | 10+700 to 11+000 | Approved |
| PKG-2 | Embankment | 0+000 to 0+500 | Waiting for inspection for 3 days |

Users: `contractor`, `engineer1`, `engineer2`, `pm`, `admin` (password `password123`).

With the backend running, `node scripts/check.mjs` checks login, the layer rule and
the dashboard over HTTP. Run it on fresh demo data.

## Try the panel scenario

Start from fresh demo data (`docker compose down -v`, then run the steps above again).

1. As `contractor`, raise WMM, 10+000 to 11+000. It is refused, naming 10+500 to 10+700.
2. Raise WMM, 10+000 to 10+500 and submit.
3. As `engineer1`, schedule it, mark it inspected, and partly approve 10+000 to 10+300.
4. As `contractor`, press Refresh and submit the new R1 draft. As `engineer1`, schedule and
   inspect it.
5. Open a second browser as `engineer2`. Press Approve on R1 in both, then confirm both.
   One succeeds; the other is told who changed it.

The page does not refresh by itself. Press Refresh to see another user's changes.

## Dashboard

Log in as `pm`. Upload `samples/plan.csv` to fill the planned figures (its months run from
October 2026 to January 2027).

| Figure | How it is worked out |
|---|---|
| Approved km | Total length of approved stretches, overlaps counted once; stretches at risk (variant B) excluded |
| Strip colour | Approved, else at risk, else under inspection (submitted, scheduled or inspected), else rejected, else not started |
| Planned to date | Each month's km spread evenly over its days, up to the end of today (Indian time) |
| Days behind | Number of days up to today on which cumulative plan exceeded today's approved km |
| Stuck stretch | Approved over 30 days ago, and no RFI ever submitted for the next layer there |
| Waiting RFI | Submitted over 48 hours ago and not yet inspected |

A plan upload replaces the rows it contains and keeps all others. If any row is invalid,
nothing is saved. A layer's plan cannot total more than the package length.

## Reports

On the dashboard:

- **Km done on** a date counts approvals made by the end of that day (Indian time). Planned km
  uses the plan as loaded now.
- **Export PNG** saves the whole package's strip view with title, axis and legend.
- **Download weekly PDF** covers the seven days ending on the chosen date: activity, progress,
  and rejections. Its stuck lists describe the day the report is generated. The built-in PDF
  fonts show only Western characters; others appear as "?".

## Variants

Each rule below is off until an admin switches it on, so the panel scenario above behaves the
same on a fresh database.

### A. Curing time

Admin, **RFI rules**: set the wait in hours for each layer, for example GSB 24 and DBM 72.
The times are stored in the `curing_time` table.

- The next layer cannot be requested on a stretch until the wait since its approval is over.
  The refusal names each stretch still curing and when it will be ready (Indian time).
- A missing layer is reported first, then curing.
- It limits requests, not approvals: an RFI accepted earlier is not blocked at approval.

To demonstrate on demo data: set GSB to 24. WMM on 10+000 to 10+500 is accepted, because that
GSB was approved days ago. Approve GSB on 10+500 to 10+700, then ask for WMM there: refused.

### B. Revoked approval

No switch: an engineer sees **Revoke approval** on approved and partly approved RFIs.

- A reason is required. The status becomes Revoked, and the road is free to be requested
  again. **Revise** starts the next revision for the revoked stretch only.
- Every open or approved RFI on any layer above that stretch is flagged "at risk", naming
  the part affected. The flag is recorded in that RFI's history.
- Progress, the strip view, planned against actual, stuck stretches and the weekly report
  count a stretch only if it and every layer under it are approved. Past dates keep the
  figures that were true then.
- Nothing can be requested or approved on top of road at risk.
- The flag clears by itself when the revoked road is approved again. This is our reading, as
  the brief does not say. If the work above must be redone too, revoke its approval as well.

To demonstrate on fresh demo data: approve WMM 10+000 to 10+300, then revoke
`PKG-1/GSB/0001`. WMM is flagged and its km drops to 0.

### C. Realignment

Admin, **Packages**: create a new package, then press **Realignment** and enter 14+600 and
14+450. It can be set only before the package's first RFI.

- The road gets 150 m longer (20.150 km) and still runs from chainage 0+000 to 20+000.
- Chainages from 14+450 to 14+600 occur twice. They are written with BK (before the jump) or
  AH (after it). Typing one without is refused with both choices.
- 14+600 BK and 14+450 AH are the same place.
- Positions are stored as metres of road, so lengths, overlaps, the layer rule, progress and
  the database overlap constraint work unchanged. `Alignment.java` converts to and from
  chainage.
- The strip view and PNG export mark the jump. Ticks that would collide are left out.
- One realignment per package, jumping back only, as in the brief.

To demonstrate: on the new package approve Embankment 14+000 to 14+550 BK and 14+500 AH to
15+000. Subgrade 14+400 to 14+700 is refused, naming 14+550 BK to 14+500 AH. Embankment km is
1.05.

### D. Minimum length

Admin, **RFI rules**: set the minimum length to 100.

- A shorter RFI is refused, whether saved as a draft, edited or submitted.
- Exception: it exactly fills a gap between two approved stretches of the same layer.
- Exception (our reading, as the brief does not say): resubmitting exactly the piece that was
  rejected is allowed, even if short. Otherwise partial approval could leave work that can
  never be corrected. Narrowing that piece further is refused.
- The rule limits requests, not approvals: an engineer may partly approve a shorter stretch.

To demonstrate: approve Embankment 5+000 to 5+200 and 5+260 to 5+400 on PKG-2. A request for
6+000 to 6+050 is refused; one for 5+200 to 5+260 is accepted.

## AI help (Gemini, optional)

Four helpers use the Gemini API. The rules, numbers and approvals always come from plain Java and
the database. The AI only picks which fixed question was asked, or puts figures into words, and
every AI text is labelled "written by AI".

| Feature | Where | What it does |
|---|---|---|
| **Ask RoadFlow** | Dashboard, top | Type a question (stuck stretches, RFIs pending inspection, km approved, km on a date, lowest-progress package, rejection reasons). Gemini only chooses one of those fixed queries; the answer is worded from the real result and the data table is shown under it. A question it cannot answer (for example "which engineer is slowest": RFIs are not assigned to engineers) gets a fixed reply. If no package is named, it asks which one. |
| **RFI from text or voice** | New RFI dialog | Type or speak "GSB RFI, PKG-1, 12+000 to 12+500" (English or Hindi). Plain rules read the fields first, so this works **even without a key**; Gemini is asked only for what the rules missed, and its answer is checked against the real package/layer codes. It only fills the form. Chainage, layer and overlap rules still run when you save. |
| **Rejection insights** | Dashboard, new card | Counts of rejection reasons, rejection rate by layer, package and month, and an improving/worsening/steady trend. All worked out in code (no key needed). "Summarise trends with AI" adds a short note once there are at least 5 decided RFIs. |
| **Weekly report summary** | Reports card | "Summarise week with AI" shows a paragraph; tick "Include an AI summary in the PDF" to print it at the top of the PDF, labelled as AI. |

Everything except the RFI-from-text rules and the rejection charts needs a key. With no key those
buttons are not shown and the rest works as before. Not built: automatic scheduled weekly reports.

Set the key in the same terminal before starting the backend (get one in Google AI Studio):

```
PowerShell:  $env:GEMINI_API_KEY="your-key"
bash:        export GEMINI_API_KEY=your-key
```

Then run `mvn spring-boot:run "-Dspring-boot.run.profiles=demo"` as usual. `GEMINI_MODEL` changes the
model (default `gemini-3.1-flash-lite`). If Gemini says it does not know the model, set
`GEMINI_MODEL` to one your key can use.

What leaves the server: the typed question or request text, a refusal message, or counts,
chainages and rejection reasons the user may already see. No names, passwords or tokens. The key
is sent in a request header and is never logged or shown. If Gemini is down or over quota, the AI
buttons show a short warning and nothing else changes.

## Continuous integration

`.github/workflows/ci.yml` runs the tests, starts the backend, runs `scripts/check.mjs` and
builds the frontend on every push to GitHub.

## Admin

Log in as `admin`.

| Rule | Reason |
|---|---|
| Layers can be reordered only before the first RFI; new layers go on top | Earlier approvals depend on the order |
| Package and layer codes cannot change | RFI numbers use them |
| A user's role is fixed once they have recorded work | Stops someone approving their own RFI |
| Admins cannot deactivate themselves or change their own role | At least one admin always remains |
| Users are deactivated, never deleted | The audit trail refers to them |

Known limitations: another contractor cannot take over a deactivated contractor's RFIs, and a
password reset does not end a session already open (it expires within 12 hours).

## API

All routes except `/api/ping` and `/api/auth/login` need `Authorization: Bearer <token>`.

| Method and path | Who | Body |
|---|---|---|
| `POST /api/auth/login` | anyone | `username`, `password` |
| `GET /api/me`, `/api/packages`, `/api/layers` | signed in | |
| `GET /api/rfis?packageCode=&status=` | signed in | |
| `GET /api/dashboard/strip`, `/progress`, `/stuck` `?packageCode=` | engineer, PM, admin | |
| `POST /api/plan` | PM | `csv` (file contents) |
| `GET /api/dashboard/km?packageCode=&date=` | engineer, PM, admin | |
| `POST /api/rfis/revisions/{id}/revoke` | engineer | `version`, `note` |
| `GET /api/reports/weekly?packageCode=&weekEnding=&aiSummary=` (PDF) | engineer, PM, admin | `aiSummary=true` adds the AI paragraph |
| `GET /api/ai/status` | any user | `{enabled}` |
| `POST /api/ai/ask` | engineer, PM, admin | `question` (up to 300 characters) |
| `POST /api/ai/rfi-draft` | any user | `text` (up to 500 characters); saves nothing |
| `GET /api/ai/rejection-summary?packageCode=` | engineer, PM, admin | needs 5 decided RFIs |
| `GET /api/dashboard/rejections?packageCode=` | engineer, PM, admin | package optional |
| `POST /api/ai/explain` | any user | `text` (a refusal message, up to 600 characters) |
| `GET /api/ai/weekly-summary?packageCode=&weekEnding=` | engineer, PM, admin | same access as the PDF |
| `GET /api/admin/users`, `/setup`, `/changes` | admin | |
| `PUT /api/admin/packages/{code}/realignment` | admin | `jumpAt`, `backTo`; empty to remove |
| `PUT /api/admin/layers/{code}/curing` | admin | `hours`, 0 for no wait |
| `PUT /api/admin/minimum-length` | admin | `metres`, 0 to switch off |
| `POST /api/admin/users` | admin | `username`, `fullName`, `role`, `password` |
| `PUT /api/admin/users/{id}` | admin | `fullName`, `role`, `active` |
| `POST /api/admin/users/{id}/password` | admin | `password` |
| `POST /api/admin/packages`, `/layers` | admin | `code`, `name` |
| `PUT /api/admin/packages/{code}`, `/layers/{code}` | admin | `name` |
| `PUT /api/admin/layer-order` | admin | `codes`, bottom layer first |
| `POST /api/rfis` | contractor | `packageCode`, `layerCode`, `from`, `to`, `submit` |
| `GET /api/rfis/revisions/{id}` and `/history` | signed in | |
| `PUT /api/rfis/revisions/{id}` (draft only) | owner | `version`, `from`, `to` |
| `POST .../{id}/submit`, `/revise` | owner | `version` |
| `POST .../{id}/schedule` | engineer | `version`, `scheduledFor` (for example `2026-12-02T10:00:00+05:30`) |
| `POST .../{id}/inspect`, `/approve` | engineer | `version` |
| `POST .../{id}/reject` | engineer | `version`, `note`, `category` (optional) |
| `POST .../{id}/partial-approve` | engineer | `version`, `from`, `to` (the approved part), `note`, `category` (optional) |

Contractors see only their own RFIs. Errors return `{"message": "..."}`:
401 not signed in, 403 wrong role or owner, 404 not found, 409 wrong state or changed by
someone else, 422 layer, overlap or range rule.

## Design rules

- Positions are stored as whole metres of road. Ranges are half-open `[from, to)`.
- `Alignment.java` converts between a package's chainage and positions; `Chainage.java` only reads
  and writes the `12+500` text.
- Progress is calculated from `approval` rows and never stored.
- A `layer_claim` row holds the road for an open or approved RFI. PostgreSQL refuses overlaps.
- `audit_log` is append-only.
- Every change locks its package row first, then compares the `version` the browser saw.
- Rules live in plain Java (`rfi/`, `chainage/`); Spring classes stay thin.

## Status

- [x] Skeleton, schema, demo data, chainage logic and tests
- [x] Login, roles, state machine, layer and overlap rules, audit
- [x] Partial approval and concurrency (backend)
- [x] Login, contractor and engineer screens, history
- [x] Dashboard: strip view, plan upload, planned against actual, stuck lists
- [x] Admin: users, packages, layer order, change log
- [x] Km on a past date, strip view PNG export, weekly PDF
- [x] Variant D: minimum length
- [x] Variant A: curing time
- [x] Variant B: revoked approval
- [x] Variant C: realignment
- [ ] Final rehearsal
- [x] AI help with Gemini (optional, off without a key)

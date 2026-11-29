import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { FileSpreadsheet, ListChecks, Plus } from 'lucide-react';
import {
  Alert,
  Badge,
  ConfirmDialog,
  EmptyState,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  PageHeader,
  Pagination,
  api,
  downloadFile,
  errorMessage,
  fmt,
  useToast,
  role as roleLabel,
  type Page,
  type Role,
  type Roster,
  type RosterEntryRow,
  useT,
} from '@caps/shared';
import { useAction } from '../action';
import { useLabs } from '../queries';
import { detectColumns, extract, parseDelimited, readRosterFile, type Sheet } from '../roster-file';

const useRosters = () => useQuery({ queryKey: ['rosters'], queryFn: () => api.get<Roster[]>('/api/v1/admin/rosters'), refetchInterval: 20000 });

export function RostersPage() {
  const t = useT();
  const rosters = useRosters();
  const { run, busy } = useAction();
  const [creating, setCreating] = useState(false);
  const [viewing, setViewing] = useState<Roster | null>(null);
  const [deleting, setDeleting] = useState<Roster | null>(null);
  const rows = rosters.data ?? [];

  const approveWaiting = (r: Roster) =>
    run(() => api.post<{ approved: number }>(`/api/v1/admin/rosters/${r.id}/approve-waiting`), t('Approved the waiting requests on “{name}”.', { name: r.name ?? '' }), ['rosters', 'users']);

  return (
    <>
      <PageHeader
        title={t('Sign-up rosters')}
        description={t('Lists from the university (a course’s enrolment, a lab’s members, this year’s freshmen). Someone on an active roster who signs up with the same student ID and name is approved at once, with the roster’s role, lab and starting credits. Everyone else waits for an administrator.')}
        actions={
          <button type="button" className="btn btn-primary" onClick={() => setCreating(true)}>
            <Plus size={16} aria-hidden="true" />
            {t('New roster')}
          </button>
        }
      />
      <section className="card">
        {rosters.isLoading ? (
          <Loading />
        ) : rosters.error ? (
          <div className="card-body"><ErrorAlert error={rosters.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState
            icon={<ListChecks size={24} />}
            title={t('No rosters yet')}
            action={<button type="button" className="btn btn-primary" onClick={() => setCreating(true)}><Plus size={16} aria-hidden="true" />{t('New roster')}</button>}
          >
            {t('Upload an Excel or CSV file with student IDs and names, e.g. the enrolment list of a course.')}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Roster')}</th>
                  <th>{t('Approves as')}</th>
                  <th>{t('People')}</th>
                  <th>{t('Valid until')}</th>
                  <th>{t('Waiting')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.id}>
                    <td className="primary-cell" data-label={t('Roster')}>
                      <b>{r.name}</b>
                      {r.note && <div className="small muted">{r.note}</div>}
                      <div className="small subtle">{t('by {who}, {when}', { who: r.createdBy ?? '—', when: fmt.date(r.createdAt) })}</div>
                    </td>
                    <td data-label={t('Approves as')}>
                      {roleLabel(r.role)}
                      {r.lab && <div className="small muted">{r.lab.name}</div>}
                      {(r.startingCredits ?? 0) > 0 && <div className="small muted">{t('+{n} credits', { n: fmt.credits(r.startingCredits) })}</div>}
                    </td>
                    <td className="num" data-label={t('People')}>
                      {t('{used} of {total} signed up', { used: r.used ?? 0, total: r.entries ?? 0 })}
                    </td>
                    <td data-label={t('Valid until')}>
                      {r.active ? <Badge tone="ok">{r.validUntil ? fmt.date(r.validUntil) : t('No end date')}</Badge> : <Badge tone="neutral">{t('Ended {date}', { date: fmt.date(r.validUntil) })}</Badge>}
                      {r.accessUntil && <div className="small muted">{t('Accounts usable until {date}', { date: fmt.date(r.accessUntil) })}</div>}
                    </td>
                    <td data-label={t('Waiting')}>
                      {(r.waiting ?? 0) > 0 ? (
                        <button type="button" className="btn btn-sm btn-primary" disabled={busy} onClick={() => approveWaiting(r)}>
                          {fmt.plural(r.waiting ?? 0, 'Approve {n} waiting request', 'Approve {n} waiting requests')}
                        </button>
                      ) : (
                        <span className="subtle">—</span>
                      )}
                    </td>
                    <td className="actions">
                      <button type="button" className="btn btn-sm" onClick={() => setViewing(r)}>{t('People')}</button>
                      <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setDeleting(r)}>{t('Delete')}</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <p className="small muted" style={{ marginTop: 12 }}>
        {t('Rosters hold students’ personal data. Upload only what is needed (student ID and name), and delete a roster when its course or year is over. Approved accounts keep the roster’s name as the reason they were approved.')}
      </p>

      {creating && <NewRosterDialog onClose={() => setCreating(false)} />}
      {viewing && <EntriesDialog roster={viewing} onClose={() => setViewing(null)} />}
      {deleting && (
        <ConfirmDialog
          title={t('Delete “{name}”?', { name: deleting.name ?? '' })}
          confirmLabel={t('Delete roster')}
          danger
          busy={busy}
          onConfirm={() => run(() => api.del(`/api/v1/admin/rosters/${deleting.id}`), t('Roster deleted.'), ['rosters']).then(() => setDeleting(null))}
          onClose={() => setDeleting(null)}
        >
          <p>{t('People on it are no longer approved automatically. Accounts already approved stay as they are.')}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

function NewRosterDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const labs = useLabs();
  const { run, busy } = useAction();
  const [sheets, setSheets] = useState<Sheet[] | null>(null);
  const [sheetIdx, setSheetIdx] = useState(0);
  const [cols, setCols] = useState<{ headerRow: number; idCol: number; nameCol: number } | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [paste, setPaste] = useState('');
  const [name, setName] = useState('');
  const [note, setNote] = useState('');
  const [r, setR] = useState<Role>('STUDENT');
  const [labId, setLabId] = useState('');
  const [credits, setCredits] = useState('');
  const [until, setUntil] = useState('');
  const [accessUntil, setAccessUntil] = useState('');

  const load = (s: Sheet[]) => {
    setSheets(s);
    setSheetIdx(0);
    setCols(detectColumns(s[0]?.rows ?? []));
  };
  const onFile = async (file: File | undefined) => {
    setFileError(null);
    if (!file) return;
    try {
      load(await readRosterFile(file));
      if (!name) setName(file.name.replace(/\.(xlsx|csv|txt|tsv)$/i, ''));
    } catch (e) {
      setFileError(
        e instanceof Error && e.message === 'xls'
          ? t('This file type cannot be read. Save it from Excel as .xlsx or .csv (UTF-8), or paste the rows below.')
          : t('The file could not be read. Is it an Excel (.xlsx) or CSV file?'),
      );
    }
  };
  const rows = sheets?.[sheetIdx]?.rows ?? [];
  const header = cols && cols.headerRow >= 0 ? rows[cols.headerRow] : null;
  const width = Math.max(0, ...rows.slice(0, 20).map((x) => x.length));
  const result = useMemo(() => (cols ? extract(rows, cols.headerRow, cols.idCol, cols.nameCol) : null), [rows, cols]);
  const n = Number(credits || 0);
  const valid = !!result && result.entries.length > 0 && name.trim() !== '' && Number.isFinite(n) && n >= 0;

  const save = async () => {
    if (!result) return;
    const created = await run(
      () =>
        api.post<Roster>('/api/v1/admin/rosters', {
          name: name.trim(),
          note: note.trim() || null,
          role: r,
          labId: labId ? Number(labId) : null,
          startingCredits: n,
          validUntil: until || null,
          accessUntil: accessUntil || null,
          entries: result.entries,
        }),
      t('Roster saved with {n} people.', { n: result.entries.length }),
      ['rosters', 'users'],
    );
    if (created) onClose();
  };

  const colName = (i: number) => (header?.[i] ? `${String.fromCharCode(65 + (i % 26))} · ${header[i]}` : t('Column {c}', { c: String.fromCharCode(65 + (i % 26)) }));

  return (
    <Modal
      title={t('New roster')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !valid}>
            {result ? fmt.plural(result.entries.length, 'Save roster with {n} person', 'Save roster with {n} people') : t('Save roster')}
          </button>
        </>
      }
    >
      <div className="stack">
        <Field label={t('File')} htmlFor="ro-file" help={t('Excel (.xlsx) or CSV with a student ID column and, ideally, a name column (학번, 성명). Title rows above the header are fine. The file stays on this computer; only the rows are sent.')} error={fileError}>
          <input id="ro-file" type="file" className="input" accept=".xlsx,.csv,.tsv,.txt" onChange={(e) => onFile(e.target.files?.[0])} />
        </Field>
        {!sheets && (
          <Field label={t('Or paste rows')} htmlFor="ro-paste" help={t('Copy the columns from a spreadsheet and paste them here.')}>
            <textarea id="ro-paste" className="textarea" rows={4} value={paste} placeholder={'학번\t성명\n2027123456\t홍길동'} onChange={(e) => setPaste(e.target.value)} />
            {paste.trim() && (
              <button type="button" className="btn btn-sm" style={{ marginTop: 6, alignSelf: 'flex-start' }} onClick={() => load([{ name: t('Pasted rows'), rows: parseDelimited(paste) }])}>
                {t('Read pasted rows')}
              </button>
            )}
          </Field>
        )}

        {sheets && cols && (
          <>
            <div className="grid-3">
              {sheets.length > 1 && (
                <Field label={t('Sheet')} htmlFor="ro-sheet">
                  <select id="ro-sheet" className="select" value={sheetIdx} onChange={(e) => { const i = Number(e.target.value); setSheetIdx(i); setCols(detectColumns(sheets[i].rows)); }}>
                    {sheets.map((s, i) => <option key={s.name} value={i}>{s.name}</option>)}
                  </select>
                </Field>
              )}
              <Field label={t('Student ID column')} htmlFor="ro-id">
                <select id="ro-id" className="select" value={cols.idCol} onChange={(e) => setCols({ ...cols, idCol: Number(e.target.value) })}>
                  {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
                </select>
              </Field>
              <Field label={t('Name column')} htmlFor="ro-name" help={t('With names, a sign-up must also match the name.')}>
                <select id="ro-name" className="select" value={cols.nameCol} onChange={(e) => setCols({ ...cols, nameCol: Number(e.target.value) })}>
                  <option value={-1}>{t('No names (student ID only)')}</option>
                  {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
                </select>
              </Field>
            </div>
            {result && (
              <Alert tone={result.entries.length ? (result.rejected.length ? 'warn' : 'ok') : 'danger'} title={fmt.plural(result.entries.length, '{n} person read', '{n} people read')}>
                <div className="stack-sm">
                  {result.duplicates > 0 && <span>{fmt.plural(result.duplicates, '{n} duplicate student ID skipped.', '{n} duplicate student IDs skipped.')}</span>}
                  {result.rejected.length > 0 && (
                    <span>
                      {fmt.plural(result.rejected.length, '{n} row is not a student ID and is left out', '{n} rows are not student IDs and are left out')}:{' '}
                      {result.rejected.slice(0, 5).map((x) => t('row {r} “{v}”', { r: x.row, v: x.value })).join(', ')}
                      {result.rejected.length > 5 ? '…' : ''}
                    </span>
                  )}
                  {result.entries.length === 0 && <span>{t('Choose the column that holds the student IDs.')}</span>}
                </div>
              </Alert>
            )}
            {result && result.entries.length > 0 && (
              <div className="table-wrap" style={{ maxHeight: 220, overflowY: 'auto', border: '1px solid var(--border)', borderRadius: 'var(--radius)' }}>
                <table className="table">
                  <thead><tr><th>{t('Student ID')}</th><th>{t('Name')}</th></tr></thead>
                  <tbody>
                    {result.entries.slice(0, 8).map((e) => <tr key={e.studentNo}><td className="mono">{e.studentNo}</td><td>{e.name ?? <span className="subtle">—</span>}</td></tr>)}
                    {result.entries.length > 8 && <tr><td colSpan={2} className="small muted">{t('and {n} more', { n: result.entries.length - 8 })}</td></tr>}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}

        <div className="divider" />
        <div className="grid-2">
          <Field label={t('Roster name')} htmlFor="ro-title" help={t('Shown on every account it approves, e.g. “Deep Learning 2027-1 (Prof. Kim)”.')}>
            <input id="ro-title" className="input" maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
          </Field>
          <Field label={t('Note (optional)')} htmlFor="ro-note">
            <input id="ro-note" className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
          </Field>
          <Field label={t('Approve as')} htmlFor="ro-role" help={r === 'STUDENT' ? t('Students see course sizes only and run one instance at a time.') : undefined}>
            <select id="ro-role" className="select" value={r} onChange={(e) => setR(e.target.value as Role)}>
              <option value="STUDENT">{t('Student')}</option>
              <option value="RESEARCHER">{t('Researcher')}</option>
            </select>
          </Field>
          <Field label={t('Lab (optional)')} htmlFor="ro-lab">
            <select id="ro-lab" className="select" value={labId} onChange={(e) => setLabId(e.target.value)}>
              <option value="">{t('None')}</option>
              {(labs.data ?? []).map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
          </Field>
          <Field label={t('Starting credits')} htmlFor="ro-credits" error={Number.isFinite(n) && n >= 0 ? undefined : t('Enter zero or a positive number.')}>
            <input id="ro-credits" type="number" min={0} className="input" placeholder="0" value={credits} onChange={(e) => setCredits(e.target.value)} />
          </Field>
          <Field label={t('Valid until (optional)')} htmlFor="ro-until" help={t('After this day the roster no longer approves anyone, e.g. the end of the semester.')}>
            <input id="ro-until" type="date" className="input" value={until} onChange={(e) => setUntil(e.target.value)} />
          </Field>
          <Field label={t('Accounts usable until (optional)')} htmlFor="ro-access" help={t('Accounts approved by this roster can be used until this day, e.g. the end of the semester for a course. Leave empty for no end.')}>
            <input id="ro-access" type="date" className="input" value={accessUntil} onChange={(e) => setAccessUntil(e.target.value)} />
          </Field>
        </div>
      </div>
    </Modal>
  );
}

function EntriesDialog({ roster, onClose }: { roster: Roster; onClose: () => void }) {
  const t = useT();
  const toast = useToast();
  const exportCsv = () =>
    downloadFile(`/api/v1/admin/rosters/${roster.id}/export.csv`, `${(roster.name ?? 'roster').replace(/[^\p{L}\p{N} ._-]+/gu, '_')}.csv`).catch((e) =>
      toast.show(errorMessage(e), 'danger'),
    );
  const [page, setPage] = useState(0);
  const entries = useQuery({
    queryKey: ['rosters', roster.id, 'entries', page],
    queryFn: () => api.get<Page<RosterEntryRow>>(`/api/v1/admin/rosters/${roster.id}/entries`, { page, size: 50 }),
  });
  const rows = entries.data?.content ?? [];
  return (
    <Modal
      title={roster.name ?? ''}
      wide
      onClose={onClose}
      footer={
        <button type="button" className="btn" onClick={exportCsv}>
          <FileSpreadsheet size={14} aria-hidden="true" />
          {t('Download CSV')}
        </button>
      }
    >
      <p className="small muted" style={{ marginBottom: 8 }}>
        {t('Usage counts from when the roster was created ({date}). The CSV opens in Excel with Korean names intact.', { date: fmt.date(roster.createdAt) })}
      </p>
      {entries.isLoading ? (
        <Loading />
      ) : (
        <div className="table-wrap">
          <table className="table">
            <thead><tr><th>{t('Student ID')}</th><th>{t('Name on roster')}</th><th>{t('Account')}</th><th>{t('Running now')}</th><th>{t('Hours')}</th><th>{t('Credits used')}</th></tr></thead>
            <tbody>
              {rows.map((e) => (
                <tr key={e.id}>
                  <td className="mono">{e.studentNo}</td>
                  <td>{e.name ?? <span className="subtle">—</span>}</td>
                  <td>
                    {e.account === 'VIA_ROSTER' ? (
                      <span><Badge tone="ok">{t('Signed up')}</Badge> <span className="small muted">{fmt.dateTime(e.usedAt)}</span></span>
                    ) : e.account === 'EXISTING' ? (
                      <span><Badge tone="info">{t('Had an account')}</Badge> <span className="small muted">{t('approved before this roster')}</span></span>
                    ) : (
                      <span className="subtle">{t('Not yet')}</span>
                    )}
                  </td>
                  <td className="num">{e.usage ? e.usage.activeInstances : '—'}</td>
                  <td className="num">{e.usage ? fmt.number(e.usage.hours, 1) : '—'}</td>
                  <td className="num">{e.usage ? fmt.credits(e.usage.credits) : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <Pagination page={page} totalPages={entries.data?.totalPages ?? 0} total={entries.data?.totalElements ?? 0} onPage={setPage} />
        </div>
      )}
      <p className="small muted" style={{ marginTop: 8 }}>{t('To change a roster, delete it and upload the corrected list.')}</p>
    </Modal>
  );
}

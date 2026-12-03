// Account lists: the department's Excel lists drive accounts (정상원, 11-30): create accounts for freshmen, make
// graduates and students on leave dormant, reactivate those who return. One general tool, not one feature per
// situation: the situation is only the name written on the list. Every list is checked (preview) before it is applied,
// and every applied list is kept in the history ("when did we deactivate the 2026 graduates?").
import { useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Download, FileSpreadsheet, History } from 'lucide-react';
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
  api,
  fmt,
  saveCsv,
  toCsv,
  userStatus,
  useT,
  type BatchItem,
  type BatchOperation,
  type BatchOutcome,
  type BatchPreview,
  type BatchResponse,
  type Role,
} from '@caps/shared';
import { useAction } from '../action';
import { useCreditRule } from '../queries';
import { usePrivileges } from './Privileges';
import { detectListColumns, downloadTemplate, listRows, type Columns } from '../account-file';
import { parseDelimited, readSheetFile, type Sheet } from '../sheet-file';

type Op = BatchOperation;
const OPS: Op[] = ['CREATE', 'DORMANT', 'ACTIVATE', 'PRIVILEGE'];

const useBatches = () => useQuery({ queryKey: ['account-batches'], queryFn: () => api.get<BatchResponse[]>('/api/v1/admin/account-batches') });

export function AccountListsPage() {
  const t = useT();
  const [params, setParams] = useSearchParams();
  const op = (OPS as string[]).includes(params.get('op') ?? '') ? (params.get('op') as Op) : 'CREATE';
  const opLabel = useOpLabel();
  return (
    <>
      <PageHeader
        title={t('Account lists')}
        description={t('Work from the department’s Excel lists: create accounts for freshmen, make graduates and students on leave dormant, reactivate those who return, and give a class or project its monthly credits. Each list is checked before anything changes, and everything applied is kept below.')}
      />
      <div className="tabs" role="tablist" aria-label={t('What to do')}>
        {OPS.map((o) => (
          <button key={o} type="button" role="tab" aria-selected={op === o} onClick={() => setParams({ op: o })}>
            {opLabel(o)}
          </button>
        ))}
      </div>
      <div className="stack">
        <ListPanel key={op} op={op} />
        <HistoryCard />
      </div>
    </>
  );
}

function useOpLabel() {
  const t = useT();
  return (o: BatchOperation) =>
    ({ CREATE: t('Create accounts'), DORMANT: t('Make dormant'), ACTIVATE: t('Reactivate'), PRIVILEGE: t('Grant a privilege') })[o];
}

/** Outcome words: before ("will be created") and after ("created") applying */
function useOutcome() {
  const t = useT();
  return (o: BatchOutcome | undefined, done: boolean): { label: string; tone: 'ok' | 'warn' | 'danger' | 'neutral' } => {
    switch (o) {
      case 'CREATED':
        return { label: done ? t('Created') : t('Will be created'), tone: 'ok' };
      case 'MADE_DORMANT':
        return { label: done ? t('Made dormant') : t('Will become dormant'), tone: 'ok' };
      case 'ACTIVATED':
        return { label: done ? t('Reactivated') : t('Will be reactivated'), tone: 'ok' };
      case 'PRIVILEGED':
        return { label: done ? t('Privilege granted') : t('Will get the privilege'), tone: 'ok' };
      case 'EXISTS':
        return { label: t('Already has an account'), tone: 'neutral' };
      case 'UNKNOWN':
        return { label: t('No such account'), tone: 'warn' };
      case 'NAME_MISMATCH':
        return { label: t('Name differs'), tone: 'warn' };
      case 'ALREADY':
        return { label: t('Already so'), tone: 'neutral' };
      case 'NOT_DORMANT':
        return { label: t('Not dormant'), tone: 'neutral' };
      case 'NOT_ACTIVE':
        return { label: t('Not an active account'), tone: 'neutral' };
      case 'ADMIN':
        return { label: t('Administrator: skipped'), tone: 'neutral' };
      case 'INVALID_STUDENT_NO':
        return { label: t('Not a student ID'), tone: 'danger' };
      case 'MISSING_NAME':
        return { label: t('Name missing'), tone: 'danger' };
      case 'INVALID_NAME':
        return { label: t('Name has characters that cannot be used'), tone: 'danger' };
      case 'MISSING_PASSWORD':
        return { label: t('Initial password missing'), tone: 'danger' };
      case 'WEAK_PASSWORD':
        return { label: t('Initial password too weak'), tone: 'danger' };
      case 'INVALID_CREDITS':
        return { label: t('Starting credits not a valid amount'), tone: 'danger' };
      case 'DUPLICATE':
        return { label: t('Repeated in the file'), tone: 'neutral' };
      default:
        return { label: '—', tone: 'neutral' };
    }
  };
}

function ListPanel({ op }: { op: Op }) {
  const t = useT();
  const outcome = useOutcome();
  const { run, busy } = useAction();
  const [label, setLabel] = useState('');
  const [role, setRole] = useState<Role>('STUDENT');
  const [passwordMode, setPasswordMode] = useState<'file' | 'shared'>('file');
  const [shared, setShared] = useState('');
  const [sheets, setSheets] = useState<Sheet[] | null>(null);
  const [fileName, setFileName] = useState<string | null>(null);
  const [sheetIdx, setSheetIdx] = useState(0);
  const [cols, setCols] = useState<Columns | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [paste, setPaste] = useState('');
  const [preview, setPreview] = useState<BatchPreview | null>(null);
  const [onlySkipped, setOnlySkipped] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [params] = useSearchParams();
  const privileges = usePrivileges();
  const [privilegeId, setPrivilegeId] = useState(() => params.get('privilege') ?? '');
  const privilege = (privileges.data ?? []).find((p) => String(p.id) === privilegeId);

  const creditRule = useCreditRule();
  const text = {
    CREATE: {
      intro: [
        t('For freshmen and others who should not have to request an account. Each account is ready at once with an initial password; at the first sign-in the person chooses their own password and agrees to the personal-information notice.'),
        // With the credit rule on, an account made without starting credits cannot start an instance until it has some
        creditRule.data ? t('An account created without starting credits cannot start an instance until it gets a privilege or credits.') : '',
      ].filter(Boolean).join(' '),
      placeholder: t('e.g. 2027 freshmen'),
      chips: [] as string[],
      template: 'account-list-create.xlsx',
    },
    DORMANT: {
      intro: t('For people who leave for now: graduation, a leave of absence, deferred graduation or completion. Sign-in is refused, running instances stop and sessions end. The files stay, and the account can be reactivated.'),
      placeholder: t('e.g. Graduation, Feb 2027'),
      chips: [t('Graduation'), t('Leave of absence'), t('Deferred graduation / completion')],
      template: 'account-list-dormant.xlsx',
    },
    ACTIVATE: {
      intro: t('For people who come back, for example from a leave of absence. Dormant accounts become usable again with their files.'),
      placeholder: t('e.g. Return from leave, spring 2027'),
      chips: [t('Return from leave')],
      template: 'account-list-reactivate.xlsx',
    },
    PRIVILEGE: {
      intro: t('For a class or a research project: the people on the list get the privilege’s monthly credits until it ends. Create the privilege first on the Privileges page.'),
      placeholder: '',
      chips: [] as string[],
      template: 'account-list-privilege.xlsx',
    },
  }[op];

  const load = (s: Sheet[], name: string | null) => {
    setSheets(s);
    setFileName(name);
    setSheetIdx(0);
    setCols(detectListColumns(s[0]?.rows ?? []));
    setPreview(null);
  };
  const onFile = async (file: File | undefined) => {
    setFileError(null);
    if (!file) return;
    try {
      load(await readSheetFile(file), file.name);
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
  const list = useMemo(() => (cols ? listRows(rows, cols) : []), [rows, cols]);
  const colName = (i: number) => (header?.[i] ? `${String.fromCharCode(65 + (i % 26))} · ${header[i]}` : t('Column {c}', { c: String.fromCharCode(65 + (i % 26)) }));

  const request = () => ({
    operation: op,
    label: op === 'PRIVILEGE' ? privilege?.name ?? '' : label.trim(),
    privilegeId: op === 'PRIVILEGE' && privilegeId ? Number(privilegeId) : undefined,
    fileName,
    role: op === 'CREATE' ? role : undefined,
    sharedPassword: op === 'CREATE' && passwordMode === 'shared' ? shared : undefined,
    rows: list.map((r) => ({
      row: r.row,
      studentNo: r.studentNo,
      name: r.name,
      password: op === 'CREATE' && passwordMode === 'file' ? r.password : null,
      credits: op === 'CREATE' ? r.credits : null,
    })),
  });
  const missing = op === 'PRIVILEGE' && !privilege ? t('Choose the privilege first.') : op !== 'PRIVILEGE' && !label.trim() ? t('Give the list a name first.') : list.length === 0 ? t('Choose a file with at least one student ID.') : op === 'CREATE' && passwordMode === 'shared' && !shared ? t('Enter the initial password for everyone.') : null;

  const check = async () => {
    const res = await run(() => api.post<BatchPreview>('/api/v1/admin/account-batches/preview', request()), t('List checked. Nothing has changed yet.'), []);
    if (res) setPreview(res);
  };
  const apply = async () => {
    const res = await run(() => api.post<BatchResponse>('/api/v1/admin/account-batches', request()), t('List applied. The result is in the history below.'), ['account-batches', 'users']);
    setConfirming(false);
    if (res) {
      setPreview(null);
      setSheets(null);
      setFileName(null);
      setPaste('');
      setLabel('');
      setShared('');
    }
  };

  const applicable = preview?.applicable ?? 0;
  // Starting credits the list will grant: only rows that will be created carry an amount
  const granted = (preview?.rows ?? []).filter((r) => r.outcome === 'CREATED' && (r.credits ?? 0) > 0);
  const grantedTotal = granted.reduce((sum, r) => sum + (r.credits ?? 0), 0);
  const withCredits = op === 'CREATE' && (preview?.rows ?? []).some((r) => (r.credits ?? 0) > 0);
  const shown = (preview?.rows ?? []).filter((r) => !onlySkipped || !['CREATED', 'MADE_DORMANT', 'ACTIVATED'].includes(r.outcome ?? '')).slice(0, 300);
  const counts = Object.entries(preview?.counts ?? {}) as [BatchOutcome, number][];
  const applyLabel =
    op === 'CREATE'
      ? fmt.plural(applicable, 'Create {n} account', 'Create {n} accounts')
      : op === 'DORMANT'
        ? fmt.plural(applicable, 'Make {n} account dormant', 'Make {n} accounts dormant')
        : op === 'PRIVILEGE'
          ? fmt.plural(applicable, 'Give the privilege to {n} person', 'Give the privilege to {n} people')
          : fmt.plural(applicable, 'Reactivate {n} account', 'Reactivate {n} accounts');
  const notes = [
    t('Fill one person per row under the header. Keep the header row; title rows above it are fine.'),
    t('Student ID: lowercase letters and digits. Name: as in the department’s records (rows whose name differs from the account are skipped).'),
    ...(op === 'CREATE'
      ? [
          t('Initial password: at least 8 characters with a letter and a digit, or leave the column empty and give everyone the same one on the page. It works for 14 days and must be changed at the first sign-in.'),
          t('Starting credits: optional. The number of credits the account starts with, for example 10. Leave the cell empty to create the account without credits.'),
        ]
      : []),
    t('Upload it on the Account lists page of the admin console; it shows what will happen before anything changes.'),
  ];

  return (
    <section className="card">
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>{text.intro}</p>

        <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
          <div className="small muted">
            {t('Columns')}: <b>{op === 'CREATE' ? t('Student ID, name, initial password, starting credits (optional)') : t('Student ID, name')}</b>
          </div>
          <button type="button" className="btn btn-sm" onClick={() => downloadTemplate(op, text.template, notes)}>
            <Download size={15} aria-hidden="true" /> {t('Download template (.xlsx)')}
          </button>
        </div>

        {op === 'PRIVILEGE' ? (
          <Field label={t('Privilege')} htmlFor="al-priv" help={privilege ? t('{credits} credits a month, {until}.', { credits: fmt.credits(privilege.monthlyCredits), until: privilege.endsOn ? t('until {date}', { date: fmt.date(privilege.endsOn) }) : t('until deleted') }) : undefined}>
            <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
              <select id="al-priv" className="select" style={{ maxWidth: 420 }} value={privilegeId} onChange={(e) => { setPrivilegeId(e.target.value); setPreview(null); }}>
                <option value="">{t('Choose…')}</option>
                {(privileges.data ?? []).filter((p) => p.active).map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
              </select>
              <Link className="btn btn-sm" to="/privileges">{t('Privileges')}</Link>
            </div>
          </Field>
        ) : (
        <div className="grid-2">
          <Field label={t('Name of this list')} htmlFor="al-label" help={t('What it is for. It is kept in the history and, for dormant accounts, shown as the reason.')}>
            <input id="al-label" className="input" maxLength={100} value={label} placeholder={text.placeholder} onChange={(e) => setLabel(e.target.value)} />
            {text.chips.length > 0 && (
              <div className="row" style={{ gap: 6, marginTop: 6, flexWrap: 'wrap' }}>
                {text.chips.map((c) => (
                  <button key={c} type="button" className="btn btn-sm btn-ghost" onClick={() => setLabel(label.trim() ? label : c)}>
                    {c}
                  </button>
                ))}
              </div>
            )}
          </Field>
          {op === 'CREATE' && (
            <Field label={t('Role of the new accounts')} htmlFor="al-role">
              <select id="al-role" className="select" value={role} onChange={(e) => setRole(e.target.value as Role)}>
                <option value="STUDENT">{t('Student')}</option>
                <option value="RESEARCHER">{t('Researcher')}</option>
              </select>
            </Field>
          )}
        </div>
        )}

        {op === 'CREATE' && (
          <fieldset className="field" style={{ border: 0, padding: 0, margin: 0 }}>
            <legend className="label">{t('Initial password')}</legend>
            <label className="check">
              <input type="radio" name="al-pw" checked={passwordMode === 'file'} onChange={() => setPasswordMode('file')} />
              <span>{t('From the file: each person’s own (for example collected with Google Forms)')}</span>
            </label>
            <label className="check">
              <input type="radio" name="al-pw" checked={passwordMode === 'shared'} onChange={() => setPasswordMode('shared')} />
              <span>{t('The same for everyone')}</span>
            </label>
            {passwordMode === 'shared' && (
              <input className="input" style={{ maxWidth: 320, marginTop: 6 }} type="text" autoComplete="off" spellCheck={false} value={shared} aria-label={t('Initial password for everyone')} placeholder={t('At least 8 characters, a letter and a digit')} onChange={(e) => setShared(e.target.value)} />
            )}
            <Alert tone="info">
              {passwordMode === 'shared'
                ? t('A shared password is easy to guess for a classmate who knows a student ID. It works only for 14 days and must be changed at the first sign-in; tell people to sign in soon.')
                : t('Passwords in a Google Forms sheet are readable by everyone with access to it. Delete the form responses after uploading. The initial passwords work for 14 days and must be changed at the first sign-in.')}
            </Alert>
          </fieldset>
        )}

        <Field label={t('File')} htmlFor="al-file" help={t('Excel (.xlsx) or CSV. The file stays on this computer; only the rows are sent.')} error={fileError}>
          <input id="al-file" type="file" className="input" accept=".xlsx,.csv,.tsv,.txt" onChange={(e) => onFile(e.target.files?.[0])} />
        </Field>
        {!sheets && (
          <Field label={t('Or paste rows')} htmlFor="al-paste" help={t('Copy the columns from a spreadsheet and paste them here.')}>
            <textarea id="al-paste" className="textarea" rows={3} value={paste} placeholder={op === 'CREATE' ? '학번\t이름\t초기 비밀번호\t가입 크레딧\n2027123456\t홍길동\t...\t10' : '학번\t이름\n2021123456\t홍길동'} onChange={(e) => setPaste(e.target.value)} />
            {paste.trim() && (
              <button type="button" className="btn btn-sm" style={{ marginTop: 6, alignSelf: 'flex-start' }} onClick={() => load([{ name: t('Pasted rows'), rows: parseDelimited(paste) }], null)}>
                {t('Read pasted rows')}
              </button>
            )}
          </Field>
        )}

        {sheets && cols && (
          <div className="grid-3">
            {sheets.length > 1 && (
              <Field label={t('Sheet')} htmlFor="al-sheet">
                <select id="al-sheet" className="select" value={sheetIdx} onChange={(e) => { const i = Number(e.target.value); setSheetIdx(i); setCols(detectListColumns(sheets[i].rows)); setPreview(null); }}>
                  {sheets.map((s, i) => <option key={s.name} value={i}>{s.name}</option>)}
                </select>
              </Field>
            )}
            <Field label={t('Student ID column')} htmlFor="al-id">
              <select id="al-id" className="select" value={cols.idCol} onChange={(e) => { setCols({ ...cols, idCol: Number(e.target.value) }); setPreview(null); }}>
                {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
              </select>
            </Field>
            <Field label={t('Name column')} htmlFor="al-name">
              <select id="al-name" className="select" value={cols.nameCol} onChange={(e) => { setCols({ ...cols, nameCol: Number(e.target.value) }); setPreview(null); }}>
                <option value={-1}>{t('No names (student ID only)')}</option>
                {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
              </select>
            </Field>
            {op === 'CREATE' && passwordMode === 'file' && (
              <Field label={t('Initial password column')} htmlFor="al-pwcol">
                <select id="al-pwcol" className="select" value={cols.passwordCol} onChange={(e) => { setCols({ ...cols, passwordCol: Number(e.target.value) }); setPreview(null); }}>
                  <option value={-1}>{t('None')}</option>
                  {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
                </select>
              </Field>
            )}
            {op === 'CREATE' && (
              <Field label={t('Starting credits column')} htmlFor="al-crcol" help={t('Optional. An empty cell means no credits for that person.')}>
                <select id="al-crcol" className="select" value={cols.creditsCol} onChange={(e) => { setCols({ ...cols, creditsCol: Number(e.target.value) }); setPreview(null); }}>
                  <option value={-1}>{t('None')}</option>
                  {Array.from({ length: width }, (_, i) => <option key={i} value={i}>{colName(i)}</option>)}
                </select>
              </Field>
            )}
          </div>
        )}

        <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <button type="button" className="btn btn-primary" onClick={check} disabled={busy || !!missing}>
            <FileSpreadsheet size={16} aria-hidden="true" /> {list.length ? fmt.plural(list.length, 'Check {n} row', 'Check {n} rows') : t('Check the list')}
          </button>
          {missing && <span className="small muted">{missing}</span>}
        </div>

        {preview && (
          <>
            <div className="divider" />
            <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
              {counts.map(([o, n]) => {
                const x = outcome(o, false);
                return <Badge key={o} tone={x.tone}>{`${x.label} · ${n}`}</Badge>;
              })}
            </div>
            <label className="check small">
              <input type="checkbox" checked={onlySkipped} onChange={(e) => setOnlySkipped(e.target.checked)} />
              <span>{t('Show only the rows that will be skipped')}</span>
            </label>
            <div className="table-wrap" style={{ maxHeight: 360, overflowY: 'auto', border: '1px solid var(--border)', borderRadius: 'var(--radius)' }}>
              <table className="table responsive">
                <thead>
                  <tr>
                    <th className="num">{t('Row')}</th>
                    <th>{t('Student ID')}</th>
                    <th>{t('Name')}</th>
                    {op !== 'CREATE' && <th>{t('Account now')}</th>}
                    {withCredits && <th className="num">{t('Starting credits')}</th>}
                    <th>{t('Result')}</th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((r, i) => {
                    const x = outcome(r.outcome, false);
                    return (
                      <tr key={`${r.row}-${i}`}>
                        <td className="num subtle" data-label={t('Row')}>{r.row ?? ''}</td>
                        <td className="mono" data-label={t('Student ID')}>{r.studentNo}</td>
                        <td data-label={t('Name')}>{r.name ?? <span className="subtle">—</span>}</td>
                        {op !== 'CREATE' && (
                          <td className="small" data-label={t('Account now')}>
                            {r.currentStatus ? `${r.currentName ?? ''} · ${userStatus(r.currentStatus).label}` : <span className="subtle">—</span>}
                          </td>
                        )}
                        {withCredits && <td className="num" data-label={t('Starting credits')}>{(r.credits ?? 0) > 0 ? fmt.credits(r.credits ?? 0) : <span className="subtle">—</span>}</td>}
                        <td data-label={t('Result')}><Badge tone={x.tone}>{x.label}</Badge></td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {granted.length > 0 && (
              <p className="small" style={{ margin: 0 }}>
                {fmt.plural(granted.length, '{n} account starts with credits', '{n} accounts start with credits')} · {t('{total} credits in total', { total: fmt.credits(grantedTotal) })}
              </p>
            )}
            <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
              <button type="button" className={`btn ${op === 'DORMANT' ? 'btn-danger' : 'btn-primary'}`} disabled={busy || applicable === 0} onClick={() => (op === 'CREATE' ? apply() : setConfirming(true))}>
                {applyLabel}
              </button>
              <span className="small muted">{t('Skipped rows are kept in the history too.')}</span>
            </div>
          </>
        )}
      </div>
      {confirming && (
        <ConfirmDialog
          title={applyLabel}
          confirmLabel={applyLabel}
          danger={op === 'DORMANT'}
          busy={busy}
          onConfirm={apply}
          onClose={() => setConfirming(false)}
        >
          {op === 'DORMANT'
            ? t('These people cannot sign in any more, their running instances stop and their sessions end. Their files are kept; reactivating brings everything back.')
            : t('These accounts can be used again, with their files.')}
        </ConfirmDialog>
      )}
    </section>
  );
}

function HistoryCard() {
  const t = useT();
  const batches = useBatches();
  const opLabel = useOpLabel();
  const [open, setOpen] = useState<number | null>(null);
  const rows = batches.data ?? [];
  return (
    <section className="card">
      <div className="card-header">
        <h2 className="card-title">{t('History')}</h2>
      </div>
      {batches.isLoading ? (
        <Loading />
      ) : batches.error ? (
        <div className="card-body"><ErrorAlert error={batches.error} /></div>
      ) : rows.length === 0 ? (
        <EmptyState icon={<History size={24} />} title={t('No list applied yet')} />
      ) : (
        <div className="table-wrap">
          <table className="table responsive">
            <thead>
              <tr>
                <th>{t('When')}</th>
                <th>{t('Operation')}</th>
                <th>{t('Name')}</th>
                <th>{t('File')}</th>
                <th className="num">{t('Applied')}</th>
                <th>{t('By')}</th>
                <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
              </tr>
            </thead>
            <tbody>
              {rows.map((b) => (
                <tr key={b.id}>
                  <td data-label={t('When')}>{fmt.dateTime(b.createdAt)}</td>
                  <td data-label={t('Operation')}>{b.operation ? opLabel(b.operation) : '—'}</td>
                  <td data-label={t('Name')}><b>{b.label}</b></td>
                  <td data-label={t('File')} className="small muted">{b.fileName ?? '—'}</td>
                  <td className="num" data-label={t('Applied')}>{t('{n} of {total}', { n: b.applied ?? 0, total: b.total ?? 0 })}</td>
                  <td data-label={t('By')}>{b.createdBy ?? '—'}</td>
                  <td className="actions">
                    <button type="button" className="btn btn-sm" onClick={() => setOpen(b.id ?? null)}>{t('Details')}</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {open !== null && <BatchDialog id={open} onClose={() => setOpen(null)} />}
    </section>
  );
}

function BatchDialog({ id, onClose }: { id: number; onClose: () => void }) {
  const t = useT();
  const outcome = useOutcome();
  const opLabel = useOpLabel();
  const batch = useQuery({ queryKey: ['account-batch', id], queryFn: () => api.get<BatchResponse>(`/api/v1/admin/account-batches/${id}`) });
  const b = batch.data;
  const items: BatchItem[] = b?.items ?? [];
  // Lists that granted starting credits show them per row, in the table and in the file
  const withCredits = items.some((i) => (i.credits ?? 0) > 0);
  const csv = () =>
    saveCsv(
      `account-list-${id}.csv`,
      toCsv([
        [t('Row'), t('Student ID'), t('Name'), ...(withCredits ? [t('Starting credits')] : []), t('Result')],
        ...items.map((i) => [i.row ?? '', i.studentNo ?? '', i.name ?? '', ...(withCredits ? [i.credits ?? ''] : []), outcome(i.outcome, true).label]),
      ]),
    );
  return (
    <Modal
      title={b ? `${b.operation ? opLabel(b.operation) : ''} · ${b.label}` : t('History')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={csv} disabled={!items.length}><Download size={15} aria-hidden="true" /> {t('Download CSV')}</button>
          <button type="button" className="btn btn-primary" onClick={onClose}>{t('Close')}</button>
        </>
      }
    >
      {batch.isLoading ? (
        <Loading />
      ) : batch.error ? (
        <ErrorAlert error={batch.error} />
      ) : (
        <div className="stack">
          <p className="small muted" style={{ margin: 0 }}>
            {t('{when} by {who} from {file}: {n} of {total} rows applied.', { when: fmt.dateTime(b?.createdAt), who: b?.createdBy ?? '—', file: b?.fileName ?? t('pasted rows'), n: b?.applied ?? 0, total: b?.total ?? 0 })}
          </p>
          <div className="table-wrap" style={{ maxHeight: 420, overflowY: 'auto' }}>
            <table className="table">
              <thead><tr><th className="num">{t('Row')}</th><th>{t('Student ID')}</th><th>{t('Name')}</th>{withCredits && <th className="num">{t('Starting credits')}</th>}<th>{t('Result')}</th></tr></thead>
              <tbody>
                {items.map((i, k) => {
                  const x = outcome(i.outcome, true);
                  return (
                    <tr key={k}>
                      <td className="num subtle">{i.row ?? ''}</td>
                      <td className="mono">{i.studentNo}</td>
                      <td>{i.name ?? <span className="subtle">—</span>}</td>
                      {withCredits && <td className="num">{(i.credits ?? 0) > 0 ? fmt.credits(i.credits ?? 0) : <span className="subtle">—</span>}</td>}
                      <td><Badge tone={x.tone}>{x.label}</Badge></td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </Modal>
  );
}

// Sizes (instance types): what users choose. The main property of a size is which GPU grades it may run on, like a cloud
// instance family tied to a GPU model (정상원, 11-30: a small size on the A6000 is a waste, and a full grade does not
// spill over to a higher one). Seats per card are a consequence, shown in the fleet picture; editing a size previews
// its effect on every card before saving.
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Layers, Plus, Trash2 } from 'lucide-react';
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
  TierName,
  api,
  fmt,
  type AdminSettings,
  type AdminTier,
  type GpuGrade,
  type GpuModelRow,
  type TierColor,
  useT,
} from '@caps/shared';
import { useAction } from '../action';
import { FleetPicture, pictureOf, seatsBySize, type Draft } from '../fleet';
import { useGpus, useTiers } from '../queries';

const COLORS: TierColor[] = ['BLUE', 'GREEN', 'ORANGE', 'BLACK', 'GRAY'];

const useGrades = () => useQuery({ queryKey: ['gpu-grades'], queryFn: () => api.get<GpuGrade[]>('/api/v1/admin/gpu-grades') });
const useModels = () => useQuery({ queryKey: ['gpu-models'], queryFn: () => api.get<GpuModelRow[]>('/api/v1/admin/gpu-models') });

export function TiersPage() {
  const t = useT();
  const tiers = useTiers();
  const gpus = useGpus();
  const [editing, setEditing] = useState<AdminTier | 'new' | null>(null);
  const rows = tiers.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Sizes')}
        description={t('What users choose. A size gives a fixed amount of GPU memory on the GPU grades you allow; it never spills over to another grade. The picture below shows how the sizes cut every card.')}
        actions={<button type="button" className="btn btn-primary" onClick={() => setEditing('new')}><Plus size={16} aria-hidden="true" />{t('New size')}</button>}
      />
      <div className="stack">
        <section className="card">
          {tiers.isLoading ? (
            <Loading />
          ) : tiers.error ? (
            <div className="card-body"><ErrorAlert error={tiers.error} /></div>
          ) : rows.length === 0 ? (
            <EmptyState icon={<Layers size={24} />} title={t('No sizes yet')}>{t('Create a size, choose its GPU grades, then give it seats on cards.')}</EmptyState>
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Size')}</th>
                    <th>{t('GPU memory')}</th>
                    <th>{t('Runs on')}</th>
                    <th>{t('Home')}</th>
                    <th>{t('Price')}</th>
                    <th>{t('Seats')}</th>
                    <th>{t('State')}</th>
                    <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((x) => (
                    <tr key={x.id}>
                      <td data-label={t('Size')}>
                        <TierName name={x.name} color={x.color} />
                        {x.practice && <span className="badge accent" style={{ marginLeft: 8, height: 20 }}>{t('Course')}</span>}
                      </td>
                      <td className="num" data-label={t('GPU memory')}>{fmt.mib(x.usableMib)}</td>
                      <td data-label={t('Runs on')}>
                        {(x.grades ?? []).length === 0 ? <span className="muted">{t('Any grade')}</span> : (x.grades ?? []).map((g) => <Badge key={g.id}>{g.name}</Badge>)}
                        {(x.gpus ?? []).map((g) => <div key={g.gpuModel} className="small muted">{g.gpuModel} × {g.gpuCount}</div>)}
                      </td>
                      <td className="num" data-label={t('Home')}>{fmt.gb(x.diskQuotaGb)}</td>
                      <td data-label={t('Price')}>{fmt.creditsPerHour(x.creditPerHour, true)}</td>
                      <td className="num" data-label={t('Seats')}>{x.activeInstances ?? 0} / {(x.gpus ?? []).reduce((s, g) => s + (g.slots ?? 0), 0)}</td>
                      <td data-label={t('State')}>{x.enabled ? <Badge tone="ok">{t('Offered')}</Badge> : <Badge>{t('Hidden')}</Badge>}</td>
                      <td className="actions"><button type="button" className="btn btn-sm" onClick={() => setEditing(x)}>{t('Edit')}</button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
        <p className="small muted" style={{ margin: 0 }}>
          {t('Students see only course sizes. Changing a size does not change instances that already run: they keep the size and price they started with. Seats on each card are set on the GPU server pages.')}
        </p>

        <section className="card">
          <div className="card-header"><h2 className="card-title">{t('How the sizes cut the cards')}</h2></div>
          <div className="card-body">
            {gpus.isLoading ? <Loading /> : <FleetPicture cards={gpus.data ?? []} tiers={rows} />}
          </div>
        </section>

        <RunTimeLimitCard />

        <GradesCard />
      </div>
      {editing && <TierDialog tier={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </>
  );
}

function TierDialog({ tier, onClose }: { tier: AdminTier | null; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const grades = useGrades();
  const gpus = useGpus();
  const tiers = useTiers();
  const [f, setF] = useState({
    name: tier?.name ?? '',
    color: (tier?.color ?? 'BLUE') as TierColor,
    usableGib: tier ? String((tier.usableMib ?? 0) / 1024) : '4',
    diskQuotaGb: String(tier?.diskQuotaGb ?? 20),
    creditPerHour: String(tier?.creditPerHour ?? 1),
    computeMode: tier?.computeMode ?? 'UNLIMITED',
    practice: tier?.practice ?? false,
    enabled: tier?.enabled ?? true,
  });
  const [gradeIds, setGradeIds] = useState<number[]>((tier?.grades ?? []).map((g) => g.id ?? 0));
  const usableMib = Math.round(Number(f.usableGib) * 1024);
  const valid = f.name.trim() && usableMib > 0 && Number(f.diskQuotaGb) >= 1 && Number(f.creditPerHour) >= 0;

  // The draft against every card: seats before and after, and what would block saving
  const cards = gpus.data ?? [];
  const all = tiers.data ?? [];
  const draft: Draft = { id: tier?.id, name: f.name.trim() || t('new size'), color: f.color, usableMib: usableMib || 1, gradeIds };
  const before = seatsBySize(cards.map((c) => pictureOf(c, all))).get(tier?.id ?? -1) ?? 0;
  const draftPictures = cards.map((c) => pictureOf(c, all, draft));
  const after = seatsBySize(draftPictures).get(tier?.id ?? -1) ?? 0;
  const over = draftPictures.filter((p) => p.overMib > 0);
  const blocked = draftPictures.filter((p) => p.removed.inUse > 0);
  const gradeOf = (id: number) => (grades.data ?? []).find((g) => g.id === id);
  // A small size allowed on a high grade wastes it: warn when it takes under a quarter of the grade's cards
  const lowestRank = Math.min(...(grades.data ?? []).map((g) => g.rank ?? 0));
  const wasteful = gradeIds
    .map((id) => ({ id, grade: gradeOf(id), cards: cards.filter((c) => c.model?.grade?.id === id) }))
    .filter((x) => x.grade && (x.grade.rank ?? 0) > lowestRank && x.cards.length > 0 && usableMib < Math.min(...x.cards.map((c) => c.poolMib ?? 0)) / 4);

  const save = async () => {
    const body = {
      name: f.name.trim(),
      color: f.color,
      usableMib,
      diskQuotaGb: Number(f.diskQuotaGb),
      creditPerHour: Number(f.creditPerHour),
      computeMode: f.computeMode,
      practice: f.practice,
      enabled: f.enabled,
      gradeIds,
    };
    const ok = tier
      ? await run(() => api.patch(`/api/v1/admin/tiers/${tier.id}`, body), t('Size saved.'), ['tiers', 'nodes', 'gpus', 'gpu-grades'])
      : await run(() => api.post('/api/v1/admin/tiers', body), t('Size created. Give it seats on cards of its grades (GPU server pages).'), ['tiers', 'gpu-grades']);
    if (ok !== undefined) onClose();
  };
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setF({ ...f, [k]: e.target.type === 'checkbox' ? (e.target as HTMLInputElement).checked : e.target.value });
  return (
    <Modal
      title={tier ? t('Edit {name}', { name: tier.name }) : t('New size')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !valid || blocked.length > 0 || over.length > 0}>{t('Save')}</button>
        </>
      }
    >
      <div className="stack">
        <div className="grid-2">
          <Field label={t('Name')} htmlFor="tr-name" help={t('Shown to users, e.g. “g.4gb”.')}>
            <input id="tr-name" className="input" maxLength={30} value={f.name} onChange={set('name')} />
          </Field>
          <Field label={t('Color')} htmlFor="tr-color">
            <select id="tr-color" className="select" value={f.color} onChange={set('color')}>
              {COLORS.map((c) => <option key={c} value={c}>{c.toLowerCase()}</option>)}
            </select>
          </Field>
          <Field label={t('GPU memory (GiB)')} htmlFor="tr-mem" help={t('What users can allocate. The picture below shows how it cuts each card.')}>
            <input id="tr-mem" type="number" min={0.25} step={0.25} className="input" value={f.usableGib} onChange={set('usableGib')} />
          </Field>
          <Field label={t('Home size (GB)')} htmlFor="tr-disk">
            <input id="tr-disk" type="number" min={1} className="input" value={f.diskQuotaGb} onChange={set('diskQuotaGb')} />
          </Field>
          <Field label={t('Price (credits per hour)')} htmlFor="tr-price">
            <input id="tr-price" type="number" min={0} step={0.1} className="input" value={f.creditPerHour} onChange={set('creditPerHour')} />
          </Field>
          <Field label={t('Compute time-slicing')} htmlFor="tr-compute" help={t('A time-slice limit only slows the limited instance down; it does not make neighbours faster. Use it to give an owner lab priority, not as a fairness default.')}>
            <select id="tr-compute" className="select" value={f.computeMode} onChange={set('computeMode')}>
              <option value="UNLIMITED">{t('No limit (recommended)')}</option>
              <option value="SHARE">{t('Limit by seat share')}</option>
            </select>
          </Field>
        </div>
        <fieldset className="field" style={{ border: 0, padding: 0, margin: 0 }}>
          <legend className="label">{t('Runs on GPU grades')}</legend>
          <div>
            {(grades.data ?? []).map((g) => (
              <label key={g.id} className="grade-check">
                <input
                  type="checkbox"
                  checked={gradeIds.includes(g.id ?? 0)}
                  onChange={(e) => setGradeIds(e.target.checked ? [...gradeIds, g.id ?? 0] : gradeIds.filter((x) => x !== g.id))}
                />
                {g.name} <span className="small muted">({(g.models ?? []).join(', ') || t('no cards')})</span>
              </label>
            ))}
          </div>
          <div className="help">{gradeIds.length === 0 ? t('No grade chosen: any card. Choose grades so that small sizes stay off big cards.') : t('Only cards of these grades get seats of this size. When they are full, users wait; it does not move to another grade.')}</div>
        </fieldset>
        <label className="checkbox"><input type="checkbox" checked={f.practice} onChange={set('practice')} /> {t('Course size (students can choose only these)')}</label>
        <label className="checkbox"><input type="checkbox" checked={f.enabled} onChange={set('enabled')} /> {t('Offered to users')}</label>

        <div className="divider" />
        <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
          <b>{t('Preview')}</b>
          {tier && <span className="small muted">{t('Seats of this size: {before} → {after}', { before, after })}</span>}
        </div>
        {wasteful.map((w) => (
          <Alert key={w.id} tone="warn">{t('{grade} cards have {gib} each; this size uses {use} of one. Small sizes on big cards keep them from big jobs.', { grade: w.grade?.name ?? '', gib: fmt.mib(Math.min(...w.cards.map((c) => c.poolMib ?? 0))), use: fmt.mib(usableMib) })}</Alert>
        ))}
        {over.length > 0 && (
          <Alert tone="danger">
            {fmt.plural(over.length, 'With this memory the seats no longer fit on {n} card. Lower its seats on the GPU server page first.', 'With this memory the seats no longer fit on {n} cards. Lower their seats on the GPU server pages first.')}
          </Alert>
        )}
        {blocked.length > 0 && <Alert tone="danger">{t('Instances of this size run on cards outside the chosen grades. Save after they stop.')}</Alert>}
        {gpus.isLoading ? <Loading /> : <FleetPicture cards={cards} tiers={all} draft={draft} />}
      </div>
    </Modal>
  );
}

function GradesCard() {
  const t = useT();
  const grades = useGrades();
  const models = useModels();
  const { run, busy } = useAction();
  const [form, setForm] = useState<{ id?: number; name: string; rank: string; note: string } | null>(null);
  const [deleting, setDeleting] = useState<GpuGrade | null>(null);
  const keys = ['gpu-grades', 'gpu-models', 'gpus', 'tiers'];
  const save = async () => {
    if (!form) return;
    const body = { name: form.name.trim(), rank: Number(form.rank), note: form.note.trim() || null };
    const ok = form.id
      ? await run(() => api.patch(`/api/v1/admin/gpu-grades/${form.id}`, body), t('Saved.'), keys)
      : await run(() => api.post('/api/v1/admin/gpu-grades', body), t('Grade created. Put card models in it below.'), keys);
    if (ok !== undefined) setForm(null);
  };
  return (
    <section className="card">
      <div className="card-header">
        <h2 className="card-title">{t('GPU grades')}</h2>
        <button type="button" className="btn btn-sm" onClick={() => setForm({ name: '', rank: String((grades.data?.length ?? 0) + 1), note: '' })}>
          <Plus size={15} aria-hidden="true" /> {t('New grade')}
        </button>
      </div>
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>{t('Put card models into grades (e.g. Standard: RTX 3060; Workstation: A6000), then choose on each size which grades it runs on. A higher rank means better cards.')}</p>
        {grades.error ? <ErrorAlert error={grades.error} /> : null}
        <div className="table-wrap">
          <table className="table responsive">
            <thead><tr><th>{t('Grade')}</th><th className="num">{t('Rank')}</th><th>{t('Card models')}</th><th>{t('Sizes')}</th><th className="actions"><span className="sr-only">{t('Actions')}</span></th></tr></thead>
            <tbody>
              {(grades.data ?? []).map((g) => (
                <tr key={g.id}>
                  <td data-label={t('Grade')}><b>{g.name}</b>{g.note && <div className="small muted">{g.note}</div>}</td>
                  <td className="num" data-label={t('Rank')}>{g.rank}</td>
                  <td data-label={t('Card models')}>{(g.models ?? []).join(', ') || <span className="subtle">—</span>}</td>
                  <td data-label={t('Sizes')}>{(g.sizes ?? []).join(', ') || <span className="subtle">—</span>}</td>
                  <td className="actions">
                    <div className="row" style={{ gap: 4, justifyContent: 'flex-end' }}>
                      <button type="button" className="btn btn-sm" onClick={() => setForm({ id: g.id, name: g.name ?? '', rank: String(g.rank ?? 0), note: g.note ?? '' })}>{t('Edit')}</button>
                      <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Delete {name}', { name: g.name ?? '' })} onClick={() => setDeleting(g)}><Trash2 size={15} aria-hidden="true" /></button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <h3 style={{ fontSize: 15, margin: '6px 0 0' }}>{t('Card models')}</h3>
        <div className="table-wrap">
          <table className="table responsive">
            <thead><tr><th>{t('Model')}</th><th className="num">{t('Memory')}</th><th className="num">{t('Cards')}</th><th>{t('Grade')}</th></tr></thead>
            <tbody>
              {(models.data ?? []).map((m) => (
                <tr key={m.id}>
                  <td data-label={t('Model')}>{m.name}</td>
                  <td className="num" data-label={t('Memory')}>{fmt.mib(m.vramMib)}</td>
                  <td className="num" data-label={t('Cards')}>{m.cards}</td>
                  <td data-label={t('Grade')}>
                    <select
                      className="select"
                      style={{ maxWidth: 220 }}
                      aria-label={t('Grade of {model}', { model: m.name ?? '' })}
                      value={m.grade?.id ?? ''}
                      disabled={busy}
                      onChange={(e) => run(() => api.put(`/api/v1/admin/gpu-models/${m.id}/grade`, { gradeId: e.target.value ? Number(e.target.value) : null }), t('Grade changed.'), keys)}
                    >
                      <option value="">{t('No grade')}</option>
                      {(grades.data ?? []).map((g) => <option key={g.id} value={g.id}>{g.name}</option>)}
                    </select>
                    {!m.grade && <div className="small" style={{ color: 'var(--warn)' }}>{t('Sizes with grades cannot use these cards until you choose one.')}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
      {form && (
        <Modal title={form.id ? t('Edit grade') : t('New grade')} onClose={() => setForm(null)} footer={<><button type="button" className="btn" onClick={() => setForm(null)}>{t('Cancel')}</button><button type="button" className="btn btn-primary" onClick={save} disabled={busy || !form.name.trim()}>{t('Save')}</button></>}>
          <div className="stack">
            <Field label={t('Name')} htmlFor="gr-name" help={t('E.g. Standard, High, Workstation.')}>
              <input id="gr-name" className="input" maxLength={50} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} autoFocus />
            </Field>
            <Field label={t('Rank')} htmlFor="gr-rank" help={t('Higher is better cards. Used for ordering and to warn about small sizes on big cards.')}>
              <input id="gr-rank" type="number" min={0} max={100} className="input" value={form.rank} onChange={(e) => setForm({ ...form, rank: e.target.value })} />
            </Field>
            <Field label={t('Note (optional)')} htmlFor="gr-note">
              <input id="gr-note" className="input" maxLength={200} value={form.note} onChange={(e) => setForm({ ...form, note: e.target.value })} />
            </Field>
          </div>
        </Modal>
      )}
      {deleting && (
        <ConfirmDialog title={t('Delete “{name}”?', { name: deleting.name ?? '' })} confirmLabel={t('Delete')} danger busy={busy} onConfirm={() => run(() => api.del(`/api/v1/admin/gpu-grades/${deleting.id}`), t('Grade deleted.'), keys).then(() => setDeleting(null))} onClose={() => setDeleting(null)}>
          {t('Its card models get no grade. A grade that sizes use cannot be deleted.')}
        </ConfirmDialog>
      )}
    </section>
  );
}

/** The run-time limit for sizes that share a card (정상원, 11-30): admin-set, off for whole-card sizes */
function RunTimeLimitCard() {
  const t = useT();
  const { run, busy } = useAction();
  const settings = useQuery({ queryKey: ['settings'], queryFn: () => api.get<AdminSettings>('/api/v1/admin/settings') });
  const [form, setForm] = useState<{ hours: string; minutes: string } | null>(null);
  const shown = form ?? { hours: String(settings.data?.runTimeLimitHours ?? ''), minutes: String(settings.data?.runTimeWarningMinutes ?? '') };
  const hours = Number(shown.hours);
  const minutes = Number(shown.minutes);
  const valid = Number.isInteger(hours) && hours >= 0 && hours <= 720 && Number.isInteger(minutes) && minutes >= 0 && minutes <= 1440;
  const save = () =>
    run(() => api.put('/api/v1/admin/settings', { runTimeLimitHours: hours, runTimeWarningMinutes: minutes }), t('Saved. Running instances follow it from the next check (within a minute).'), ['settings']).then(
      (ok) => ok !== undefined && setForm(null),
    );
  return (
    <section className="card">
      <div className="card-header"><h2 className="card-title">{t('Run-time limit')}</h2></div>
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>
          {t('Instances of sizes that share a graphics card stop by themselves after this many hours, so others get a turn. The user is told beforehand; the home is kept. Sizes that take a whole card have no limit. Time while the server was not reporting does not count.')}
        </p>
        {settings.error ? <ErrorAlert error={settings.error} /> : null}
        <div className="row" style={{ gap: 12, flexWrap: 'wrap', alignItems: 'flex-end' }}>
          <Field label={t('Limit (hours, 0 = off)')} htmlFor="rtl-hours">
            <input id="rtl-hours" type="number" min={0} max={720} className="input" style={{ width: 140 }} value={shown.hours} onChange={(e) => setForm({ ...shown, hours: e.target.value })} />
          </Field>
          <Field label={t('Warn before (minutes)')} htmlFor="rtl-min">
            <input id="rtl-min" type="number" min={0} max={1440} className="input" style={{ width: 140 }} value={shown.minutes} onChange={(e) => setForm({ ...shown, minutes: e.target.value })} />
          </Field>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !form || !valid}>{t('Save')}</button>
        </div>
      </div>
    </section>
  );
}

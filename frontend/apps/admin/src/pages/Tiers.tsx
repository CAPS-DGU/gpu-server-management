// Instance tiers: what users choose (정상원, 11-30). A tier is a compute class (Mini … Heavy): card models join it by
// name rules the administrator sets, and it has a menu of GPU-memory choices. A shared choice is an exact slice of a
// card; a whole choice takes n whole cards of at least that memory. Each choice has its own run-time limit, and "No
// limit" is a choice of its own (정상원, 12-03 D). Prices are per
// GB per hour. There are no seats to plan: an instance goes on a card of its tier with room for it, and the live
// picture shows how the cards are used.
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Layers, Pencil, Plus, Trash2 } from 'lucide-react';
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
  gpuShortName,
  type AdminSettings,
  type AdminTier,
  type GpuCard,
  type GpuModelRow,
  type InstanceTier,
  useT,
  useTierLabel,
} from '@caps/shared';
import { useAction } from '../action';
import { FleetPicture, vramLabel } from '../fleet';
import { useGpus } from '../queries';

export const useInstanceTiers = () =>
  useQuery({ queryKey: ['instance-tiers'], queryFn: () => api.get<InstanceTier[]>('/api/v1/admin/instance-tiers'), refetchInterval: 15000 });
const useModels = () => useQuery({ queryKey: ['gpu-models'], queryFn: () => api.get<GpuModelRow[]>('/api/v1/admin/gpu-models') });

/** Everything that shows tiers, choices or cards */
const KEYS = ['instance-tiers', 'gpu-models', 'gpus', 'tiers', 'nodes'];

type TierForm = { id?: number; name: string; rank: string; description: string; rate: string; offered: boolean; rules: string };
type RunLimit = { limited: boolean; hours: string };
type OptionForm = { tierId: number; tierName: string; kind: 'SLICE' | 'WHOLE'; vram: string; cards: string; disk: string; practice: boolean; limit: RunLimit; limitTouched: boolean };
/** Starting limit of a new choice: 4 hours on a shared card, none on whole cards (today's behaviour kept) */
const startLimit = (kind: 'SLICE' | 'WHOLE'): RunLimit => (kind === 'SLICE' ? { limited: true, hours: '4' } : { limited: false, hours: '4' });
const limitValid = (l: RunLimit) => !l.limited || (Number.isInteger(Number(l.hours)) && Number(l.hours) >= 1 && Number(l.hours) <= 720);
/** What the API takes: 0 = no limit */
const limitHours = (l: RunLimit) => (l.limited ? Number(l.hours) : 0);

export function TiersPage() {
  const t = useT();
  const tiers = useInstanceTiers();
  const gpus = useGpus();
  const [tierForm, setTierForm] = useState<TierForm | null>(null);
  const [optionForm, setOptionForm] = useState<OptionForm | null>(null);
  const [editing, setEditing] = useState<AdminTier | null>(null);
  const [deleting, setDeleting] = useState<InstanceTier | null>(null);
  const { run, busy } = useAction();
  const rows = tiers.data ?? [];
  const nextRank = Math.max(0, ...rows.map((r) => r.rank ?? 0)) + 1;

  return (
    <>
      <PageHeader
        title={t('Instance tiers')}
        description={t('What users choose: a tier (how fast the card is) and the GPU memory from its menu. Card models join a tier by name rules; prices are per GB per hour. An instance goes on a card of its tier with room for it, so there are no seats to plan. Tiers no server can take appear greyed out to users.')}
        actions={
          <button type="button" className="btn btn-primary" onClick={() => setTierForm({ name: '', rank: String(nextRank), description: '', rate: '0.3', offered: true, rules: '' })}>
            <Plus size={16} aria-hidden="true" /> {t('New tier')}
          </button>
        }
      />
      <div className="stack">
        {tiers.isLoading ? (
          <Loading />
        ) : tiers.error ? (
          <ErrorAlert error={tiers.error} />
        ) : rows.length === 0 ? (
          <section className="card">
            <EmptyState icon={<Layers size={24} />} title={t('No instance tiers yet')}>{t('Create a tier, give it name rules for its card models, then add its GPU-memory choices.')}</EmptyState>
          </section>
        ) : (
          rows.map((tier) => (
            <TierCardView
              key={tier.id}
              tier={tier}
              cards={(gpus.data ?? []).filter((c) => c.model?.grade?.id === tier.id)}
              onEdit={() =>
                setTierForm({
                  id: tier.id,
                  name: tier.name ?? '',
                  rank: String(tier.rank ?? 0),
                  description: tier.description ?? '',
                  rate: String(tier.creditPerGibHour ?? 0),
                  offered: !!tier.offered,
                  rules: tier.modelRules ?? '',
                })
              }
              onAdd={() => setOptionForm({ tierId: tier.id ?? 0, tierName: tier.name ?? '', kind: 'SLICE', vram: '', cards: '1', disk: '20', practice: false, limit: startLimit('SLICE'), limitTouched: false })}
              onDelete={() => setDeleting(tier)}
              onEditOption={setEditing}
            />
          ))
        )}

        <ModelsCard tiers={rows} />
        <RunTimeNoticeCard />
      </div>

      {tierForm && <TierDialog form={tierForm} onClose={() => setTierForm(null)} />}
      {optionForm && <NewOptionDialog form={optionForm} onClose={() => setOptionForm(null)} />}
      {editing && <EditOptionDialog option={editing} onClose={() => setEditing(null)} />}
      {deleting && (
        <ConfirmDialog
          title={t('Delete “{name}”?', { name: deleting.name ?? '' })}
          confirmLabel={t('Delete')}
          danger
          busy={busy}
          onConfirm={() => run(() => api.del(`/api/v1/admin/instance-tiers/${deleting.id}`), t('Tier deleted.'), KEYS).then(() => setDeleting(null))}
          onClose={() => setDeleting(null)}
        >
          {t('Its card models follow the name rules again (or get no tier). A tier that still has GPU-memory choices cannot be deleted: delete the choices first, or stop offering the tier.')}
        </ConfirmDialog>
      )}
    </>
  );
}

function TierCardView({
  tier,
  cards,
  onEdit,
  onAdd,
  onDelete,
  onEditOption,
}: {
  tier: InstanceTier;
  cards: GpuCard[];
  onEdit: () => void;
  onAdd: () => void;
  onDelete: () => void;
  onEditOption: (o: AdminTier) => void;
}) {
  const t = useT();
  const tierLabel = useTierLabel();
  const { run, busy } = useAction();
  const options = tier.options ?? [];
  const models = tier.models ?? [];
  return (
    <section className="card" aria-labelledby={`tier-${tier.id}`}>
      <div className="card-header" style={{ flexWrap: 'wrap', gap: 8 }}>
        <div className="row" style={{ gap: 10, flexWrap: 'wrap' }}>
          <h2 className="card-title" id={`tier-${tier.id}`}>{tierLabel(tier.name)}</h2>
          {tier.offered ? <Badge tone="ok">{t('Offered')}</Badge> : <Badge>{t('Not offered')}</Badge>}
          {(tier.cardsInService ?? 0) === 0 && tier.offered && <Badge tone="warn">{t('No server yet: users see it greyed out')}</Badge>}
          <span className="small muted">{t('{n} credits per GB-hour', { n: Number(tier.creditPerGibHour ?? 0) })}</span>
        </div>
        <div className="row" style={{ gap: 4 }}>
          <button type="button" className="btn btn-sm" onClick={onAdd}><Plus size={15} aria-hidden="true" /> {t('Add GPU memory')}</button>
          <button type="button" className="btn btn-sm" onClick={onEdit}><Pencil size={15} aria-hidden="true" /> {t('Edit')}</button>
          <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Delete {name}', { name: tier.name ?? '' })} onClick={onDelete}><Trash2 size={15} aria-hidden="true" /></button>
        </div>
      </div>
      <div className="card-body stack">
        {tier.description && <p className="muted" style={{ margin: 0 }}>{t(tier.description)}</p>}
        <div className="small">
          <span className="muted">{t('Card models')}: </span>
          {models.length === 0 ? (
            <span className="subtle">{t('none registered yet')}</span>
          ) : (
            models.map((m) => (
              <span key={m.id} style={{ marginRight: 10 }}>
                <b>{gpuShortName(m.name)}</b> <span className="muted">({m.nominalGib} GB · {t('{n} cards', { n: m.cards ?? 0 })}{m.manual ? ` · ${t('set by hand')}` : ''})</span>
              </span>
            ))
          )}
          <div className="muted" style={{ marginTop: 2 }}>
            {t('Name rule: model names containing {rules}', { rules: tier.modelRules ? `“${tier.modelRules}”` : t('(none)') })}
          </div>
        </div>

        {options.length === 0 ? (
          <Alert tone="info">{t('No GPU-memory choices yet. Add one so users can pick this tier.')}</Alert>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('GPU memory')}</th>
                  <th>{t('Kind')}</th>
                  <th>{t('Card')}</th>
                  <th>{t('Run-time limit')}</th>
                  <th>{t('Price')}</th>
                  <th>{t('Now')}</th>
                  <th className="num">{t('Running')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {options.map((o) => (
                  <tr key={o.id} style={o.enabled ? undefined : { opacity: 0.6 }}>
                    <td data-label={t('GPU memory')}>
                      <b>{vramLabel(o)}</b>
                      {o.practice && <span className="badge accent" style={{ marginLeft: 8, height: 20 }}>{t('Course')}</span>}
                      {!o.enabled && <span className="badge neutral" style={{ marginLeft: 8, height: 20 }}>{t('Off')}</span>}
                    </td>
                    <td data-label={t('Kind')}>{o.kind === 'WHOLE' ? ((o.cardCount ?? 1) > 1 ? t('Whole cards') : t('Whole card')) : t('Shared card')}</td>
                    <td data-label={t('Card')} className="muted">
                      {o.hint?.model ? `${(o.hint.cards ?? 1) > 1 ? `${o.hint.cards} × ` : ''}${gpuShortName(o.hint.model)}` : '—'}
                    </td>
                    <td data-label={t('Run-time limit')}>{o.runTimeLimitHours ? t('{h} h', { h: o.runTimeLimitHours }) : <span className="muted">{t('No limit')}</span>}</td>
                    <td data-label={t('Price')}>{fmt.creditsPerHour(o.creditPerHour, true)}</td>
                    <td data-label={t('Now')}>
                      {!o.enabled ? (
                        <span className="muted">—</span>
                      ) : o.state === 'AVAILABLE' ? (
                        <Badge tone="ok">{t('{n} can start', { n: o.room ?? 0 })}</Badge>
                      ) : o.state === 'FULL' ? (
                        <Badge tone="warn">{t('In use')}</Badge>
                      ) : o.state === 'MAINTENANCE' ? (
                        <Badge tone="info">{t('Server maintenance')}</Badge>
                      ) : (
                        <Badge>{t('No server')}</Badge>
                      )}
                    </td>
                    <td className="num" data-label={t('Running')}>{o.activeInstances ?? 0}</td>
                    <td className="actions">
                      <div className="row" style={{ gap: 4, justifyContent: 'flex-end' }}>
                        <button
                          type="button"
                          className="btn btn-sm"
                          disabled={busy}
                          onClick={() => run(() => api.patch(`/api/v1/admin/tiers/${o.id}`, { enabled: !o.enabled }), o.enabled ? t('Turned off. Running instances keep going.') : t('Turned on.'), KEYS)}
                        >
                          {o.enabled ? t('Turn off') : t('Turn on')}
                        </button>
                        <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Edit {name}', { name: o.name ?? '' })} onClick={() => onEditOption(o)}>
                          <Pencil size={15} aria-hidden="true" />
                        </button>
                        {!o.everUsed && (
                          <button
                            type="button"
                            className="btn btn-ghost btn-icon btn-sm"
                            aria-label={t('Delete {name}', { name: o.name ?? '' })}
                            disabled={busy}
                            onClick={() => run(() => api.del(`/api/v1/admin/tiers/${o.id}`), t('Choice deleted.'), KEYS)}
                          >
                            <Trash2 size={15} aria-hidden="true" />
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {cards.length > 0 && (
          <div>
            <h3 style={{ fontSize: 14, margin: '4px 0 8px' }}>{t('Cards of this tier now')}</h3>
            <FleetPicture cards={cards} only={tier.id} />
          </div>
        )}
      </div>
    </section>
  );
}

function TierDialog({ form: initial, onClose }: { form: TierForm; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const [form, setForm] = useState(initial);
  const rate = Number(form.rate);
  const rank = Number(form.rank);
  const error = !form.name.trim()
    ? t('Enter a name.')
    : !(Number.isFinite(rate) && rate >= 0)
      ? t('Enter the price per GB per hour (0 or more).')
      : !(Number.isInteger(rank) && rank >= 0 && rank <= 100)
        ? t('The rank is a whole number from 0 to 100.')
        : null;
  const save = async () => {
    if (error) return;
    const body = { name: form.name.trim(), rank, description: form.description.trim() || null, creditPerGibHour: rate, offered: form.offered, modelRules: form.rules };
    const ok = form.id
      ? await run(() => api.patch(`/api/v1/admin/instance-tiers/${form.id}`, body), t('Saved. Choices of this tier follow the new name and price; running instances keep theirs.'), KEYS)
      : await run(() => api.post('/api/v1/admin/instance-tiers', body), t('Tier created. Add its GPU-memory choices.'), KEYS);
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={form.id ? t('Edit tier') : t('New tier')}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !!error}>{t('Save')}</button>
        </>
      }
    >
      <div className="stack">
        <div className="grid-2">
          <Field label={t('Name')} htmlFor="tr-name" help={t('Shown to users, e.g. Entry or Pro.')}>
            <input id="tr-name" className="input" maxLength={30} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} autoFocus />
          </Field>
          <Field label={t('Rank')} htmlFor="tr-rank" help={t('Order on the page; higher is faster cards.')}>
            <input id="tr-rank" type="number" min={0} max={100} className="input" value={form.rank} onChange={(e) => setForm({ ...form, rank: e.target.value })} />
          </Field>
        </div>
        <Field label={t('Description (optional)')} htmlFor="tr-desc" help={t('One line for users, e.g. “RTX 30 series. Classes and small training runs.”')}>
          <input id="tr-desc" className="input" maxLength={300} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} />
        </Field>
        <div className="grid-2">
          <Field label={t('Price per GB per hour (credits)')} htmlFor="tr-rate" help={t('A choice costs this × its GB × its cards. Running instances keep the price they started with.')}>
            <input id="tr-rate" type="number" min={0} step={0.01} inputMode="decimal" className="input" value={form.rate} onChange={(e) => setForm({ ...form, rate: e.target.value })} />
          </Field>
          <Field label={t('Card models (name rule)')} htmlFor="tr-rules" help={t('Parts of model names, separated by commas, e.g. “RTX 30” or “A100, H100”. Models you set by hand below are not changed.')}>
            <input id="tr-rules" className="input" maxLength={500} value={form.rules} onChange={(e) => setForm({ ...form, rules: e.target.value })} />
          </Field>
        </div>
        <label className="checkbox">
          <input type="checkbox" checked={form.offered} onChange={(e) => setForm({ ...form, offered: e.target.checked })} />
          {t('Offer this tier to users')}
        </label>
        {!form.offered && <p className="small muted" style={{ margin: 0 }}>{t('Users see it greyed out and cannot create new instances in it. Running instances keep going.')}</p>}
        {error && <div className="small" style={{ color: 'var(--danger)' }}>{error}</div>}
      </div>
    </Modal>
  );
}

function NewOptionDialog({ form: initial, onClose }: { form: OptionForm; onClose: () => void }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const { run, busy } = useAction();
  const [form, setForm] = useState(initial);
  const vram = Number(form.vram);
  const cards = form.kind === 'WHOLE' ? Number(form.cards) : 1;
  const disk = Number(form.disk);
  const error = !(Number.isInteger(vram) && vram >= 1 && vram <= 1024)
    ? t('Enter the GPU memory in whole GB (1 to 1024).')
    : !(Number.isInteger(cards) && cards >= 1 && cards <= 8)
      ? t('Cards: 1 to 8.')
      : !(Number.isInteger(disk) && disk >= 1)
        ? t('Enter the home size in GB.')
        : !limitValid(form.limit)
          ? t('Enter the run-time limit in whole hours (1 to 720).')
          : null;
  const save = async () => {
    if (error) return;
    const ok = await run(
      () => api.post('/api/v1/admin/tiers', { gradeId: form.tierId, kind: form.kind, vramGib: vram, cardCount: cards, diskQuotaGb: disk, practice: form.practice, runTimeLimitHours: limitHours(form.limit) }),
      t('Choice added.'),
      KEYS,
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t('Add GPU memory to {tier}', { tier: tierLabel(form.tierName) })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !!error}>{t('Add')}</button>
        </>
      }
    >
      <div className="stack">
        <div className="choices compact" role="radiogroup" aria-label={t('Kind')}>
          <button type="button" className="choice" role="radio" aria-checked={form.kind === 'SLICE'} onClick={() => setForm({ ...form, kind: 'SLICE', cards: '1', limit: form.limitTouched ? form.limit : startLimit('SLICE') })}>
            <b>{t('Shared card')}</b>
            <span className="small muted">{t('Exactly this much memory on a card others share.')}</span>
          </button>
          <button type="button" className="choice" role="radio" aria-checked={form.kind === 'WHOLE'} onClick={() => setForm({ ...form, kind: 'WHOLE', limit: form.limitTouched ? form.limit : startLimit('WHOLE') })}>
            <b>{t('Whole cards')}</b>
            <span className="small muted">{t('One or more whole cards with at least this much memory.')}</span>
          </button>
        </div>
        <div className="grid-2">
          <Field
            label={form.kind === 'WHOLE' ? t('Memory per card (GB)') : t('GPU memory (GB)')}
            htmlFor="op-vram"
            help={form.kind === 'WHOLE' ? t('Takes the smallest card with at least this much, up to the next larger whole choice of the tier.') : t('The user gets exactly this much; the card’s overhead is added on top.')}
          >
            <input id="op-vram" type="number" min={1} max={1024} className="input" value={form.vram} onChange={(e) => setForm({ ...form, vram: e.target.value })} autoFocus />
          </Field>
          {form.kind === 'WHOLE' && (
            <Field label={t('Cards')} htmlFor="op-cards" help={t('All on one server, same model.')}>
              <input id="op-cards" type="number" min={1} max={8} className="input" value={form.cards} onChange={(e) => setForm({ ...form, cards: e.target.value })} />
            </Field>
          )}
          <Field label={t('Home (GB)')} htmlFor="op-disk">
            <input id="op-disk" type="number" min={1} className="input" value={form.disk} onChange={(e) => setForm({ ...form, disk: e.target.value })} />
          </Field>
        </div>
        <RunLimitField name="op-limit" value={form.limit} onChange={(limit) => setForm({ ...form, limit, limitTouched: true })} />
        <label className="checkbox">
          <input type="checkbox" checked={form.practice} onChange={(e) => setForm({ ...form, practice: e.target.checked })} />
          {t('Course choice (students see only course choices)')}
        </label>
        {error && form.vram !== '' && <div className="small" style={{ color: 'var(--danger)' }}>{error}</div>}
      </div>
    </Modal>
  );
}

function EditOptionDialog({ option, onClose }: { option: AdminTier; onClose: () => void }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const { run, busy } = useAction();
  const [disk, setDisk] = useState(String(option.diskQuotaGb ?? 20));
  const [practice, setPractice] = useState(!!option.practice);
  const [share, setShare] = useState(option.computeMode === 'SHARE');
  const [limit, setLimit] = useState<RunLimit>({ limited: !!option.runTimeLimitHours, hours: String(option.runTimeLimitHours ?? 4) });
  const n = Number(disk);
  const save = async () => {
    const ok = await run(
      () => api.patch(`/api/v1/admin/tiers/${option.id}`, { diskQuotaGb: n, practice, computeMode: share ? 'SHARE' : 'UNLIMITED', runTimeLimitHours: limitHours(limit) }),
      t('Saved.'),
      KEYS,
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t('Edit {name}', { name: tierLabel(option.name) })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !(Number.isInteger(n) && n >= 1) || !limitValid(limit)}>{t('Save')}</button>
        </>
      }
    >
      <div className="stack">
        <p className="small muted" style={{ margin: 0 }}>{t('The memory, kind and cards of a choice do not change; to offer a different amount, add a new choice and turn this one off. Its price follows the tier.')}</p>
        <Field label={t('Home (GB)')} htmlFor="eo-disk">
          <input id="eo-disk" type="number" min={1} className="input" value={disk} onChange={(e) => setDisk(e.target.value)} />
        </Field>
        <RunLimitField name="eo-limit" value={limit} onChange={setLimit} />
        {!limitValid(limit) && <div className="small" style={{ color: 'var(--danger)' }}>{t('Enter the run-time limit in whole hours (1 to 720).')}</div>}
        <label className="checkbox">
          <input type="checkbox" checked={practice} onChange={(e) => setPractice(e.target.checked)} />
          {t('Course choice (students see only course choices)')}
        </label>
        {option.kind !== 'WHOLE' && (
          <>
            <label className="checkbox">
              <input type="checkbox" checked={share} onChange={(e) => setShare(e.target.checked)} />
              {t('Also limit compute to its share of the card')}
            </label>
            <p className="small muted" style={{ margin: 0 }}>
              {t('The limit slows only this instance and leaves the card idle when nobody else is using it (a HAMi time-slice limit). Usually leave it off.')}
            </p>
          </>
        )}
      </div>
    </Modal>
  );
}

/** Card models and their tier: by name rule, by hand, or none */
function ModelsCard({ tiers }: { tiers: InstanceTier[] }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const models = useModels();
  const { run, busy } = useAction();
  const rows = models.data ?? [];
  const change = (id: number, value: string) => {
    const body = value === 'auto' ? { auto: true } : { gradeId: value === 'none' ? null : Number(value) };
    return run(() => api.put(`/api/v1/admin/gpu-models/${id}/tier`, body), t('Tier changed. New instances follow it; running ones are not moved.'), KEYS);
  };
  return (
    <section className="card">
      <div className="card-header"><h2 className="card-title">{t('Card models')}</h2></div>
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>{t('Every model a GPU server reported. A model joins the first tier (by rank) whose name rule matches; set one by hand to override. Cards of a model without a tier take no instances.')}</p>
        {models.error ? <ErrorAlert error={models.error} /> : null}
        {models.isLoading ? (
          <Loading />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead><tr><th>{t('Model')}</th><th className="num">{t('Memory')}</th><th className="num">{t('Cards')}</th><th>{t('Tier')}</th></tr></thead>
              <tbody>
                {rows.map((m) => (
                  <tr key={m.id}>
                    <td data-label={t('Model')}>{m.name}</td>
                    <td className="num" data-label={t('Memory')}>{m.nominalGib} GB</td>
                    <td className="num" data-label={t('Cards')}>{m.cards}</td>
                    <td data-label={t('Tier')}>
                      <select
                        className="select"
                        style={{ maxWidth: 260 }}
                        aria-label={t('Tier of {model}', { model: m.name ?? '' })}
                        value={m.manual ? (m.grade?.id ? String(m.grade.id) : 'none') : 'auto'}
                        disabled={busy}
                        onChange={(e) => change(m.id ?? 0, e.target.value)}
                      >
                        <option value="auto">{t('By name rule: {tier}', { tier: m.ruleGrade?.name ? tierLabel(m.ruleGrade.name) : t('none') })}</option>
                        {tiers.map((g) => <option key={g.id} value={g.id}>{tierLabel(g.name)}</option>)}
                        <option value="none">{t('No tier (takes no instances)')}</option>
                      </select>
                      {!m.grade && <div className="small" style={{ color: 'var(--warn)' }}>{t('Its cards take no instances until it has a tier.')}</div>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  );
}

/** The run-time limit of one choice. "No limit" is a choice of its own, not a zero typed into a number field */
function RunLimitField({ name, value, onChange }: { name: string; value: RunLimit; onChange: (value: RunLimit) => void }) {
  const t = useT();
  return (
    <fieldset className="field" style={{ border: 0, padding: 0, margin: 0 }}>
      <legend className="label">{t('Run-time limit')}</legend>
      <label className="check">
        <input type="radio" name={name} checked={!value.limited} onChange={() => onChange({ ...value, limited: false })} />
        <span>{t('No limit')}</span>
      </label>
      <label className="check">
        <input type="radio" name={name} checked={value.limited} onChange={() => onChange({ ...value, limited: true })} />
        <span>{t('Set a limit')}</span>
      </label>
      {value.limited && (
        <div className="row" style={{ gap: 8, alignItems: 'center', marginTop: 6 }}>
          <input id={`${name}-hours`} type="number" min={1} max={720} className="input" style={{ width: 120 }} value={value.hours} aria-label={t('Run-time limit (hours)')} onChange={(e) => onChange({ limited: true, hours: e.target.value })} />
          <span>{t('hours')}</span>
        </div>
      )}
      <span className="help">
        {value.limited
          ? t('An instance of this choice stops automatically after running this long. The user is told beforehand and the home is kept.')
          : t('An instance of this choice runs until its user stops it or the credits run out.')}
      </span>
    </fieldset>
  );
}

/** How long before the automatic stop users are told. The limit itself belongs to each choice */
function RunTimeNoticeCard() {
  const t = useT();
  const { run, busy } = useAction();
  const settings = useQuery({ queryKey: ['settings'], queryFn: () => api.get<AdminSettings>('/api/v1/admin/settings') });
  const [form, setForm] = useState<string | null>(null);
  const shown = form ?? String(settings.data?.runTimeWarningMinutes ?? '');
  const minutes = Number(shown);
  const valid = shown !== '' && Number.isInteger(minutes) && minutes >= 0 && minutes <= 1440;
  const save = () =>
    run(() => api.put('/api/v1/admin/settings', { runTimeWarningMinutes: minutes }), t('Saved. Running instances follow it from the next check (within a minute).'), ['settings']).then(
      (ok) => ok !== undefined && setForm(null),
    );
  return (
    <section className="card">
      <div className="card-header"><h2 className="card-title">{t('Notice before automatic stop')}</h2></div>
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>
          {t('Users are told this long before an instance stops at its run-time limit (0 = no notice). The limit is set on each GPU-memory choice. Time while the server was not reporting does not count toward the limit.')}
        </p>
        {settings.error ? <ErrorAlert error={settings.error} /> : null}
        <div className="row" style={{ gap: 12, flexWrap: 'wrap', alignItems: 'flex-end' }}>
          <Field label={t('Warn before (minutes)')} htmlFor="rtl-min">
            <input id="rtl-min" type="number" min={0} max={1440} className="input" style={{ width: 140 }} value={shown} onChange={(e) => setForm(e.target.value)} />
          </Field>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || form === null || !valid}>{t('Save')}</button>
        </div>
      </div>
    </section>
  );
}

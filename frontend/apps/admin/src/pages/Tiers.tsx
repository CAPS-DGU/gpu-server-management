import { useState } from 'react';
import { Layers, Plus } from 'lucide-react';
import { Badge, EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, TierName, api, fmt, type AdminTier, type TierColor, useT } from '@caps/shared';
import { useAction } from '../action';
import { useTiers } from '../queries';

const COLORS: TierColor[] = ['BLUE', 'GREEN', 'ORANGE', 'BLACK', 'GRAY'];

export function TiersPage() {
  const t = useT();
  const tiers = useTiers();
  const [editing, setEditing] = useState<AdminTier | 'new' | null>(null);
  const rows = tiers.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Tiers')}
        description={t('The sizes users choose from. A tier fixes the GPU memory a user gets; which GPUs offer it is set per GPU on the server pages.')}
        actions={<button type="button" className="btn btn-primary" onClick={() => setEditing('new')}><Plus size={16} aria-hidden="true" />{t('New tier')}</button>}
      />
      <section className="card">
        {tiers.isLoading ? (
          <Loading />
        ) : tiers.error ? (
          <div className="card-body"><ErrorAlert error={tiers.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Layers size={24} />} title={t('No tiers yet')}>{t('Create a tier, then give it seats on GPUs.')}</EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Tier')}</th>
                  <th>{t('GPU memory')}</th>
                  <th>{t('Home')}</th>
                  <th>{t('Price')}</th>
                  <th>{t('Seats')}</th>
                  <th>{t('Offered on')}</th>
                  <th>{t('State')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((x) => (
                  <tr key={x.id}>
                    <td data-label={t('Tier')}>
                      <TierName name={x.name} color={x.color} />
                      {x.practice && <span className="badge accent" style={{ marginLeft: 8, height: 20 }}>{t('Course')}</span>}
                    </td>
                    <td className="num" data-label={t('GPU memory')}>{fmt.mib(x.usableMib)}</td>
                    <td className="num" data-label={t('Home')}>{fmt.gb(x.diskQuotaGb)}</td>
                    <td data-label={t('Price')}>{fmt.creditsPerHour(x.creditPerHour, true)}</td>
                    <td className="num" data-label={t('Seats')}>{x.activeInstances ?? 0} / {x.match?.slots ?? (x.gpus ?? []).reduce((s, g) => s + (g.slots ?? 0), 0)}</td>
                    <td data-label={t('Offered on')}>
                      {(x.gpus ?? []).length === 0 ? <span className="subtle">{t('No GPU yet')}</span> : (x.gpus ?? []).map((g) => <div key={g.gpuModel} className="small">{g.gpuModel} × {g.gpuCount} · {fmt.plural(g.slots ?? 0, '{n} seat', '{n} seats')}</div>)}
                    </td>
                    <td data-label={t('State')}>{x.enabled ? <Badge tone="ok">{t('Offered')}</Badge> : <Badge>{t('Hidden')}</Badge>}</td>
                    <td className="actions"><button type="button" className="btn btn-sm" onClick={() => setEditing(x)}>{t('Edit')}</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <p className="small muted" style={{ marginTop: 12 }}>
        {t('Students see only course tiers. Changing a tier does not change instances that already run: they keep the size and price they started with.')}
      </p>
      {editing && <TierDialog tier={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </>
  );
}

function TierDialog({ tier, onClose }: { tier: AdminTier | null; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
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
  const usableMib = Math.round(Number(f.usableGib) * 1024);
  const valid = f.name.trim() && usableMib > 0 && Number(f.diskQuotaGb) >= 1 && Number(f.creditPerHour) >= 0;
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
    };
    const ok = tier
      ? await run(() => api.patch(`/api/v1/admin/tiers/${tier.id}`, body), t('Tier saved.'), ['tiers', 'nodes', 'gpus'])
      : await run(() => api.post('/api/v1/admin/tiers', body), t('Tier created. Give it seats on a GPU to offer it.'), ['tiers']);
    if (ok !== undefined) onClose();
  };
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setF({ ...f, [k]: e.target.type === 'checkbox' ? (e.target as HTMLInputElement).checked : e.target.value });
  return (
    <Modal
      title={tier ? t('Edit {name}', { name: tier.name }) : t('New tier')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !valid}>{t('Save')}</button>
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
          <Field label={t('GPU memory (GiB)')} htmlFor="tr-mem" help={t('What users can allocate. Resizing is refused if seats no longer fit.')}>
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
        <label className="checkbox"><input type="checkbox" checked={f.practice} onChange={set('practice')} /> {t('Course tier (students can choose only these)')}</label>
        <label className="checkbox"><input type="checkbox" checked={f.enabled} onChange={set('enabled')} /> {t('Offered to users')}</label>
      </div>
    </Modal>
  );
}

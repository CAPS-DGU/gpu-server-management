import { useState } from 'react';
import { Building2, Plus } from 'lucide-react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, api, fmt, type Lab, useT } from '@caps/shared';
import { useAction } from '../action';
import { useLabs } from '../queries';

export function LabsPage() {
  const t = useT();
  const labs = useLabs();
  const [editing, setEditing] = useState<Lab | 'new' | null>(null);
  const rows = labs.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Labs')}
        description={t('Labs own GPU servers and have members. Name a lab after its professor and room, e.g. “Prof. Kim · 5143”.')}
        actions={<button type="button" className="btn btn-primary" onClick={() => setEditing('new')}><Plus size={16} aria-hidden="true" />{t('New lab')}</button>}
      />
      <section className="card">
        {labs.isLoading ? (
          <Loading />
        ) : labs.error ? (
          <div className="card-body"><ErrorAlert error={labs.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Building2 size={24} />} title={t('No labs yet')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Lab')}</th>
                  <th>{t('Head')}</th>
                  <th>{t('Members')}</th>
                  <th>{t('GPU servers')}</th>
                  <th>{t('Lab credits this week')}</th>
                  <th>{t('Members’ credits')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((l) => (
                  <tr key={l.id}>
                    <td data-label={t('Lab')}><b>{l.name}</b></td>
                    <td data-label={t('Head')}>
                      {(l.heads ?? []).length > 0 ? (l.heads ?? []).map((h) => h.name).join(', ') : <Link to="/users" className="small">{t('Appoint in Users')}</Link>}
                    </td>
                    <td className="num" data-label={t('Members')}>{l.memberCount ?? 0}</td>
                    <td className="num" data-label={t('GPU servers')}>{l.nodeCount ?? 0}</td>
                    <td className="num" data-label={t('Lab credits this week')}>
                      {(l.weeklyCredits ?? 0) > 0 ? t('{used} of {total} used', { used: fmt.credits(l.weeklyUsed), total: fmt.credits(l.weeklyCredits) }) : <span className="subtle">—</span>}
                    </td>
                    <td className="num" data-label={t('Members’ credits')}>{fmt.credits(l.creditBalanceTotal)}</td>
                    <td className="actions"><button type="button" className="btn btn-sm" onClick={() => setEditing(l)}>{t('Edit')}</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      {editing && <LabDialog lab={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </>
  );
}

function LabDialog({ lab, onClose }: { lab: Lab | null; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const [name, setName] = useState(lab?.name ?? '');
  const [weekly, setWeekly] = useState(lab ? String(lab.weeklyCredits ?? 0) : '0');
  const credits = Number(weekly);
  const creditsValid = weekly.trim() !== '' && Number.isFinite(credits) && credits >= 0;
  // The name and the weekly credits are two requests; each is sent only when it changed
  const save = async () => {
    const ok = await run(
      async () => {
        const id = lab ? lab.id : (await api.post<Lab>('/api/v1/admin/labs', { name: name.trim() })).id;
        if (lab && name.trim() !== lab.name) await api.patch(`/api/v1/admin/labs/${id}`, { name: name.trim() });
        if (credits !== (lab?.weeklyCredits ?? 0)) await api.patch(`/api/v1/admin/labs/${id}/credits`, { weeklyCredits: credits });
        return true;
      },
      lab ? t('Saved.') : t('Lab created.'),
      ['labs'],
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={lab ? t('Edit {name}', { name: lab.name }) : t('New lab')}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !name.trim() || !creditsValid}>{t('Save')}</button>
        </>
      }
    >
      <Field label={t('Name')} htmlFor="lab-name">
        <input id="lab-name" className="input" maxLength={50} value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
      <Field
        label={t('Weekly lab credits')}
        htmlFor="lab-weekly"
        error={creditsValid ? undefined : t('Enter zero or a positive number.')}
        help={
          lab && (lab.weeklyUsed ?? 0) > 0
            ? t('Shared by the members and refilled every Monday; unused credits are not carried over. 0 means no lab credits. Used so far this week: {n}.', { n: fmt.credits(lab.weeklyUsed) })
            : t('Shared by the members and refilled every Monday; unused credits are not carried over. 0 means no lab credits.')
        }
      >
        <input id="lab-weekly" className="input" type="number" min={0} step="0.01" inputMode="decimal" value={weekly} onChange={(e) => setWeekly(e.target.value)} />
      </Field>
    </Modal>
  );
}

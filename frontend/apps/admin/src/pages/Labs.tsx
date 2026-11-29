import { useState } from 'react';
import { Building2, Plus } from 'lucide-react';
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
                  <th>{t('Members')}</th>
                  <th>{t('GPU servers')}</th>
                  <th>{t('Members’ credits')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((l) => (
                  <tr key={l.id}>
                    <td data-label={t('Lab')}><b>{l.name}</b></td>
                    <td className="num" data-label={t('Members')}>{l.memberCount ?? 0}</td>
                    <td className="num" data-label={t('GPU servers')}>{l.nodeCount ?? 0}</td>
                    <td className="num" data-label={t('Members’ credits')}>{fmt.credits(l.creditBalanceTotal)}</td>
                    <td className="actions"><button type="button" className="btn btn-sm" onClick={() => setEditing(l)}>{t('Rename')}</button></td>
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
  const save = async () => {
    const ok = lab
      ? await run(() => api.patch(`/api/v1/admin/labs/${lab.id}`, { name: name.trim() }), t('Lab renamed.'), ['labs'])
      : await run(() => api.post('/api/v1/admin/labs', { name: name.trim() }), t('Lab created.'), ['labs']);
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={lab ? t('Rename {name}', { name: lab.name }) : t('New lab')}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !name.trim()}>{t('Save')}</button>
        </>
      }
    >
      <Field label={t('Name')} htmlFor="lab-name">
        <input id="lab-name" className="input" maxLength={50} value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
    </Modal>
  );
}

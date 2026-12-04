import { useState } from 'react';
import { Link } from 'react-router-dom';
import { HardDrive } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Alert, Badge, EmptyState, ErrorAlert, Field, Loading, Meter, Modal, PageHeader, api, errorMessage, fmt, type Home, useT, useToast } from '@caps/shared';
import { useHomes } from '../queries';

export function HomesPage() {
  const t = useT();
  const homes = useHomes();
  const qc = useQueryClient();
  const toast = useToast();
  const [target, setTarget] = useState<Home | null>(null);
  const [busy, setBusy] = useState(false);
  const [typed, setTyped] = useState('');
  const closeDialog = () => {
    setTarget(null);
    setTyped('');
  };

  const remove = async () => {
    if (!target) return;
    setBusy(true);
    try {
      await api.del(`/api/v1/users/me/homes/${encodeURIComponent(target.name!)}`);
      qc.invalidateQueries({ queryKey: ['homes'] });
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
      closeDialog();
    }
  };

  const rows = homes.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Storage')}
        description={t('The home directory of each instance. A home is kept when its instance stops; the name opens the instance.')}
      />
      <section className="card">
        {homes.isLoading ? (
          <Loading />
        ) : homes.error ? (
          <div className="card-body">
            <ErrorAlert error={homes.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<HardDrive size={24} />} title={t('No homes')}>
            {t('A home is created with your first instance.')}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Home')}</th>
                  <th>{t('Used')}</th>
                  <th>{t('Quota')}</th>
                  <th>{t('Last used')}</th>
                  <th>{t('Kept until')}</th>
                  <th className="actions">
                    <span className="sr-only">{t('Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((h) => (
                  <tr key={h.name}>
                    <td className="mono" data-label={t('Home')}>
                      {h.instanceId ? <Link to={`/instances/${h.instanceId}`}>{h.name}</Link> : h.name}
                      {h.deleteProtected && <Badge>{t('Deletion protection')}</Badge>}
                    </td>
                    <td data-label={t('Used')} style={{ minWidth: 160 }}>
                      {h.usedMib !== undefined && h.usedMib !== null && h.totalMib ? (
                        <>
                          <Meter value={h.usedMib} max={h.totalMib} label={t('Space used')} />
                          <div className="meter-label">
                            <span>{fmt.gpuMem(h.usedMib)}</span>
                            <span>{fmt.percent((h.usedMib / h.totalMib) * 100)}</span>
                          </div>
                        </>
                      ) : (
                        <span className="subtle">—</span>
                      )}
                    </td>
                    <td className="num" data-label={t('Quota')}>
                      {fmt.gb(h.sizeGb)}
                    </td>
                    <td data-label={t('Last used')} title={fmt.dateTime(h.lastUsedAt)}>
                      {fmt.relative(h.lastUsedAt)}
                    </td>
                    <td className="nowrap" data-label={t('Kept until')}>
                      {h.inUse ? (
                        <Badge tone="ok">{t('In use')}</Badge>
                      ) : h.deleteRequestedAt ? (
                        <Badge tone="warn">{t('Being deleted')}</Badge>
                      ) : (
                        fmt.date(h.expiresAt)
                      )}
                    </td>
                    <td className="actions">
                      <button type="button" className="btn btn-sm btn-danger-outline" disabled={!!h.inUse || !!h.deleteRequestedAt || !!h.deleteProtected} title={h.deleteProtected ? t('Turn off deletion protection to delete it.') : undefined} onClick={() => setTarget(h)}>
                        {t('Delete')}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <p className="small muted" style={{ marginTop: 12 }}>
        {t('A home that is not used for 90 days is deleted.')}
      </p>
      {target && (
        <Modal
          title={t('Delete home')}
          onClose={closeDialog}
          footer={
            <>
              <button type="button" className="btn" onClick={closeDialog} disabled={busy}>
                {t('Cancel')}
              </button>
              <button type="button" className="btn btn-danger" onClick={remove} disabled={busy || typed.trim() !== target.name}>
                {busy && <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" />}
                {t('Delete')}
              </button>
            </>
          }
        >
          <div className="stack">
            <p>{t('Permanently delete the home {name}? You cannot undo this.', { name: target.name ?? '' })}</p>
            <Alert tone="warn">{t('All files in the home are deleted.')}</Alert>
            <Field label={t('To confirm, enter the name of the home.')} htmlFor="home-confirm">
              <input id="home-confirm" className="input mono" value={typed} placeholder={target.name ?? ''} autoComplete="off" spellCheck={false} onChange={(e) => setTyped(e.target.value)} />
            </Field>
          </div>
        </Modal>
      )}
    </>
  );
}

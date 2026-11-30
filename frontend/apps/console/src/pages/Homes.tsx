import { useState } from 'react';
import { HardDrive } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Badge, ConfirmDialog, EmptyState, ErrorAlert, Loading, Meter, PageHeader, api, errorMessage, fmt, type Home, useT, useToast } from '@caps/shared';
import { useHomes } from '../queries';

export function HomesPage() {
  const t = useT();
  const homes = useHomes();
  const qc = useQueryClient();
  const toast = useToast();
  const [target, setTarget] = useState<Home | null>(null);
  const [busy, setBusy] = useState(false);

  const remove = async () => {
    if (!target) return;
    setBusy(true);
    try {
      await api.del(`/api/v1/users/me/homes/${encodeURIComponent(target.name!)}`);
      toast.show(t('The home {name} will be deleted in a few seconds.', { name: target.name }));
      qc.invalidateQueries({ queryKey: ['homes'] });
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
      setTarget(null);
    }
  };

  const rows = homes.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Storage')}
        description={t('Each instance name has its own home directory on the department NAS. It is kept after the instance stops and is mounted again, on any GPU server, when you create an instance with the same name.')}
      />
      <section className="card">
        {homes.isLoading ? (
          <Loading />
        ) : homes.error ? (
          <div className="card-body">
            <ErrorAlert error={homes.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<HardDrive size={24} />} title={t('No homes yet')}>
            {t('A home is created the first time you create an instance with a name.')}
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
                  <th>{t('Status')}</th>
                  <th className="actions">
                    <span className="sr-only">{t('Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((h) => (
                  <tr key={h.name}>
                    <td className="mono" data-label={t('Home')}>
                      {h.name}
                    </td>
                    <td data-label={t('Used')} style={{ minWidth: 160 }}>
                      {h.usedMib !== undefined && h.usedMib !== null && h.totalMib ? (
                        <>
                          <Meter value={h.usedMib} max={h.totalMib} label={t('Space used')} />
                          <div className="meter-label">
                            <span>{fmt.mib(h.usedMib)}</span>
                            <span>{fmt.percent((h.usedMib / h.totalMib) * 100)}</span>
                          </div>
                        </>
                      ) : (
                        <span className="subtle" title={t('Measured while an instance uses the home')}>
                          {t('Not measured yet')}
                        </span>
                      )}
                    </td>
                    <td className="num" data-label={t('Quota')}>
                      {fmt.gb(h.sizeGb)}
                    </td>
                    <td data-label={t('Last used')} title={fmt.dateTime(h.lastUsedAt)}>
                      {fmt.relative(h.lastUsedAt)}
                    </td>
                    <td data-label={t('Status')}>
                      {h.inUse ? (
                        <Badge tone="ok">{t('In use')}</Badge>
                      ) : h.deleteRequestedAt ? (
                        <Badge tone="warn">{t('Being deleted')}</Badge>
                      ) : (
                        <span className="small muted">{t('Kept until {date}', { date: fmt.date(h.expiresAt) })}</span>
                      )}
                    </td>
                    <td className="actions">
                      <button type="button" className="btn btn-sm btn-danger-outline" disabled={!!h.inUse || !!h.deleteRequestedAt} onClick={() => setTarget(h)} title={h.inUse ? t('Stop the instance using it first') : undefined}>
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
        {t('A home that is not used for 90 days is deleted automatically. The home size is the largest home quota of the choices you used it with.')}
      </p>
      {target && (
        <ConfirmDialog title={t('Delete the home {name}?', { name: target.name })} confirmLabel={t('Delete home')} danger busy={busy} onConfirm={remove} onClose={() => setTarget(null)}>
          <p>{t('All files in it are deleted for good. This cannot be undone.')}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

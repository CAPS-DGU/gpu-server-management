import { useState } from 'react';
import { HardDrive } from 'lucide-react';
import { Badge, ConfirmDialog, EmptyState, ErrorAlert, Loading, Meter, PageHeader, Stat, api, fmt, type Home, useT } from '@caps/shared';
import { useAction } from '../action';
import { useHomes } from '../queries';

export function StoragePage() {
  const t = useT();
  const homes = useHomes();
  const { run, busy } = useAction();
  const [target, setTarget] = useState<Home | null>(null);
  const rows = homes.data ?? [];
  const allocated = rows.reduce((s, h) => s + (h.sizeGb ?? 0), 0);
  const used = rows.reduce((s, h) => s + (h.usedMib ?? 0), 0);
  return (
    <>
      <PageHeader
        title={t('Storage')}
        description={t('Users’ homes on the NAS: one disk image per instance name, mounted on whichever GPU server runs that instance. The image size is a hard quota.')}
      />
      <div className="stack">
        <div className="grid-3">
          <Stat label={t('Homes')} value={rows.length} hint={t('{n} in use now', { n: rows.filter((h) => h.inUse).length })} />
          <Stat label={t('Quota allocated')} value={fmt.gb(allocated)} hint={t('Images grow on the NAS only as files are written')} />
          <Stat label={t('Space used (last measured)')} value={fmt.mib(used)} />
        </div>
        <section className="card">
          {homes.isLoading ? (
            <Loading />
          ) : homes.error ? (
            <div className="card-body"><ErrorAlert error={homes.error} /></div>
          ) : rows.length === 0 ? (
            <EmptyState icon={<HardDrive size={24} />} title={t('No homes yet')} />
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Home')}</th>
                    <th>{t('Owner')}</th>
                    <th>{t('Used')}</th>
                    <th>{t('Quota')}</th>
                    <th>{t('Last used')}</th>
                    <th>{t('Status')}</th>
                    <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((h) => (
                    <tr key={h.name}>
                      <td className="mono" data-label={t('Home')}>{h.name}</td>
                      <td data-label={t('Owner')}>{h.owner ? <>{h.owner.name} <span className="small muted">{h.owner.studentNo}</span></> : <span className="small muted">{t('Deleted account')}</span>}</td>
                      <td data-label={t('Used')} style={{ minWidth: 140 }}>
                        {h.usedMib !== undefined && h.usedMib !== null && h.totalMib ? (
                          <>
                            <Meter value={h.usedMib} max={h.totalMib} label={t('Space used')} />
                            <div className="meter-label"><span>{fmt.mib(h.usedMib)}</span></div>
                          </>
                        ) : <span className="subtle">—</span>}
                      </td>
                      <td className="num" data-label={t('Quota')}>{fmt.gb(h.sizeGb)}</td>
                      <td data-label={t('Last used')}>{fmt.relative(h.lastUsedAt)}</td>
                      <td data-label={t('Status')}>
                        {h.inUse ? <Badge tone="ok">{t('In use')}</Badge> : h.deleteRequestedAt ? <Badge tone="warn">{t('Being deleted')}</Badge> : <span className="small muted">{t('Kept until {date}', { date: fmt.date(h.expiresAt) })}</span>}
                      </td>
                      <td className="actions">
                        <button type="button" className="btn btn-sm btn-danger-outline" disabled={!!h.inUse || !!h.deleteRequestedAt} onClick={() => setTarget(h)}>{t('Delete')}</button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </div>
      {target && (
        <ConfirmDialog
          title={t('Delete the home {name}?', { name: target.name })}
          confirmLabel={t('Delete home')}
          danger
          busy={busy}
          onConfirm={() => run(() => api.del(`/api/v1/admin/homes/${encodeURIComponent(target.name!)}`), t('The home will be deleted in a few seconds.'), ['homes']).then(() => setTarget(null))}
          onClose={() => setTarget(null)}
        >
          <p>{t('All files of {owner} in it are deleted for good.', { owner: target.owner?.name ?? '' })}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

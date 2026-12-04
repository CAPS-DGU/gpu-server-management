import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Play, Plug, Plus, Server } from 'lucide-react';
import {
  Badge,
  ConfirmDialog,
  CopyValue,
  EmptyState,
  ErrorAlert,
  Loading,
  PageHeader,
  Pagination,
  TierName,
  creditsLeft,
  errorMessage,
  fmt,
  instanceStatus,
  type InstanceSummary,
  useT,
  useToast,
} from '@caps/shared';
import { NoCreditsNotice } from '../credits';
import { useCredits, useImageOffered, useInstances, useSshTarget, useStopInstance } from '../queries';
import { useStartAsking } from '../lab';

export function InstanceStatusBadge({ status }: { status: InstanceSummary['status'] }) {
  const s = instanceStatus(status);
  return (
    <Badge tone={s.tone} pulse={s.busy}>
      {s.label}
    </Badge>
  );
}

// The list is the home of the console: the balance and what is being used now, then one row per instance name
// (its latest run). A running row shows the address to connect to; a stopped one starts again in one click.
export function InstancesPage() {
  const t = useT();
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const instances = useInstances('latest', page);
  const credits = useCredits();
  const target = useSshTarget();
  const stop = useStopInstance();
  const start = useStartAsking();
  const offered = useImageOffered();
  const toast = useToast();
  const [stopping, setStopping] = useState<InstanceSummary | null>(null);

  const rows = instances.data?.content ?? [];
  const balance = creditsLeft(credits.data);

  const confirmStop = async () => {
    if (!stopping) return;
    try {
      await stop.mutateAsync(stopping.id!);
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setStopping(null);
    }
  };
  const startAgain = async (i: InstanceSummary) => {
    // Its image is no longer offered: choose another on the create page, with the same name (and so the same home)
    const imageId = i.nextImageId ?? i.imageId;
    if (!offered(imageId)) return navigate(`/instances/new?tier=${i.tier?.id ?? ''}&name=${encodeURIComponent(i.name ?? '')}&image=gone`);
    try {
      const created = await start.run({ name: i.name, tierId: i.tier?.id, imageId });
      if (created) navigate(`/instances/${created.id}`);
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    }
  };

  return (
    <>
      <PageHeader
        title={t('Instances')}
        actions={
          <Link to="/instances/new" className="btn btn-primary">
            <Plus size={16} aria-hidden="true" />
            {t('Create instance')}
          </Link>
        }
      />

      <div className="stack">
        <NoCreditsNotice />
        <div className="inline-stats">
          <span>
            <span className="muted">{t('Credit balance')}</span> <b className="num">{balance === null ? '—' : fmt.credits(balance)}</b>
          </span>
          {!!credits.data?.burnRatePerHour && (
            <span>
              <span className="muted">{t('Using now')}</span> <b className="num">{fmt.creditsPerHour(credits.data.burnRatePerHour)}</b>
            </span>
          )}
        </div>

        <section className="card">
          {instances.isLoading ? (
            <Loading />
          ) : instances.error ? (
            <div className="card-body">
              <ErrorAlert error={instances.error} />
            </div>
          ) : rows.length === 0 ? (
            <EmptyState
              icon={<Server size={24} />}
              title={t('No instances')}
              action={
                <Link to="/instances/new" className="btn btn-primary">
                  <Plus size={16} aria-hidden="true" />
                  {t('Create instance')}
                </Link>
              }
            />
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Name')}</th>
                    <th>{t('Status')}</th>
                    <th>{t('Instance tier')}</th>
                    <th>{t('Run time')}</th>
                    <th className="actions">
                      <span className="sr-only">{t('Actions')}</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((i) => {
                    const running = i.status === 'RUNNING';
                    const active = running || i.status === 'REQUESTED' || i.status === 'PROVISIONING';
                    const ended = i.status === 'STOPPED' || i.status === 'FAILED' || i.status === 'LOST' || i.status === 'REJECTED';
                    return (
                      <tr key={i.id}>
                        <td className="primary-cell" data-label={t('Name')}>
                          <Link to={`/instances/${i.id}`} className="mono">{i.sshUsername}</Link>
                          {i.memo && <div className="small muted cell-clip" title={i.memo}>{i.memo}</div>}
                          {running && (
                            <div className="small muted cell-clip">
                              <CopyValue text={target.command(i.sshUsername ?? '')} label={t('SSH command')} />
                            </div>
                          )}
                        </td>
                        <td data-label={t('Status')}>
                          <InstanceStatusBadge status={i.status} />
                          {running && i.stopsAt && i.serverResponding !== false && (
                            <div className="small muted" style={{ marginTop: 4 }}>{t('Stops at {time}', { time: fmt.timeOrDateTime(i.stopsAt) })}</div>
                          )}
                          {i.serverResponding === false && (
                            <div className="small" style={{ color: i.lost ? 'var(--danger)' : 'var(--warn)', marginTop: 4 }}>
                              {i.lost ? t('Lost contact · not charged') : t('Server not responding · not charged')}
                            </div>
                          )}
                        </td>
                        <td data-label={t('Instance tier')}>
                          <TierName name={i.tier?.name} color={i.tier?.color} />
                        </td>
                        <td className="num nowrap" data-label={t('Run time')}>
                          {i.startedAt ? fmt.duration(i.startedAt, i.endedAt) : '—'}
                          {i.endedAt && <div className="small subtle">{t('stopped {when}', { when: fmt.relative(i.endedAt) })}</div>}
                        </td>
                        <td className="actions" data-label="">
                          <span className="row" style={{ justifyContent: 'flex-end', flexWrap: 'nowrap' }}>
                            {running && (
                              <Link to={`/instances/${i.id}/connect`} className="btn btn-sm">
                                <Plug size={14} aria-hidden="true" />
                                {t('Connect')}
                              </Link>
                            )}
                            {active && (
                              <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setStopping(i)}>
                                {t('Stop')}
                              </button>
                            )}
                            {ended && (
                              <button type="button" className="btn btn-sm" onClick={() => startAgain(i)} disabled={start.isPending}>
                                <Play size={13} aria-hidden="true" />
                                {t('Start')}
                              </button>
                            )}
                          </span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
              <Pagination page={page} totalPages={instances.data?.totalPages ?? 0} total={instances.data?.totalElements ?? 0} onPage={setPage} />
            </div>
          )}
        </section>
      </div>

      {start.dialog}
      {stopping && (
        <ConfirmDialog title={t('Stop {name}?', { name: stopping.sshUsername })} confirmLabel={t('Stop')} danger busy={stop.isPending} onConfirm={confirmStop} onClose={() => setStopping(null)}>
          <p>
            {stopping.keepsSystem
              ? t('Running programs end. Files in your home (~) and what you installed with sudo are kept.')
              : t('Running programs end, and files outside your home (~) are deleted.')}
          </p>
        </ConfirmDialog>
      )}
    </>
  );
}

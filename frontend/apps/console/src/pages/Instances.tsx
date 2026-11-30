import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { KeyRound, Plus, Server, TerminalSquare } from 'lucide-react';
import {
  Alert,
  Badge,
  ConfirmDialog,
  CopyBox,
  EmptyState,
  ErrorAlert,
  Loading,
  PageHeader,
  Pagination,
  TierName,
  errorMessage,
  fmt,
  instanceStatus,
  isActive,
  type InstanceSummary,
  useAuth,
  useT,
  useToast,
} from '@caps/shared';
import { type Scope, useConfig, useCredits, useInstances, useStopInstance } from '../queries';

export function InstanceStatusBadge({ status }: { status: InstanceSummary['status'] }) {
  const s = instanceStatus(status);
  return (
    <Badge tone={s.tone} pulse={s.busy}>
      {s.label}
    </Badge>
  );
}

export function InstancesPage() {
  const t = useT();
  const navigate = useNavigate();
  const { me } = useAuth();
  const [scope, setScope] = useState<Scope>('latest');
  const [page, setPage] = useState(0);
  const instances = useInstances(scope, page);
  const credits = useCredits();
  const config = useConfig();
  const stop = useStopInstance();
  const toast = useToast();
  const [stopping, setStopping] = useState<InstanceSummary | null>(null);

  const rows = instances.data?.content ?? [];
  const activeCount = rows.filter((i) => isActive(i.status)).length;
  const noKeys = (me?.sshKeyCount ?? 0) === 0;
  const limit = config.data?.maxActiveInstances;

  const confirmStop = async () => {
    if (!stopping) return;
    try {
      await stop.mutateAsync(stopping.id!);
      toast.show(t('Stopping {name}. Files in its home are kept.', { name: stopping.sshUsername }));
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setStopping(null);
    }
  };

  return (
    <>
      <PageHeader
        title={t('Instances')}
        description={t('GPU environments you reach with your own SSH client. Each runs on one of the department’s GPU servers with a fixed share of a GPU’s memory.')}
        actions={
          <Link to="/instances/new" className="btn btn-primary">
            <Plus size={16} aria-hidden="true" />
            {t('Create instance')}
          </Link>
        }
      />

      <div className="stack">
        {noKeys && config.data?.notebooksEnabled && (
          <Alert
            tone="info"
            title={t('Connecting with SSH? Add a key first')}
            action={
              <Link to="/ssh-keys" className="btn btn-sm">
                <KeyRound size={14} aria-hidden="true" />
                {t('Add SSH key')}
              </Link>
            }
          >
            {t('JupyterLab in the browser needs no key. For a terminal, VS Code or file copies, add the public key of your computer; there are no passwords.')}
          </Alert>
        )}
        {noKeys && !config.data?.notebooksEnabled && (
          <Alert
            tone="warn"
            title={t('Add an SSH key before you create an instance')}
            action={
              <Link to="/ssh-keys" className="btn btn-sm">
                <KeyRound size={14} aria-hidden="true" />
                {t('Add SSH key')}
              </Link>
            }
          >
            {t('Instances accept SSH logins with your registered public keys only. There are no passwords.')}
          </Alert>
        )}

        <div className="grid-3">
          <div className="card stat">
            <div className="label">{t('Active instances')}</div>
            <div className="value">
              {scope === 'all' || scope === 'latest' ? activeCount : rows.length}
              {limit ? <span className="muted" style={{ fontSize: 15, fontWeight: 500 }}> / {limit}</span> : null}
            </div>
            <div className="hint">{t('How many you can run at the same time')}</div>
          </div>
          <div className="card stat">
            <div className="label">{t('Credit balance')}</div>
            <div className="value">{credits.data ? fmt.credits(credits.data.balance) : '—'}</div>
            <div className="hint">
              {credits.data?.burnRatePerHour
                ? t('Using {rate} now', { rate: fmt.creditsPerHour(credits.data.burnRatePerHour) })
                : (credits.data?.balance ?? 0) < 0 && !credits.data?.enforced
                  ? t('Below zero: usage is recorded, instances keep running')
                  : t('Nothing is being charged now')}
            </div>
          </div>
          <div className="card stat">
            <div className="label">{t('Connect with')}</div>
            <div className="value mono" style={{ fontSize: 15, marginTop: 6 }}>
              ssh {me?.studentNo ?? 'id'}@{config.data?.accessHost ?? '…'}
            </div>
            <div className="hint">{t('Named instances add -name to the user name')}</div>
          </div>
        </div>

        <section className="card">
          <div className="card-header">
            <div className="tabs" role="tablist" style={{ margin: 0, border: 0 }}>
              {(
                [
                  ['latest', t('Current')],
                  ['active', t('Active only')],
                  ['all', t('All history')],
                ] as [Scope, string][]
              ).map(([value, label]) => (
                <button
                  key={value}
                  type="button"
                  role="tab"
                  aria-selected={scope === value}
                  onClick={() => {
                    setScope(value);
                    setPage(0);
                  }}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>
          {instances.isLoading ? (
            <Loading />
          ) : instances.error ? (
            <div className="card-body">
              <ErrorAlert error={instances.error} />
            </div>
          ) : rows.length === 0 ? (
            <EmptyState
              icon={<Server size={24} />}
              title={scope === 'active' ? t('No active instances') : t('No instances yet')}
              action={
                <Link to="/instances/new" className="btn btn-primary">
                  <Plus size={16} aria-hidden="true" />
                  {t('Create instance')}
                </Link>
              }
            >
              {t('Pick a tier and GPU memory, and in about 15 seconds you get an address to connect to with SSH.')}
            </EmptyState>
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Name')}</th>
                    <th>{t('Status')}</th>
                    <th>{t('Instance tier')}</th>
                    <th>{t('GPU memory')}</th>
                    <th>{t('Run time')}</th>
                    <th>{t('Connect')}</th>
                    <th className="actions">
                      <span className="sr-only">{t('Actions')}</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((i) => (
                    <tr key={i.id} onClick={(e) => (e.target as HTMLElement).closest('a,button') || navigate(`/instances/${i.id}`)} style={{ cursor: 'pointer' }}>
                      <td className="primary-cell" data-label={t('Name')}>
                        <Link to={`/instances/${i.id}`}>{i.name ?? t('Default')}</Link>
                        <div className="small muted mono">{i.sshUsername}</div>
                      </td>
                      <td data-label={t('Status')}>
                        <InstanceStatusBadge status={i.status} />
                        {i.stopsAt && i.serverResponding !== false && (
                          <div className="small muted" style={{ marginTop: 4 }}>{t('Stops at {time}', { time: fmt.dateTime(i.stopsAt) })}</div>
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
                      <td className="num hide-sm" data-label={t('GPU memory')}>
                        {fmt.mib(i.usableMib)}
                      </td>
                      <td className="num" data-label={t('Run time')}>
                        {i.startedAt ? fmt.duration(i.startedAt, i.endedAt) : '—'}
                        {i.endedAt && <div className="small subtle">{t('ended {when}', { when: fmt.relative(i.endedAt) })}</div>}
                      </td>
                      <td className={i.status === 'RUNNING' && i.sshCommand ? 'block-cell' : undefined} data-label={t('Connect')} style={{ minWidth: 220 }}>
                        {i.status === 'RUNNING' && i.sshCommand ? (
                          <CopyBox text={i.sshCommand} label={t('SSH command')} />
                        ) : i.status === 'STOPPED' || i.status === 'FAILED' || i.status === 'LOST' ? (
                          <span className="small muted">{t('GPU released · files kept in home')}</span>
                        ) : (
                          <span className="subtle">—</span>
                        )}
                      </td>
                      <td className="actions" data-label="">
                        {i.status === 'RUNNING' && (
                          <Link to={`/instances/${i.id}`} className="btn btn-sm btn-ghost" title={t('How to connect')}>
                            <TerminalSquare size={14} aria-hidden="true" />
                          </Link>
                        )}
                        {(i.status === 'REQUESTED' || i.status === 'PROVISIONING' || i.status === 'RUNNING') && (
                          <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setStopping(i)}>
                            {t('Stop')}
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <Pagination page={page} totalPages={instances.data?.totalPages ?? 0} total={instances.data?.totalElements ?? 0} onPage={setPage} />
            </div>
          )}
        </section>
      </div>

      {stopping && (
        <ConfirmDialog
          title={t('Stop {name}?', { name: stopping.sshUsername })}
          confirmLabel={t('Stop instance')}
          danger
          busy={stop.isPending}
          onConfirm={confirmStop}
          onClose={() => setStopping(null)}
        >
          <div className="stack-sm">
            <p>{t('Running programs end and the GPU share goes back to the pool. Charging stops.')}</p>
            <p className="muted">
              {t('Files in your home are kept. Create an instance with the same name to continue where you left off.')}
            </p>
          </div>
        </ConfirmDialog>
      )}
    </>
  );
}

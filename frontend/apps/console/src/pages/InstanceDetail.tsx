import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { BookOpen, Check, Circle, ExternalLink, LineChart, Loader2, RotateCcw, Square } from 'lucide-react';
import {
  Alert,
  Card,
  ConfirmDialog,
  GpuMemoryUse,
  CopyBox,
  ErrorAlert,
  Loading,
  PageHeader,
  TierName,
  endReason,
  errorMessage,
  fmt,
  isActive,
  api,
  type InstanceDetail,
  type NotebookLink,
  useT,
  useToast,
} from '@caps/shared';
import { useConfig, useInstance, useStopInstance } from '../queries';
import { InstanceStatusBadge } from './Instances';
import { SshTroubleshooting, ToolsGuide } from '../guides';

export function InstanceDetailPage() {
  const t = useT();
  const { id } = useParams();
  const navigate = useNavigate();
  const instance = useInstance(Number(id));
  const stop = useStopInstance();
  const toast = useToast();
  const [confirm, setConfirm] = useState(false);

  if (instance.isLoading) return <Loading />;
  if (instance.error || !instance.data)
    return (
      <>
        <PageHeader crumbs={<Link to="/instances">{t('Instances')}</Link>} title={t('Instance')} />
        <ErrorAlert error={instance.error} />
      </>
    );
  const i = instance.data;
  const whole = i.tier?.kind === 'WHOLE';
  const cards = i.tier?.cardCount ?? 1;
  const canStop = i.status === 'REQUESTED' || i.status === 'PROVISIONING' || i.status === 'RUNNING';
  const ended = !isActive(i.status);

  const doStop = async () => {
    try {
      await stop.mutateAsync(i.id!);
      toast.show(t('Stopping {name}. Files in its home are kept.', { name: i.sshUsername }));
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setConfirm(false);
    }
  };

  return (
    <>
      <PageHeader
        crumbs={<Link to="/instances">{t('Instances')}</Link>}
        title={
          <span className="row" style={{ gap: 12 }}>
            <span className="mono">{i.sshUsername}</span>
            <InstanceStatusBadge status={i.status} />
          </span>
        }
        description={i.name ? t('Instance “{name}”', { name: i.name }) : t('Your default instance')}
        actions={
          <>
            {canStop && (
              <button type="button" className="btn btn-danger-outline" onClick={() => setConfirm(true)}>
                <Square size={14} aria-hidden="true" />
                {t('Stop')}
              </button>
            )}
            {ended && (
              <button type="button" className="btn btn-primary" onClick={() => navigate(`/instances/new?tier=${i.tier?.id ?? ''}&name=${i.name ?? ''}`)}>
                <RotateCcw size={14} aria-hidden="true" />
                {t('Launch again')}
              </button>
            )}
          </>
        }
      />

      <div className="stack">
        {i.serverResponding === false && (
          <Alert tone={i.lost ? 'danger' : 'warn'} title={i.lost ? t('Lost contact with the GPU server') : t('The GPU server is not responding')}>
            <div className="stack-sm">
              <p>
                {t('The server running this instance has not reported since {when}. SSH and JupyterLab may not work meanwhile.', {
                  when: fmt.relative(i.serverLastSeenAt),
                })}
              </p>
              <p className="muted">
                {t('You are not charged while the server is silent. This is usually a network or power problem in the lab. The instance continues when the server is back; files saved in your home are kept.')}
              </p>
              {i.lost && (
                <p className="muted">
                  {t('It no longer counts toward your instance limit, so you can start a new one on another server. Its home stays with it until the server returns, to keep the files safe; a new instance with a different name gets its own home.')}
                </p>
              )}
            </div>
          </Alert>
        )}
        {i.stopsAt && (
          <Alert tone={new Date(i.stopsAt).getTime() - Date.now() < 30 * 60_000 ? 'warn' : 'info'} title={t('Stops automatically at {time}', { time: fmt.dateTime(i.stopsAt) })}>
            {t('Instances on a shared graphics card have a run-time limit, so classmates get their turn. You get a notification beforehand. Files in your home are kept; you can start again afterwards.')}
          </Alert>
        )}
        {(i.status === 'REQUESTED' || i.status === 'PROVISIONING') && <StartProgress status={i.status} />}
        {i.status === 'STOPPING' && <Alert tone="info">{t('Stopping. The GPU share is released as soon as the container ends.')}</Alert>}
        {ended && <EndedNotice instance={i} />}
        {i.status === 'RUNNING' && i.connection?.jupyterUrl && <NotebookCard instance={i} />}
        {i.status === 'RUNNING' && <ConnectCard instance={i} />}

        <div className="grid-2">
          <Card title={t('Details')}>
            <dl className="kv">
              <dt>{t('Instance tier')}</dt>
              <dd>
                <TierName name={i.tier?.name} color={i.tier?.color} />
              </dd>
              <dt>{t('GPU memory')}</dt>
              <dd>
                {whole
                  ? cards > 1
                    ? t('{n} whole cards, {mem} each', { n: cards, mem: fmt.mib(i.usableMib) })
                    : t('Whole card ({mem})', { mem: fmt.mib(i.usableMib) })
                  : t('{mem} on a shared card', { mem: fmt.mib(i.usableMib) })}
              </dd>
              {i.status === 'RUNNING' && (
                <>
                  <dt>{t('In use now')}</dt>
                  <dd>
                    <GpuMemoryUse usage={i.gpuMemory} limitMib={i.usableMib} />
                    <div className="small subtle" style={{ marginTop: 4 }}>
                      {i.gpuMemory?.reportedAt
                        ? t('Measured on the GPU server {when}. Includes CUDA’s own working memory, so it can read a little above your share. Very short spikes between measurements are not seen.', { when: fmt.relative(i.gpuMemory.reportedAt) })
                        : t('Shown after your first program uses the GPU.')}
                    </div>
                  </dd>
                </>
              )}
              <dt>{t('Home')}</dt>
              <dd>
                <span className="mono">{i.sshUsername}</span> · {fmt.gb(i.diskQuotaGb)} ·{' '}
                <Link to="/homes">{t('Storage')}</Link>
              </dd>
              <dt>{t('Software image')}</dt>
              <dd>{i.image?.name ?? '—'}</dd>
              <dt>{t('Shared datasets')}</dt>
              <dd>
                <span className="mono">/datasets</span> <span className="muted">({t('read-only')})</span>
              </dd>
            </dl>
          </Card>
          <Card title={t('Usage')}>
            <dl className="kv">
              <dt>{t('Requested')}</dt>
              <dd>{fmt.dateTime(i.createdAt)}</dd>
              <dt>{t('Started')}</dt>
              <dd>{fmt.dateTime(i.startedAt)}</dd>
              {i.endedAt && (
                <>
                  <dt>{t('Ended')}</dt>
                  <dd>{fmt.dateTime(i.endedAt)}</dd>
                </>
              )}
              <dt>{t('Running time')}</dt>
              <dd className="num">{i.startedAt ? fmt.duration(i.startedAt, i.endedAt) : '—'}</dd>
              <dt>{t('Price')}</dt>
              <dd>{fmt.creditsPerHour(i.creditPerHour)}</dd>
              <dt>{t('Credits used')}</dt>
              <dd className="num">
                {fmt.credits(i.accruedCredit)}
                {(i.unbilledSeconds ?? 0) > 0 && (
                  <div className="small muted">{t('Not charged: {time} while the server was not reporting', { time: fmt.seconds(i.unbilledSeconds) })}</div>
                )}
              </dd>
            </dl>
          </Card>
        </div>

        <Card title={t('What to expect')}>
          <ul className="stack-sm" style={{ margin: 0, paddingLeft: 18 }}>
            {whole ? (
              <>
                <li>
                  {cards > 1
                    ? t('Inside the instance, nvidia-smi shows {n} GPUs. They are yours alone; nobody else runs on them while the instance runs.', { n: cards })
                    : t('Inside the instance, nvidia-smi shows the whole GPU. It is yours alone; nobody else runs on it while the instance runs.')}
                </li>
                {cards > 1 && <li>{t('Use them together with PyTorch DDP or torchrun (e.g. torchrun --nproc_per_node={n} train.py), or one per program with CUDA_VISIBLE_DEVICES.', { n: cards })}</li>}
                <li>{t('Whole-card instances have no run-time limit, but they cost more per hour: stop the instance when you are done.')}</li>
              </>
            ) : (
              <>
                <li>{t('Inside the instance, nvidia-smi shows a GPU with about {mem} of memory: that is your share, not the whole card.', { mem: fmt.mib(i.usableMib) })}</li>
                <li>{t('Asking for more GPU memory than your share gives a normal out-of-memory error. Lower the batch size or free memory, and continue.')}</li>
                <li>{t('Other people may use the same GPU at the same time. Their programs cannot see yours, but the GPU’s speed is shared.')}</li>
              </>
            )}
            <li>{t('Only your home ({home}) is kept after the instance stops. /tmp and anything outside your home are discarded.', { home: '~' })}</li>
            <li>{t('JupyterLab runs inside the same instance: same GPU share, same home, same files as your SSH sessions.')}</li>
          </ul>
        </Card>
      </div>

      {confirm && (
        <ConfirmDialog title={t('Stop {name}?', { name: i.sshUsername })} confirmLabel={t('Stop instance')} danger busy={stop.isPending} onConfirm={doStop} onClose={() => setConfirm(false)}>
          <div className="stack-sm">
            <p>{t('Running programs end and the GPU share goes back to the pool. Charging stops.')}</p>
            <p className="muted">{t('Files in your home are kept. Create an instance with the same name to continue where you left off.')}</p>
          </div>
        </ConfirmDialog>
      )}
    </>
  );
}

function StartProgress({ status }: { status: InstanceDetail['status'] }) {
  const t = useT();
  const steps = [
    { key: 'REQUESTED', label: t('Request received') },
    { key: 'PLACING', label: t('Finding a GPU server with room') },
    { key: 'PROVISIONING', label: t('Starting the container and mounting your home') },
    { key: 'RUNNING', label: t('Ready to connect') },
  ];
  const at = status === 'REQUESTED' ? 1 : 2;
  return (
    <Card title={t('Starting your instance')}>
      <ol className="stack-sm" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
        {steps.map((s, idx) => (
          <li key={s.key} className="row" style={{ color: idx > at ? 'var(--text-subtle)' : undefined }}>
            {idx < at ? (
              <Check size={16} color="var(--ok)" aria-hidden="true" />
            ) : idx === at ? (
              <Loader2 size={16} className="spin" style={{ animation: 'spin 1s linear infinite' }} aria-hidden="true" />
            ) : (
              <Circle size={16} aria-hidden="true" />
            )}
            {s.label}
          </li>
        ))}
      </ol>
      <p className="small muted" style={{ marginTop: 10 }}>{t('This usually takes 10–20 seconds. The page updates by itself.')}</p>
    </Card>
  );
}

function EndedNotice({ instance: i }: { instance: InstanceDetail }) {
  const t = useT();
  const reason = endReason(i.endReason);
  const bad = i.status === 'FAILED' || i.status === 'LOST' || i.status === 'REJECTED' || (i.endReason && !['USER_STOP', 'ADMIN_STOP'].includes(i.endReason));
  return (
    <Alert tone={bad ? 'warn' : 'info'} title={reason || t('This instance has ended')}>
      <div className="stack-sm">
        {/* Only an administrator's own words are shown; for other reasons the label above says it in the user's language */}
        {i.endReason === 'ADMIN_STOP' && i.endMessage && (
          <p>
            <b>{t('Message from the administrator:')}</b> {i.endMessage}
          </p>
        )}
        {i.endReason === 'RUNNER_TIMEOUT' && <p>{t('Nothing was charged. Try again; another GPU server may take it.')}</p>}
        {i.status === 'FAILED' && i.endReason === 'INIT_FAILED' && <p>{t('Nothing was charged. Try again; if it fails again, tell an administrator the instance name.')}</p>}
        {i.status === 'LOST' && <p>{t('Files in your home were saved up to the moment the server went away.')}</p>}
        <p className="muted">{t('Your files are kept in the home {home}. Launch again with the same name to continue.', { home: i.sshUsername })}</p>
      </div>
    </Alert>
  );
}

/**
 * Opens JupyterLab (or TensorBoard inside it) in a new tab. The tab is opened during the click so that popup blockers
 * allow it, then sent to the one-time ticket URL; the new page gets no handle back to the console.
 */
function NotebookCard({ instance: i }: { instance: InstanceDetail }) {
  const t = useT();
  const toast = useToast();
  const [busy, setBusy] = useState<'lab' | 'tensorboard' | null>(null);
  const open = async (target: 'lab' | 'tensorboard') => {
    const tab = window.open('about:blank', '_blank');
    setBusy(target);
    try {
      const link = await api.post<NotebookLink>(`/api/v1/instances/${i.id}/notebook${target === 'tensorboard' ? '?target=tensorboard' : ''}`);
      if (tab) {
        tab.opener = null;
        tab.location.href = link.url!;
      } else {
        window.location.href = link.url!;
      }
    } catch (e) {
      tab?.close();
      toast.show(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };
  return (
    <Card title={t('JupyterLab')}>
      <div className="stack">
        <div className="row" style={{ flexWrap: 'wrap' }}>
          <button type="button" className="btn btn-primary" onClick={() => open('lab')} disabled={busy !== null}>
            {busy === 'lab' ? <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" /> : <BookOpen size={15} aria-hidden="true" />}
            {t('Open JupyterLab')}
            <ExternalLink size={13} aria-hidden="true" />
          </button>
          <button type="button" className="btn" onClick={() => open('tensorboard')} disabled={busy !== null}>
            {busy === 'tensorboard' ? <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" /> : <LineChart size={15} aria-hidden="true" />}
            {t('Open TensorBoard')}
            <ExternalLink size={13} aria-hidden="true" />
          </button>
        </div>
        <p className="small muted">
          {t('Opens in a new tab, signed in, in your home. No SSH key or port forwarding needed. Only you can open it.')}
        </p>
        <div className="stack-sm">
          <p className="small muted">{t('For TensorBoard, start it first in a JupyterLab terminal or over SSH, then open it here:')}</p>
          <CopyBox text="tensorboard --logdir runs" label={t('TensorBoard command')} />
        </div>
      </div>
    </Card>
  );
}

function ConnectCard({ instance: i }: { instance: InstanceDetail }) {
  const t = useT();
  const config = useConfig();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  const user = i.sshUsername ?? '';
  return (
    <Card title={t('Connect with SSH')}>
      <div className="stack">
        <div className="stack-sm">
          <CopyBox text={i.sshCommand ?? `ssh ${user}@${host}`} label={t('SSH command')} />
          <p className="small muted">
            {t('Run it in a terminal (PowerShell on Windows). The key you registered is used; there is no password. The first time, answer “yes” to trust {host}; it is the same for every instance.', { host })}
          </p>
        </div>
        <ToolsGuide user={user} host={host} />
        <div className="stack-sm">
          <div className="label" style={{ fontWeight: 600 }}>{t('Port forwarding')}</div>
          <p className="small muted">{t('For other web apps you start yourself, forward their port and open http://localhost:<port>:')}</p>
          <CopyBox text={`ssh -L 8080:localhost:8080 ${user}@${host}`} label={t('Port forwarding command')} />
        </div>
        <details className="faq">
          <summary>{t('Trouble connecting?')}</summary>
          <div>
            <SshTroubleshooting host={host} />
          </div>
        </details>
      </div>
    </Card>
  );
}

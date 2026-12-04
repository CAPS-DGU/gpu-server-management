import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { BookOpen, ExternalLink, Play, Plug, Square } from 'lucide-react';
import {
  Alert,
  Card,
  ConfirmDialog,
  CopyBox,
  ErrorAlert,
  GpuMemoryUse,
  Loading,
  PageHeader,
  Summary,
  TierName,
  api,
  endReason,
  errorMessage,
  fmt,
  isActive,
  type InstanceDetail,
  type NotebookLink,
  useT,
  useToast,
  OsLogo,
} from '@caps/shared';
import { useConfig, useImageOffered, useInstance, useSshTarget, useStopInstance } from '../queries';
import { useStartAsking } from '../lab';
import { InstanceStatusBadge } from './Instances';
import { imageLabel } from './CreateInstance';
import { InstanceSettingsCard } from './InstanceSettings';

/** "Shared GPU", "1 GPU", "2 GPUs": how the instance holds its graphics cards. */
export function useGpuShare() {
  const t = useT();
  return (kind?: string, cards = 1) => (kind === 'WHOLE' ? (cards > 1 ? t('{n} GPUs', { n: cards }) : t('1 GPU')) : t('Shared GPU'));
}

/** Opens JupyterLab or TensorBoard in a new tab. The tab opens during the click so popup blockers allow it. */
/** Bytes of the saved system disk that a start copies into the instance, when it is large enough to be felt (0 otherwise). */
export function savedSystemToRestore(i: InstanceDetail): number {
  const system = i.settings?.system;
  const bytes = system && !system.resetRequested ? (system.savedBytes ?? 0) : 0;
  return bytes >= 100 * 1048576 ? bytes : 0;
}

export function useOpenNotebook(id?: number) {
  const toast = useToast();
  const [busy, setBusy] = useState<'lab' | 'tensorboard' | null>(null);
  const open = async (target: 'lab' | 'tensorboard') => {
    const tab = window.open('about:blank', '_blank');
    setBusy(target);
    try {
      const link = await api.post<NotebookLink>(`/api/v1/instances/${id}/notebook${target === 'tensorboard' ? '?target=tensorboard' : ''}`);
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
  return { open, busy };
}

// The instance page: a header with the state and the actions, then the facts as label/value pairs
// (the AWS instance summary). How to connect is its own page (Connect).
export function InstanceDetailPage() {
  const t = useT();
  const { id } = useParams();
  const navigate = useNavigate();
  const instance = useInstance(Number(id));
  const target = useSshTarget(instance.data?.settings?.sshKeyIds);
  const stop = useStopInstance();
  const start = useStartAsking();
  const offered = useImageOffered();
  const config = useConfig();
  const toast = useToast();
  const gpuShare = useGpuShare();
  const notebook = useOpenNotebook(Number(id));
  const [confirm, setConfirm] = useState(false);

  if (instance.isLoading) return <Loading />;
  if (instance.error || !instance.data)
    return (
      <>
        <PageHeader crumbs={[{ to: '/instances', label: t('Instances') }]} title={t('Instance')} />
        <ErrorAlert error={instance.error} />
      </>
    );
  const i = instance.data;
  const running = i.status === 'RUNNING';
  const starting = i.status === 'REQUESTED' || i.status === 'PROVISIONING';
  const canStop = running || starting;
  // what the user installed with sudo is saved when this run stops (the GPU server keeps the system disk)
  const keepsSystem = !!i.systemStart;
  const restoring = savedSystemToRestore(i);
  const notSaved = i.systemEnd === 'TOO_LARGE' || i.systemEnd === 'SYSTEM_FULL' || i.systemEnd === 'FAILED';
  const ended = !isActive(i.status);
  const notCharged = i.status === 'FAILED' || i.status === 'REJECTED' || i.endReason === 'RUNNER_TIMEOUT' || i.endReason === 'INIT_FAILED';
  const createLink = `/instances/new?tier=${i.tier?.id ?? ''}&name=${i.name ?? ''}`;

  const doStop = async () => {
    try {
      await stop.mutateAsync(i.id!);
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setConfirm(false);
    }
  };
  const doStart = async () => {
    const imageId = i.settings?.imageId ?? i.image?.id;
    if (!offered(imageId)) return navigate(`${createLink}&image=gone`);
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
        crumbs={[{ to: '/instances', label: t('Instances') }]}
        current={<span className="mono">{i.sshUsername}</span>}
        tab={i.sshUsername ?? t('Instance')}
        title={
          <span className="row" style={{ gap: 12 }}>
            <span className="mono">{i.sshUsername}</span>
            <InstanceStatusBadge status={i.status} />
          </span>
        }
        actions={
          <>
            {running && i.connection?.jupyterUrl && (
              <button type="button" className="btn" onClick={() => notebook.open('lab')} disabled={notebook.busy !== null}>
                <BookOpen size={15} aria-hidden="true" />
                {t('Open JupyterLab')}
                <ExternalLink size={13} aria-hidden="true" />
              </button>
            )}
            {running && (
              <Link to={`/instances/${i.id}/connect`} className="btn btn-primary">
                <Plug size={15} aria-hidden="true" />
                {t('Connect')}
              </Link>
            )}
            {canStop && (
              <button type="button" className="btn btn-danger-outline" onClick={() => setConfirm(true)}>
                <Square size={14} aria-hidden="true" />
                {t('Stop')}
              </button>
            )}
            {ended && (
              <>
                <button type="button" className="btn btn-primary" onClick={doStart} disabled={start.isPending}>
                  {start.isPending ? <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" /> : <Play size={14} aria-hidden="true" />}
                  {t('Start')}
                </button>
              </>
            )}
          </>
        }
      />

      <div className="stack">
        {i.serverResponding === false && (
          <Alert tone={i.lost ? 'danger' : 'warn'} title={i.lost ? t('Lost contact with the GPU server') : t('The GPU server is not responding')}>
            {i.lost
              ? t('No report since {when}. You are not charged, and files saved in your home are kept. To keep working now, create an instance with a different name.', { when: fmt.relative(i.serverLastSeenAt) })
              : t('No report since {when}. You are not charged meanwhile.', { when: fmt.relative(i.serverLastSeenAt) })}
          </Alert>
        )}
        {starting && (
          <Alert tone="info">
            {restoring
              ? t('Starting. The saved system disk ({size}) is restored first, so this takes longer than usual.', { size: fmt.gpuMem(restoring / 1048576) })
              : t('Starting. This usually takes 10–20 seconds.')}
          </Alert>
        )}
        {i.status === 'STOPPING' && keepsSystem && (
          <Alert tone="info" title={t('Saving the system disk')}>
            {t('What you installed with sudo is being saved. This takes longer when much was installed. You can start the instance again once it has stopped.')}
          </Alert>
        )}
        {running && i.systemStart === 'IMAGE_CHANGED' && (
          <Alert tone="info" title={t('The saved system disk was not used')}>
            {t('This instance started from its software image as it is. The saved system disk was made with another software image, or with an earlier version of this one. When this instance stops, its system disk replaces the saved one.')}
          </Alert>
        )}
        {ended && notSaved && (
          <Alert tone="warn" title={t('The system disk of this run was not saved')}>
            {i.systemEnd === 'TOO_LARGE'
              ? t('What was installed or changed outside the home was larger than the limit. The next start uses the system disk saved before this run.')
              : i.systemEnd === 'SYSTEM_FULL'
                ? t('The instance was stopped because the system disk went over the limit. The next start uses the system disk saved before this run.')
                : t('The GPU server could not save it. The next start uses the system disk saved before this run.')}{' '}
            {t('Files in your home (~) are kept.')}
          </Alert>
        )}
        {running && i.stopsAt && new Date(i.stopsAt).getTime() - Date.now() < 30 * 60_000 && (
          <Alert tone="warn" title={t('Stops automatically at {time}', { time: fmt.dateTime(i.stopsAt) })} />
        )}
        {ended && !i.settings && <Alert tone="info">{t('The home of this instance was deleted. If you start it again, it begins with an empty home.')}</Alert>}
        {ended && notCharged && (
          <Alert tone="warn" title={endReason(i.endReason) || t('The instance did not start')}>
            {t('Nothing was charged.')}
          </Alert>
        )}
        {ended && i.endReason === 'CREDIT_EXHAUSTED' && (
          <Alert tone="warn" title={t('Stopped because your credits ran out')}>
            {t('Files in your home (~) are kept. To start it again, ask an administrator for credits.')}
            {config.data?.supportContact && <div>{t('Contact: {contact}', { contact: config.data.supportContact })}</div>}
          </Alert>
        )}
        {running && i.payEndsAt && (
          <Alert tone="warn" title={t('Stops at {time}: the lab no longer pays for it', { time: fmt.dateTime(i.payEndsAt) })}>
            {t('You are no longer a member of {lab}, whose credits this run uses. Save your work; files in your home (~) are kept. After it stops you can start it on your own credits.', { lab: i.paidLab?.name ?? '' })}
          </Alert>
        )}
        {ended && i.endReason === 'LAB_CREDIT_EXHAUSTED' && (
          <Alert tone="warn" title={t('Stopped because the lab credits ran out')}>
            {t('Files in your home (~) are kept. The lab credits refill every Monday; until then you can start it on your own credits.')}
          </Alert>
        )}
        {ended && i.endReason === 'LAB_LIMIT_REACHED' && (
          <Alert tone="warn" title={t('Stopped because you reached your weekly limit of the lab credits')}>
            {t('Files in your home (~) are kept. The limit starts again every Monday; until then you can start it on your own credits. The head of your lab sets the limit.')}
          </Alert>
        )}
        {ended && i.endReason === 'LAB_REMOVED' && (
          <Alert tone="warn" title={t('Stopped because the lab no longer pays for it')}>
            {t('You are no longer a member of {lab}. Files in your home (~) are kept, and you can start it on your own credits.', { lab: i.paidLab?.name ?? '' })}
          </Alert>
        )}
        {ended && i.endReason === 'ADMIN_STOP' && i.endMessage && (
          <Alert tone="info" title={t('Message from the administrator')}>
            {i.endMessage}
          </Alert>
        )}

        <Card title={t('Instance summary')}>
          <Summary
            items={[
              ...(running
                ? [
                    {
                      label: t('SSH command'),
                      value: (
                        <>
                          <CopyBox text={target.command(i.sshUsername ?? '')} label={t('SSH command')} />
                          <p className="small muted" style={{ marginTop: 6 }}>
                            {t('Connecting for the first time? Set the permissions of the key file first.')} <Link to={`/instances/${i.id}/connect`}>{t('How to connect')}</Link>
                          </p>
                        </>
                      ),
                      wide: true,
                    },
                  ]
                : []),
              { label: t('Instance tier'), value: <TierName name={i.tier?.name} color={i.tier?.color} /> },
              { label: t('GPU'), value: gpuShare(i.tier?.kind, i.tier?.cardCount ?? 1) },
              {
                label: t('GPU memory'),
                value: running ? <GpuMemoryUse usage={i.gpuMemory} limitMib={i.usableMib} /> : fmt.gpuMem(i.usableMib),
              },
              { label: t('Software image'), value: i.image ? <><OsLogo name={i.image.osName ?? i.image.name} />{imageLabel(i.image)}</> : '—' },
              {
                label: t('Home'),
                value: (
                  <>
                    <Link to="/homes" className="mono">{i.sshUsername}</Link> · {fmt.gb(i.diskQuotaGb)}
                  </>
                ),
              },
              { label: t('Datasets'), value: <><span className="mono">/datasets</span> <span className="muted">({t('read-only')})</span></> },
              { label: t('Started'), value: fmt.dateTime(i.startedAt) },
              ...(i.endedAt ? [{ label: t('Stopped at'), value: fmt.dateTime(i.endedAt) }] : []),
              { label: t('Run time'), value: <span className="num">{i.startedAt ? fmt.duration(i.startedAt, i.endedAt) : '—'}</span> },
              ...(running && i.stopsAt ? [{ label: t('Automatic stop'), value: fmt.dateTime(i.stopsAt) }] : []),
              { label: t('Price'), value: fmt.creditsPerHour(i.creditPerHour) },
              ...(i.paidLab ? [{ label: t('Credits in use'), value: t('Lab credits ({lab})', { lab: i.paidLab.name ?? '' }) }] : []),
              {
                label: t('Credits used'),
                value: (
                  <span className="num">
                    {fmt.credits(i.accruedCredit)}
                    {(i.unbilledSeconds ?? 0) > 0 && <span className="small muted"> · {t('{time} not charged', { time: fmt.seconds(i.unbilledSeconds) })}</span>}
                  </span>
                ),
              },
              ...(ended && i.endReason && !notCharged ? [{ label: t('Stop reason'), value: endReason(i.endReason) }] : []),
            ]}
          />
        </Card>

        {i.settings && <InstanceSettingsCard instance={i} />}
      </div>

      {start.dialog}
      {confirm && (
        <ConfirmDialog title={t('Stop {name}?', { name: i.sshUsername })} confirmLabel={t('Stop')} danger busy={stop.isPending} onConfirm={doStop} onClose={() => setConfirm(false)}>
          <p>
            {keepsSystem
              ? t('Running programs end. Files in your home (~) and what you installed with sudo are kept.')
              : t('Running programs end, and files outside your home (~) are deleted.')}
          </p>
        </ConfirmDialog>
      )}
    </>
  );
}

export type { InstanceDetail };

import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Server } from 'lucide-react';
import { Badge, EmptyState, GpuMemoryUse, ErrorAlert, Field, Loading, Modal, PageHeader, Pagination, TierName, api, endReasonAdmin, fmt, instanceStatus, isActive, type AdminInstance, type InstanceStatus, useT } from '@caps/shared';
import { useAction } from '../action';
import { useInstances, useNodes } from '../queries';

const STATUSES: InstanceStatus[] = ['REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING', 'STOPPED', 'FAILED', 'REJECTED', 'LOST'];

export function InstancesPage() {
  const t = useT();
  // ?status= opens the list filtered (links from the overview)
  const [status, setStatus] = useState<string>(() => new URLSearchParams(window.location.search).get('status') ?? '');
  const [nodeId, setNodeId] = useState<string>('');
  const [page, setPage] = useState(0);
  const list = useInstances({ status: status || undefined, nodeId: nodeId ? Number(nodeId) : undefined, page });
  const nodes = useNodes();
  const silent = new Set((nodes.data ?? []).filter((n) => !n.online).map((n) => n.id));
  const [stopping, setStopping] = useState<AdminInstance | null>(null);
  const rows = list.data?.content ?? [];

  return (
    <>
      <PageHeader title={t('Instances')} description={t('All instances of all users, newest first. Stopping one here is the only forced action and needs a reason the user will see.')} />
      <section className="card">
        <div className="card-header">
          <div className="row">
            <select className="select" style={{ width: 180 }} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label={t('Status')}>
              <option value="">{t('All statuses')}</option>
              {STATUSES.map((s) => (
                <option key={s} value={s}>{instanceStatus(s).label}</option>
              ))}
            </select>
            <select className="select" style={{ width: 180 }} value={nodeId} onChange={(e) => { setNodeId(e.target.value); setPage(0); }} aria-label={t('Server')}>
              <option value="">{t('All servers')}</option>
              {(nodes.data ?? []).map((n) => (
                <option key={n.id} value={n.id}>{n.name}</option>
              ))}
            </select>
          </div>
          <span className="small muted">{fmt.plural(list.data?.totalElements ?? 0, '{n} instance', '{n} instances')}</span>
        </div>
        {list.isLoading ? (
          <Loading />
        ) : list.error ? (
          <div className="card-body"><ErrorAlert error={list.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Server size={24} />} title={t('No instances match')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Instance')}</th>
                  <th>{t('User')}</th>
                  <th>{t('Status')}</th>
                  <th>{t('Tier')}</th>
                  <th>{t('Placed on')}</th>
                  <th>{t('Started')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((i) => {
                  const s = instanceStatus(i.status);
                  return (
                    <tr key={i.id}>
                      <td className="mono" data-label={t('Instance')}>
                        {i.sshUsername}
                        <div className="small subtle">#{i.id}</div>
                      </td>
                      <td data-label={t('User')}>
                        {i.user?.studentNo ? <Link to={`/users?q=${encodeURIComponent(i.user.studentNo)}`}>{i.user.name}</Link> : i.user?.name}
                        <div className="small muted">{i.user?.studentNo}</div>
                      </td>
                      <td data-label={t('Status')}>
                        <Badge tone={s.tone} pulse={s.busy}>{s.label}</Badge>
                        {isActive(i.status) && i.node && silent.has(i.node.id) && (
                          <div className="small" style={{ color: i.lost ? 'var(--danger)' : 'var(--warn)', fontWeight: 600 }} title={t('The GPU server has stopped reporting. The instance may not be reachable. It is not charged meanwhile; after 10 minutes it no longer counts toward the user’s instance limit.')}>
                            {i.lost ? t('Lost contact · not charged') : t('Server not responding · not charged')}
                          </div>
                        )}
                        {i.endReason && <div className="small muted" title={i.endMessage ?? undefined}>{endReasonAdmin(i.endReason)}</div>}
                        {i.endMessage && <div className="small subtle" style={{ maxWidth: 260, overflowWrap: 'anywhere' }}>{i.endMessage}</div>}
                      </td>
                      <td data-label={t('Tier')}><TierName name={i.tier?.name} color={i.tier?.color} /></td>
                      <td data-label={t('Placed on')}>
                        {i.node ? <Link to={`/servers/${i.node.id}`}>{i.node.name}</Link> : <span className="subtle">—</span>}
                        {i.gpu && <span className="muted small"> · GPU {i.gpu.deviceIndex}{(i.gpu.cardCount ?? 1) > 1 ? ` ${t('+{n} more', { n: (i.gpu.cardCount ?? 1) - 1 })}` : ''}</span>}
                        {i.status === 'RUNNING' && i.gpuMemory ? (
                          <div style={{ marginTop: 4 }} title={t('In use against the enforced limit (tier memory + this GPU’s loss). Measured every few seconds; short spikes can be missed.')}>
                            <GpuMemoryUse usage={i.gpuMemory} limitMib={i.vramLimitMib} compact />
                          </div>
                        ) : (
                          i.vramLimitMib && <div className="small muted">{t('limit {mem}', { mem: fmt.mib(i.vramLimitMib) })}</div>
                        )}
                      </td>
                      <td data-label={t('Started')} title={fmt.dateTime(i.startedAt)}>
                        {i.startedAt ? fmt.relative(i.startedAt) : '—'}
                        {i.startedAt && <div className="small muted">{t('ran {d}', { d: fmt.duration(i.startedAt, i.endedAt) })}</div>}
                      </td>
                      <td className="actions">
                        {['REQUESTED', 'PROVISIONING', 'RUNNING'].includes(i.status ?? '') && (
                          <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setStopping(i)}>{t('Stop')}</button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            <Pagination page={page} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
          </div>
        )}
      </section>
      {stopping && <ForceStopDialog instance={stopping} onClose={() => setStopping(null)} />}
    </>
  );
}

function ForceStopDialog({ instance, onClose }: { instance: AdminInstance; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const [reason, setReason] = useState('');
  const save = async () => {
    const ok = await run(() => api.post(`/api/v1/admin/instances/${instance.id}/force-stop`, { reason: reason.trim() }), t('Stopping {name}. The user is notified.', { name: instance.sshUsername }), ['instances', 'nodes', 'gpus']);
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t('Stop {name}?', { name: instance.sshUsername })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-danger" onClick={save} disabled={busy || !reason.trim()}>{t('Stop instance')}</button>
        </>
      }
    >
      <div className="stack">
        <p>{t('The user’s programs end now. Their home is kept.')}</p>
        <Field label={t('Reason (shown to the user)')} htmlFor="fs-reason">
          <textarea id="fs-reason" className="textarea" style={{ fontFamily: 'inherit', fontSize: 14 }} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
        </Field>
      </div>
    </Modal>
  );
}

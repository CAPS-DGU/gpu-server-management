// Notices for users: incidents (until resolved), maintenance (shown a week ahead, until it ends) and information.
// They appear as banners on every page of the user console, on its sign-in page and its Service status page.
// Templates fill the usual wording so a notice can go out in a minute when a server drops off at night.
import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Megaphone, Pencil, Plus, Trash2 } from 'lucide-react';
import {
  Badge,
  ConfirmDialog,
  EmptyState,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  PageHeader,
  api,
  fmt,
  noticeTone,
  useNoticeHeading,
  useI18n,
  useServiceStatus,
  useT,
  type Notice,
  type NoticeKind,
} from '@caps/shared';
import { useAction } from '../action';
import { useIncidentText } from '../incidents';
import { useIncidents, useNotices } from '../queries';

/** datetime-local works in the browser's time zone; the API in UTC instants. */
function toInput(iso?: string | null) {
  if (!iso) return '';
  const d = new Date(iso);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}
const fromInput = (s: string) => (s ? new Date(s).toISOString() : null);

type Form = {
  id?: number;
  kind: NoticeKind;
  title: string;
  body: string;
  titleEn: string;
  bodyEn: string;
  startsAt: string;
  endsAt: string;
  /** Posting a finished outage from the overview: mark the notice resolved right after posting it */
  resolveAfter?: boolean;
};

export function NoticesPage() {
  const t = useT();
  const { locale } = useI18n();
  const notices = useNotices();
  const status = useServiceStatus();
  const heading = useNoticeHeading();
  const { run, busy } = useAction();
  const [params, setParams] = useSearchParams();
  const [form, setForm] = useState<Form | null>(null);
  const [deleting, setDeleting] = useState<Notice | null>(null);

  // Templates in the admin's language, with the English text alongside (the English is the source of the translation)
  const english = (s: string) => (locale === 'en' ? '' : s);
  const templates: Record<NoticeKind, Pick<Form, 'title' | 'body' | 'titleEn' | 'bodyEn'>> = {
    INCIDENT: {
      title: t('GPU servers are not responding'),
      body: t('Instances on the affected servers cannot be reached and new ones may not start. Files in your home are kept. We are checking the lab’s network and power and will update this notice.'),
      titleEn: english('GPU servers are not responding'),
      bodyEn: english('Instances on the affected servers cannot be reached and new ones may not start. Files in your home are kept. We are checking the lab’s network and power and will update this notice.'),
    },
    MAINTENANCE: {
      title: t('Scheduled maintenance of the GPU servers'),
      body: t('New instances cannot start during the maintenance and running instances will be stopped. Files in your home are kept. Save your work before it starts.'),
      titleEn: english('Scheduled maintenance of the GPU servers'),
      bodyEn: english('New instances cannot start during the maintenance and running instances will be stopped. Files in your home are kept. Save your work before it starts.'),
    },
    INFO: { title: '', body: '', titleEn: '', bodyEn: '' },
  };
  const blank = (kind: NoticeKind): Form => {
    const now = new Date();
    // An incident started when the servers went silent, if they did
    const silentSince = kind === 'INCIDENT' ? status.data?.servers?.offlineSince : null;
    const later = new Date(now.getTime() + 2 * 3600_000);
    return { kind, ...templates[kind], startsAt: toInput(silentSince ?? now.toISOString()), endsAt: kind === 'MAINTENANCE' ? toInput(later.toISOString()) : '' };
  };

  // ?new=incident opens the form (link from the overview when a server stops reporting);
  // &from=server-12 fills it from that outage's record (times, server, what users should know)
  const from = params.get('from');
  const incidents = useIncidents(false);
  const incidentText = useIncidentText();
  useEffect(() => {
    const k = params.get('new')?.toUpperCase();
    if (!(k === 'INCIDENT' || k === 'MAINTENANCE' || k === 'INFO') || status.isLoading || (from && incidents.isLoading)) return;
    // from: one outage id, or several that started together (server-3,server-4)
    const ids = new Set((from ?? '').split(',').filter(Boolean));
    const group = (incidents.data ?? []).filter((i) => ids.has(i.id ?? ''));
    if (k === 'INCIDENT' && group.length > 0) {
      const { start, end, ongoing } = incidentText.span(group);
      const name = incidentText.names(group);
      const title = ongoing ? t('{name} is not responding', { name }) : t('{name} was unreachable', { name });
      const body = ongoing
        ? t('Since {start} instances on {name} cannot be reached and new ones may not start there. You are not charged while it is down. Files in your home are kept. We will update this notice.', { start: fmt.dateTime(start), name })
        : t('From {start} to {end} instances on {name} could not be reached. You were not charged for this time. Files in your home are kept.', { start: fmt.dateTime(start), end: fmt.dateTime(end), name });
      setForm({ kind: 'INCIDENT', title, body, titleEn: '', bodyEn: '', startsAt: toInput(start), endsAt: '', resolveAfter: !ongoing });
    } else {
      setForm(blank(k));
    }
    setParams({}, { replace: true });
  }, [status.isLoading, incidents.isLoading]); // eslint-disable-line react-hooks/exhaustive-deps

  const kindLabel: Record<NoticeKind, string> = { INCIDENT: t('Incident'), MAINTENANCE: t('Maintenance'), INFO: t('Information') };
  const error = form
    ? !form.title.trim()
      ? t('Enter a title.')
      : form.kind === 'MAINTENANCE' && !form.endsAt
        ? t('Maintenance needs an end time.')
        : form.endsAt && form.startsAt && form.endsAt <= form.startsAt
          ? t('The end must be after the start.')
          : null
    : null;

  const save = async () => {
    if (!form || error) return;
    const body = {
      kind: form.kind,
      title: form.title.trim(),
      body: form.body.trim() || null,
      titleEn: form.titleEn.trim() || null,
      bodyEn: form.bodyEn.trim() || null,
      startsAt: fromInput(form.startsAt),
      endsAt: fromInput(form.endsAt),
    };
    const ok = form.id
      ? await run(() => api.patch(`/api/v1/admin/notices/${form.id}`, body), t('Notice updated.'), ['notices', 'service-status'])
      : form.resolveAfter
        ? await run(
            async () => {
              const created = await api.post<Notice>('/api/v1/admin/notices', body);
              await api.post(`/api/v1/admin/notices/${created.id}/resolve?resolved=true`);
              return created;
            },
            t('Notice posted as resolved. Users see it for 12 hours and on the status page.'),
            ['notices', 'service-status'],
          )
        : await run(() => api.post('/api/v1/admin/notices', body), t('Notice posted. Users see it now.'), ['notices', 'service-status']);
    if (ok !== undefined) setForm(null);
  };

  const rows = notices.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Notices')}
        description={t('Tell users about problems, maintenance and news. Notices appear on every page of the user console and on its sign-in page.')}
        actions={
          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
            <button type="button" className="btn btn-danger-outline" onClick={() => setForm(blank('INCIDENT'))}>
              <Megaphone size={16} aria-hidden="true" /> {t('Report a problem')}
            </button>
            <button type="button" className="btn btn-primary" onClick={() => setForm(blank('MAINTENANCE'))}>
              <Plus size={16} aria-hidden="true" /> {t('New notice')}
            </button>
          </div>
        }
      />
      {notices.isLoading ? (
        <Loading />
      ) : notices.error ? (
        <ErrorAlert error={notices.error} />
      ) : rows.length === 0 ? (
        <section className="card">
          <EmptyState icon={<Megaphone size={24} />} title={t('No notices yet')}>
            {t('When a GPU server stops responding, users already see an automatic warning. Post a notice to tell them what is being done and when it should be fixed.')}
          </EmptyState>
        </section>
      ) : (
        <section className="card">
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Notice')}</th>
                  <th>{t('When')}</th>
                  <th>{t('Shown to users')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((n) => (
                  <tr key={n.id}>
                    <td data-label={t('Notice')} style={{ maxWidth: 460 }}>
                      <Badge tone={noticeTone(n)}>{kindLabel[n.kind ?? 'INFO']}</Badge>
                      <div style={{ fontWeight: 600, marginTop: 4 }}>{n.title}</div>
                      {n.titleEn && <div className="small muted" lang="en">EN · {n.titleEn}</div>}
                      {n.body && <div className="small muted" style={{ whiteSpace: 'pre-line' }}>{n.body}</div>}
                      <div className="small subtle">{t('by {name}, updated {time}', { name: n.createdBy ?? '—', time: fmt.relative(n.updatedAt) })}</div>
                    </td>
                    <td data-label={t('When')} className="small">{heading(n)}</td>
                    <td data-label={t('Shown to users')}>
                      {n.visible ? <Badge tone="ok">{t('Shown')}</Badge> : <Badge tone="neutral">{n.stage === 'SCHEDULED' ? t('Later') : t('Not shown')}</Badge>}
                    </td>
                    <td className="actions">
                      <div style={{ display: 'flex', gap: 6, justifyContent: 'flex-end', flexWrap: 'wrap' }}>
                        {n.kind === 'INCIDENT' && (
                          <button
                            type="button"
                            className="btn btn-sm"
                            disabled={busy}
                            onClick={() =>
                              run(
                                () => api.post(`/api/v1/admin/notices/${n.id}/resolve?resolved=${n.stage !== 'RESOLVED'}`),
                                n.stage === 'RESOLVED' ? t('Marked as ongoing again.') : t('Marked as resolved. Users see “Resolved” for 12 hours.'),
                                ['notices', 'service-status'],
                              )
                            }
                          >
                            {n.stage === 'RESOLVED' ? t('Reopen') : t('Mark resolved')}
                          </button>
                        )}
                        <button
                          type="button"
                          className="btn btn-sm btn-icon"
                          aria-label={t('Edit')}
                          onClick={() => setForm({ id: n.id, kind: n.kind ?? 'INFO', title: n.title ?? '', body: n.body ?? '', titleEn: n.titleEn ?? '', bodyEn: n.bodyEn ?? '', startsAt: toInput(n.startsAt), endsAt: toInput(n.endsAt) })}
                        >
                          <Pencil size={14} aria-hidden="true" />
                        </button>
                        <button type="button" className="btn btn-sm btn-icon" aria-label={t('Delete')} onClick={() => setDeleting(n)}>
                          <Trash2 size={14} aria-hidden="true" />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {form && (
        <Modal
          title={form.id ? t('Edit notice') : t('New notice')}
          onClose={() => setForm(null)}
          wide
          footer={
            <>
              <button type="button" className="btn" onClick={() => setForm(null)}>{t('Cancel')}</button>
              <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !!error}>
                {form.id ? t('Save') : t('Post')}
              </button>
            </>
          }
        >
          <div className="stack">
            {!form.id && (
              <Field label={t('Kind')} htmlFor="nt-kind" help={t('Incident: shown until you mark it resolved. Maintenance: shown from a week before until it ends. Information: shown until its end time, or until you delete it.')}>
                <select
                  id="nt-kind"
                  className="select"
                  value={form.kind}
                  onChange={(e) => {
                    const k = e.target.value as NoticeKind;
                    const untouched = form.title === templates[form.kind].title && form.body === templates[form.kind].body;
                    setForm(untouched ? { ...blank(k), startsAt: form.startsAt } : { ...form, kind: k });
                  }}
                >
                  {(['INCIDENT', 'MAINTENANCE', 'INFO'] as NoticeKind[]).map((k) => (
                    <option key={k} value={k}>{kindLabel[k]}</option>
                  ))}
                </select>
              </Field>
            )}
            <Field label={t('Title')} htmlFor="nt-title">
              <input id="nt-title" className="input" maxLength={120} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} />
            </Field>
            <Field label={t('Details (optional)')} htmlFor="nt-body" help={t('Say what users can and cannot do, whether their files are safe, and when you will update the notice.')}>
              <textarea id="nt-body" className="input" rows={5} maxLength={2000} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} />
            </Field>
            <details className="notice-en" open={!!(form.titleEn || form.bodyEn)}>
              <summary>{t('English version (optional)')}</summary>
              <p className="small muted">{t('Shown to people who use the console in English. Leave empty to show the text above to everyone.')}</p>
              <div className="stack">
                <Field label={t('Title in English')} htmlFor="nt-title-en">
                  <input id="nt-title-en" className="input" lang="en" maxLength={120} value={form.titleEn} onChange={(e) => setForm({ ...form, titleEn: e.target.value })} />
                </Field>
                <Field label={t('Details in English')} htmlFor="nt-body-en">
                  <textarea id="nt-body-en" className="input" lang="en" rows={4} maxLength={2000} value={form.bodyEn} onChange={(e) => setForm({ ...form, bodyEn: e.target.value })} />
                </Field>
              </div>
            </details>
            <div className="grid-2">
              <Field label={t('Starts')} htmlFor="nt-start">
                <input id="nt-start" type="datetime-local" className="input" value={form.startsAt} onChange={(e) => setForm({ ...form, startsAt: e.target.value })} />
              </Field>
              <Field label={form.kind === 'MAINTENANCE' ? t('Ends') : t('Ends (optional)')} htmlFor="nt-end">
                <input id="nt-end" type="datetime-local" className="input" value={form.endsAt} onChange={(e) => setForm({ ...form, endsAt: e.target.value })} />
              </Field>
            </div>
            {error && <p className="small" style={{ color: 'var(--danger)', margin: 0 }}>{error}</p>}
            <p className="small muted" style={{ margin: 0 }}>{t('Times are in your browser’s time zone.')}</p>
          </div>
        </Modal>
      )}

      {deleting && (
        <ConfirmDialog
          title={t('Delete this notice?')}
          confirmLabel={t('Delete')}
          danger
          busy={busy}
          onClose={() => setDeleting(null)}
          onConfirm={async () => {
            await run(() => api.del(`/api/v1/admin/notices/${deleting.id}`), t('Notice deleted.'), ['notices', 'service-status']);
            setDeleting(null);
          }}
        >
          {t('Users stop seeing “{title}”. To keep a record of a fixed problem, mark it resolved instead.', { title: deleting.title ?? '' })}
        </ConfirmDialog>
      )}
    </>
  );
}

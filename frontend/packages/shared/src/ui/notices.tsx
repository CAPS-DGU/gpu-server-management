// Service status and notices for users: operator-written notices (incident, maintenance, info) and an automatic
// banner when GPU servers stop reporting. Shown above every console page and on the sign-in page.
// Following the status-page convention: incidents and ongoing maintenance stay until they end; information,
// scheduled maintenance and resolved incidents can be dismissed (remembered in this browser).
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { X } from 'lucide-react';
import { api } from '../api/client';
import type { Notice, ServiceStatus } from '../api/types';
import * as fmt from '../format';
import { useI18n, useT } from '../i18n';
import { Alert } from './core';

export function useServiceStatus() {
  return useQuery({
    queryKey: ['service-status'],
    queryFn: () => api.get<ServiceStatus>('/api/v1/status'),
    refetchInterval: 60_000,
    staleTime: 30_000,
  });
}

const DISMISSED = 'caps.notices.dismissed';

function readDismissed(): string[] {
  try {
    return JSON.parse(localStorage.getItem(DISMISSED) ?? '[]');
  } catch {
    return [];
  }
}

/** The notice's text in the viewer's language: English when the UI is English and an English version exists. */
export function useNoticeText() {
  const { locale } = useI18n();
  return (n: Notice) => ({
    title: locale === 'en' && n.titleEn ? n.titleEn : n.title,
    // English body when there is one; an English title without a body still shows the default body
    body: locale === 'en' && n.bodyEn ? n.bodyEn : n.body,
  });
}

/** A notice is dismissed per version: an edited notice shows again. */
const versionOf = (n: Notice) => `${n.id}@${n.updatedAt}`;
const dismissible = (n: Notice) => n.kind === 'INFO' || n.stage === 'SCHEDULED' || n.stage === 'RESOLVED';

export function noticeTone(n: Notice): 'danger' | 'warn' | 'info' | 'ok' {
  if (n.stage === 'RESOLVED') return 'ok';
  if (n.kind === 'INCIDENT') return 'danger';
  if (n.kind === 'MAINTENANCE') return n.stage === 'SCHEDULED' ? 'info' : 'warn';
  return 'info';
}

/** "Service problem · since 00:10", "Maintenance · Tue 12/2 13:00 – 15:00", "Resolved · 02:40" */
export function useNoticeHeading() {
  const t = useT();
  return (n: Notice) => {
    const range = n.endsAt ? t('{start} – {end}', { start: fmt.dateTime(n.startsAt), end: fmt.dateTime(n.endsAt) }) : '';
    switch (n.kind) {
      case 'INCIDENT':
        return n.stage === 'RESOLVED'
          ? t('Resolved · {time}', { time: fmt.dateTime(n.resolvedAt) })
          : t('Service problem · since {time}', { time: fmt.dateTime(n.startsAt) });
      case 'MAINTENANCE':
        return n.stage === 'SCHEDULED' ? t('Scheduled maintenance · {range}', { range }) : t('Maintenance in progress · until {time}', { time: fmt.dateTime(n.endsAt) });
      default:
        return n.endsAt ? t('Notice · until {time}', { time: fmt.dateTime(n.endsAt) }) : t('Notice');
    }
  };
}

/** Long notices show two lines with "Show more" so they do not push every page down (full text on Service status). */
function NoticeBody({ text }: { text?: string | null }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  if (!text) return null;
  const long = text.length > 120 || text.includes('\n');
  return (
    <>
      <div className={long && !open ? 'notice-body clamped' : 'notice-body'}>{text}</div>
      {long && (
        <button type="button" className="link-button small" aria-expanded={open} onClick={() => setOpen(!open)}>
          {open ? t('Show less') : t('Show more')}
        </button>
      )}
    </>
  );
}

/** The automatic server banner: only when no operator has posted an ongoing incident yet. */
function ServerBanner({ status }: { status: ServiceStatus }) {
  const t = useT();
  const s = status.servers;
  if (!s || !s.total || (s.online ?? 0) >= s.total) return null;
  if ((status.notices ?? []).some((n) => n.kind === 'INCIDENT' && n.stage === 'ONGOING')) return null;
  const since = s.offlineSince ? fmt.dateTime(s.offlineSince) : null;
  if (!s.online) {
    return (
      <Alert tone="danger" title={t('No GPU server is responding')}>
        {since ? t('Since {time}.', { time: since }) + ' ' : ''}
        {t('Running instances cannot be reached and new ones cannot start. Files in your home are kept. This is not caused by your account or settings.')}
      </Alert>
    );
  }
  return (
    <Alert tone="warn" title={t('{down} of {total} GPU servers are not responding', { down: s.total - s.online, total: s.total })}>
      {since ? t('Since {time}.', { time: since }) + ' ' : ''}
      {t('Instances on those servers may be unreachable. Files in your home are kept.')}
    </Alert>
  );
}

export function NoticeBanners({ status, showServers = true }: { status?: ServiceStatus; showServers?: boolean }) {
  const t = useT();
  const heading = useNoticeHeading();
  const text = useNoticeText();
  const [dismissed, setDismissed] = useState<string[]>(readDismissed);
  if (!status) return null;
  const notices = (status.notices ?? []).filter((n) => !(dismissible(n) && dismissed.includes(versionOf(n))));
  const dismiss = (n: Notice) => {
    const next = [...dismissed.filter((v) => !v.startsWith(`${n.id}@`)), versionOf(n)].slice(-50);
    setDismissed(next);
    try {
      localStorage.setItem(DISMISSED, JSON.stringify(next));
    } catch {
      // storage blocked: dismissed for this page only
    }
  };
  const server = showServers ? <ServerBanner status={status} /> : null;
  if (!notices.length && !server) return null;
  return (
    <div className="notices" aria-label={t('Service notices')}>
      {server}
      {notices.map((n) => (
        <Alert
          key={n.id}
          tone={noticeTone(n)}
          title={
            <>
              <span className="notice-kind">{heading(n)}</span>
              <span>{text(n).title}</span>
            </>
          }
          action={
            dismissible(n) ? (
              <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Dismiss')} onClick={() => dismiss(n)}>
                <X size={15} aria-hidden="true" />
              </button>
            ) : undefined
          }
        >
          <NoticeBody text={text(n).body} />
        </Alert>
      ))}
    </div>
  );
}

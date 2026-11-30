// Server outages and backend restarts for administrators. Every gap is shown, short ones too: for users each one is
// "the instance that worked suddenly did not" (정상원, 2026-11-30). Each item says what happened, from when to when, the
// likely cause, which instances and users were on the server, whether they survived and whether charging paused.
// Servers that stopped at the same moment are one item: that is one event (usually the lab network), not several.
import { Link } from 'react-router-dom';
import { Alert, api, fmt, useT, type Incident } from '@caps/shared';
import { useAction } from './action';
import { useIncidents } from './queries';

/** Incidents of servers that stopped at the same moment (the backend reports them as alsoSilent), as groups */
export function groupIncidents(list: Incident[]): Incident[][] {
  const groups: Incident[][] = [];
  for (const i of list) {
    const group =
      i.kind === 'SERVER'
        ? groups.find((g) => g[0].kind === 'SERVER' && g.some((o) => (o.alsoSilent ?? []).includes(i.node?.name ?? '') && (i.alsoSilent ?? []).includes(o.node?.name ?? '')))
        : undefined;
    if (group) group.push(i);
    else groups.push([i]);
  }
  return groups;
}

/** The words for a group of incidents, shared by the overview panel and the notice prefill. */
export function useIncidentText() {
  const t = useT();
  const names = (g: Incident[]) => g.map((i) => i.node?.name ?? '').join(', ');
  const span = (g: Incident[]) => {
    const start = g.map((i) => i.startedAt ?? '').sort()[0];
    const ongoing = g.some((i) => !i.endedAt);
    const end = ongoing ? null : g.map((i) => i.endedAt ?? '').sort().reverse()[0];
    const seconds = Math.max(...g.map((i) => i.durationSeconds ?? 0));
    return { start, end, ongoing, seconds };
  };
  const title = (g: Incident[]) => {
    const { start, end, ongoing, seconds } = span(g);
    const range = ongoing ? t('since {time}', { time: fmt.dateTime(start) }) : fmt.dateTimeRange(start, end);
    const length = fmt.seconds(seconds);
    if (g[0].kind === 'BACKEND') return t('The backend was down · {range} ({length})', { range, length });
    return ongoing
      ? t('{name} is not reporting · {range} ({length})', { name: names(g), range, length })
      : t('{name} stopped reporting · {range} ({length})', { name: names(g), range, length });
  };
  const causeOf = (i: Incident) => {
    if (i.kind === 'BACKEND')
      return i.cleanShutdown
        ? t('Restart (deploy or by hand). The website and sign-in were unavailable; SSH sessions and running instances continued.')
        : t('The backend stopped unexpectedly (crash or the AWS server restarted). The website and sign-in were unavailable; SSH sessions and running instances continued.');
    switch (i.cause) {
      case 'NETWORK':
        return t('Likely cause: the network. The server and the runner kept running; only the connection was lost.');
      case 'RUNNER_RESTART':
        return t('Likely cause: the runner program restarted (an upgrade or a crash).');
      case 'REBOOT':
        return t('Likely cause: the server restarted (it was switched off, lost power or was rebooted).');
      case 'BACKEND_RESTART':
        return t('Likely cause: the backend was restarting. The server itself was fine.');
      case 'UNKNOWN':
        return t('Cause unknown: this runner does not report its start time yet.');
      default:
        return t('Still going. The cause is known when the server reports again.');
    }
  };
  const causes = (g: Incident[]) => {
    const distinct = [...new Set(g.map(causeOf))];
    return distinct.length === 1 ? distinct : g.map((i) => `${i.node?.name}: ${causeOf(i)}`);
  };
  const together = (g: Incident[]) => {
    if (g.length > 1) return t('They stopped at the same moment, so a shared connection (the lab network) is likely.');
    const others = g[0].alsoSilent ?? [];
    return others.length > 0
      ? t('{names} stopped at the same moment, so a shared connection (the lab network) is likely.', { names: others.join(', ') })
      : null;
  };
  const instances = (g: Incident[]) => {
    if (g[0].kind !== 'SERVER') return null;
    const list = g.flatMap((i) => i.instances ?? []);
    if (list.length === 0) return t('No instance was running on it.');
    const shown = list.slice(0, 5).map((x) => {
      const who = [x.user?.studentNo, x.user?.name].filter(Boolean).join(' ');
      const fate = x.survived === true ? t('kept running') : x.survived === false ? t('ended') : t('waiting');
      return t('{instance} ({user}): {fate}', { instance: x.sshUsername ?? `#${x.id}`, user: who, fate });
    });
    const more = list.length > 5 ? ' ' + t('and {n} more', { n: list.length - 5 }) : '';
    return fmt.plural(list.length, '{n} instance was on it:', '{n} instances were on it:') + ' ' + shown.join(', ') + more;
  };
  const charging = (g: Incident[]) => {
    if (g[0].kind !== 'SERVER' || g.every((i) => (i.instances ?? []).length === 0)) return null;
    if (g.some((i) => !i.endedAt)) return t('Charging is paused until the server reports again.');
    return g.some((i) => i.chargingPaused) ? t('These instances were not charged for this time.') : t('Charging continued: the server stayed usable.');
  };
  return { title, names, span, causes, together, instances, charging };
}

/** The overview's top panel: unacknowledged and ongoing incidents, newest first. */
export function IncidentPanel() {
  const t = useT();
  const incidents = useIncidents(true);
  const text = useIncidentText();
  const { run, busy } = useAction();
  const groups = groupIncidents(incidents.data ?? []);
  if (groups.length === 0) return null;
  const acknowledge = (g: Incident[]) =>
    run(() => Promise.all(g.map((i) => api.post(`/api/v1/admin/incidents/${i.id}/acknowledge`))), t('Marked as seen.'), ['incidents']);
  return (
    <section className="stack-sm" aria-label={t('Outages to review')}>
      {groups.map((g) => {
        const lines = [...text.causes(g), text.together(g), text.instances(g), text.charging(g)].filter(Boolean) as string[];
        const ongoing = g.some((i) => !i.endedAt);
        const tone = ongoing ? 'danger' : g[0].kind === 'BACKEND' || g.every((i) => i.cause === 'BACKEND_RESTART') ? 'info' : 'warn';
        return (
          <Alert
            key={g.map((i) => i.id).join(',')}
            tone={tone}
            title={text.title(g)}
            action={
              <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
                {g[0].kind === 'SERVER' && (
                  <Link className="btn btn-sm" to={`/notices?new=incident&from=${g.map((i) => i.id).join(',')}`}>
                    {t('Post as notice')}
                  </Link>
                )}
                <button type="button" className="btn btn-sm btn-ghost" disabled={busy} onClick={() => acknowledge(g)}>
                  {t('Mark as seen')}
                </button>
              </div>
            }
          >
            <ul className="incident-lines">
              {lines.map((l) => (
                <li key={l}>{l}</li>
              ))}
            </ul>
            {ongoing && <div className="small muted">{t('It stays here until the server reports again, even after you mark it as seen.')}</div>}
          </Alert>
        );
      })}
    </section>
  );
}

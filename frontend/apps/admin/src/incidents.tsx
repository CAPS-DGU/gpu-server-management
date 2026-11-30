// Server outages and backend restarts for administrators. Every gap is shown, short ones too: for users each one is
// "the instance that worked suddenly did not" (정상원, 2026-11-30). Each item says what happened, from when to when, the
// likely cause, which instances and users were on the server, whether they survived and whether charging paused.
import { Link } from 'react-router-dom';
import { Alert, api, fmt, useT, type Incident } from '@caps/shared';
import { useAction } from './action';
import { useIncidents } from './queries';

/** The words for one incident, shared by the overview panel and the notice prefill. */
export function useIncidentText() {
  const t = useT();
  const title = (i: Incident) => {
    const range = i.endedAt
      ? t('{start} – {end}', { start: fmt.dateTime(i.startedAt), end: fmt.dateTime(i.endedAt) })
      : t('since {time}', { time: fmt.dateTime(i.startedAt) });
    const length = fmt.seconds(i.durationSeconds);
    if (i.kind === 'BACKEND') return t('The backend was down · {range} ({length})', { range, length });
    const name = i.node?.name ?? '';
    return i.endedAt
      ? t('{name} stopped reporting · {range} ({length})', { name, range, length })
      : t('{name} is not reporting · {range} ({length})', { name, range, length });
  };
  const cause = (i: Incident) => {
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
  const together = (i: Incident) =>
    (i.alsoSilent ?? []).length > 0
      ? t('{names} stopped at the same moment, so a shared connection (the lab network) is likely.', { names: (i.alsoSilent ?? []).join(', ') })
      : null;
  const instances = (i: Incident) => {
    const list = i.instances ?? [];
    if (list.length === 0) return i.kind === 'SERVER' ? t('No instance was running on it.') : null;
    const shown = list.slice(0, 5).map((x) => {
      const who = [x.user?.studentNo, x.user?.name].filter(Boolean).join(' ');
      const fate = x.survived === true ? t('kept running') : x.survived === false ? t('ended') : t('waiting');
      return t('{instance} ({user}): {fate}', { instance: x.sshUsername ?? `#${x.id}`, user: who, fate });
    });
    const more = list.length > 5 ? ' ' + t('and {n} more', { n: list.length - 5 }) : '';
    return fmt.plural(list.length, '{n} instance was on it:', '{n} instances were on it:') + ' ' + shown.join(', ') + more;
  };
  const charging = (i: Incident) => {
    if (i.kind === 'BACKEND') return null;
    if (!i.endedAt) return t('Charging is paused until the server reports again.');
    return i.chargingPaused ? t('These instances were not charged for this time.') : t('Charging continued: the server stayed usable.');
  };
  return { title, cause, together, instances, charging };
}

/** The overview's top panel: unacknowledged and ongoing incidents, newest first. */
export function IncidentPanel() {
  const t = useT();
  const incidents = useIncidents(true);
  const text = useIncidentText();
  const { run, busy } = useAction();
  const list = incidents.data ?? [];
  if (list.length === 0) return null;
  return (
    <section className="stack-sm" aria-label={t('Outages to review')}>
      {list.map((i) => {
        const lines = [text.cause(i), text.together(i), text.instances(i), text.charging(i)].filter(Boolean) as string[];
        const tone = !i.endedAt ? 'danger' : i.kind === 'BACKEND' || i.cause === 'BACKEND_RESTART' ? 'info' : 'warn';
        return (
          <Alert
            key={i.id}
            tone={tone}
            title={text.title(i)}
            action={
              <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
                {i.kind === 'SERVER' && (
                  <Link className="btn btn-sm" to={`/notices?new=incident&from=${i.id}`}>
                    {t('Post as notice')}
                  </Link>
                )}
                <button
                  type="button"
                  className="btn btn-sm btn-ghost"
                  disabled={busy}
                  onClick={() => run(() => api.post(`/api/v1/admin/incidents/${i.id}/acknowledge`), t('Marked as seen.'), ['incidents'])}
                >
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
            {!i.endedAt && <div className="small muted">{t('It stays here until the server reports again, even after you mark it as seen.')}</div>}
          </Alert>
        );
      })}
    </section>
  );
}

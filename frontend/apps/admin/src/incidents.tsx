// Server outages and backend restarts for administrators. Every gap is shown, short ones too: for users each one is
// "the instance that worked suddenly did not" (정상원, 2026-11-30). Each item says what happened, from when to when, the
// likely cause, which instances and users were on the server, whether they survived and whether charging paused.
// Servers that stopped at the same moment are one item: that is one event (usually the lab network), not several.
import { Link } from "react-router-dom";
import { Alert, api, fmt, useT, type Incident } from "@caps/shared";
import { useAction } from "./action";
import { useIncidents } from "./queries";

/** Two incidents began at the same moment when their starts are this close. */
const SAME_MOMENT_MS = 120_000;
const startOf = (i: Incident) => Date.parse(i.startedAt ?? "");
const sameMoment = (a: Incident, b: Incident) =>
  Math.abs(startOf(a) - startOf(b)) <= SAME_MOMENT_MS;
/** Whether a server went silent while the backend was restarting: it lost the backend, not its own connection. */
const duringRestart = (server: Incident, backend: Incident) => {
  const end = backend.endedAt ? Date.parse(backend.endedAt) : Date.now();
  return (
    startOf(server) >= startOf(backend) - SAME_MOMENT_MS &&
    startOf(server) <= end + SAME_MOMENT_MS
  );
};

/**
 * Incidents as events. Servers that stopped at the same moment (the backend reports them as alsoSilent) are one
 * group; servers that were only cut off by a backend restart go into that restart's group, after the restart itself.
 * A server name alone does not join groups: the same servers stopping on another day is another event.
 */
export function groupIncidents(list: Incident[]): Incident[][] {
  const groups: Incident[][] = [];
  const restarts = new Map(
    list.filter((i) => i.kind === "BACKEND").map((i) => [i, [i]]),
  );
  for (const i of list) {
    if (i.kind === "BACKEND") {
      groups.push(restarts.get(i)!);
      continue;
    }
    const restart =
      i.cause === "BACKEND_RESTART"
        ? [...restarts.values()].find((g) => duringRestart(i, g[0]))
        : undefined;
    if (restart) {
      restart.push(i);
      continue;
    }
    const group = groups.find(
      (g) =>
        g[0].kind === "SERVER" &&
        g.some(
          (o) =>
            sameMoment(o, i) &&
            (o.alsoSilent ?? []).includes(i.node?.name ?? "") &&
            (i.alsoSilent ?? []).includes(o.node?.name ?? ""),
        ),
    );
    if (group) group.push(i);
    else groups.push([i]);
  }
  return groups;
}

/** The words for a group of incidents, shared by the overview panel and the notice prefill. */
export function useIncidentText() {
  const t = useT();
  const names = (g: Incident[]) => g.map((i) => i.node?.name ?? "").join(", ");
  const span = (g: Incident[]) => {
    const start = g.map((i) => i.startedAt ?? "").sort()[0];
    const ongoing = g.some((i) => !i.endedAt);
    const end = ongoing
      ? null
      : g
          .map((i) => i.endedAt ?? "")
          .sort()
          .reverse()[0];
    const seconds = Math.max(...g.map((i) => i.durationSeconds ?? 0));
    return { start, end, ongoing, seconds };
  };
  const title = (g: Incident[]) => {
    // A restart's group also holds the servers it cut off; its time is the restart's own.
    const { start, end, ongoing, seconds } = span(
      g[0].kind === "BACKEND" ? [g[0]] : g,
    );
    const range = ongoing
      ? t("since {time}", { time: fmt.dateTime(start) })
      : fmt.dateTimeRange(start, end);
    const length = fmt.seconds(seconds);
    if (g[0].kind === "BACKEND")
      return t("The backend was down · {range} ({length})", { range, length });
    return ongoing
      ? t("{name} is not reporting · {range} ({length})", {
          name: names(g),
          range,
          length,
        })
      : t("{name} stopped reporting · {range} ({length})", {
          name: names(g),
          range,
          length,
        });
  };
  const causeOf = (i: Incident) => {
    if (i.kind === "BACKEND")
      return i.cleanShutdown
        ? t(
            "Restart (deploy or by hand). The website and sign-in were unavailable; SSH sessions and running instances continued.",
          )
        : t(
            "The backend stopped unexpectedly (crash or the AWS server restarted). The website and sign-in were unavailable; SSH sessions and running instances continued.",
          );
    switch (i.cause) {
      case "NETWORK":
        return t(
          "Likely cause: the network. The server and the runner kept running; only the connection was lost.",
        );
      case "RUNNER_RESTART":
        return t(
          "Likely cause: the runner program restarted (an upgrade or a crash).",
        );
      case "REBOOT":
        return t(
          "Likely cause: the server restarted (it was switched off, lost power or was rebooted).",
        );
      case "BACKEND_RESTART":
        return t(
          "Likely cause: the backend was restarting. The server itself was fine.",
        );
      case "UPDATE":
        return t(
          "Cause: an automatic update. The server restarted its runner or rebooted to finish it.",
        );
      case "UNKNOWN":
        return t(
          "Cause unknown: this runner does not report its start time yet.",
        );
      default:
        return t(
          "Still going. The cause is known when the server reports again.",
        );
    }
  };
  const causes = (g: Incident[]) => {
    if (g[0].kind === "BACKEND") {
      const cut = [
        ...new Set(g.slice(1).map((i) => i.node?.name ?? "")),
      ].filter(Boolean);
      const servers =
        cut.length > 0
          ? t(
              "{names} could not report during it. The servers and their instances kept running.",
              { names: cut.join(", ") },
            )
          : null;
      return [causeOf(g[0]), servers].filter(Boolean) as string[];
    }
    const distinct = [...new Set(g.map(causeOf))];
    return distinct.length === 1
      ? distinct
      : g.map((i) => `${i.node?.name}: ${causeOf(i)}`);
  };
  const together = (g: Incident[]) => {
    if (g[0].kind === "BACKEND") return null; // the restart is the cause, not a shared connection
    if (g.length > 1)
      return t(
        "They stopped at the same moment, so a shared connection (the lab network) is likely.",
      );
    const others = g[0].alsoSilent ?? [];
    return others.length > 0
      ? t(
          "{names} stopped at the same moment, so a shared connection (the lab network) is likely.",
          { names: others.join(", ") },
        )
      : null;
  };
  const instances = (g: Incident[]) => {
    if (g[0].kind !== "SERVER") return null;
    const list = g.flatMap((i) => i.instances ?? []);
    if (list.length === 0) return t("No instance was running on it.");
    const shown = list.slice(0, 5).map((x) => {
      const who = [x.user?.studentNo, x.user?.name].filter(Boolean).join(" ");
      const fate =
        x.survived === true
          ? t("kept running")
          : x.survived === false
            ? t("ended")
            : t("waiting");
      return t("{instance} ({user}): {fate}", {
        instance: x.sshUsername ?? `#${x.id}`,
        user: who,
        fate,
      });
    });
    const more =
      list.length > 5 ? " " + t("and {n} more", { n: list.length - 5 }) : "";
    return (
      fmt.plural(
        list.length,
        "{n} instance was on it:",
        "{n} instances were on it:",
      ) +
      " " +
      shown.join(", ") +
      more
    );
  };
  const charging = (g: Incident[]) => {
    if (
      g[0].kind !== "SERVER" ||
      g.every((i) => (i.instances ?? []).length === 0)
    )
      return null;
    if (g.some((i) => !i.endedAt))
      return t("Charging is paused until the server reports again.");
    return g.some((i) => i.chargingPaused)
      ? t("These instances were not charged for this time.")
      : t("Charging continued: the server stayed usable.");
  };
  return { title, names, span, causes, together, instances, charging };
}

/** How many events the overview shows before the rest go under "Show n earlier" */
const SHOWN = 3;

/**
 * The overview's top panel: unacknowledged and ongoing incidents, newest first. Only the newest few are open, and
 * one button marks all finished ones as seen, so a week of deploys does not push the overview off the screen
 * (the Azure portal's notification pane does the same with "Dismiss all").
 */
export function IncidentPanel() {
  const t = useT();
  const incidents = useIncidents(true);
  const text = useIncidentText();
  const { run, busy } = useAction();
  const groups = groupIncidents(incidents.data ?? []);
  if (groups.length === 0) return null;
  const post = async (list: Incident[]) => {
    for (let k = 0; k < list.length; k += 8)
      await Promise.all(
        list
          .slice(k, k + 8)
          .map((i) => api.post(`/api/v1/admin/incidents/${i.id}/acknowledge`)),
      );
  };
  const acknowledge = (g: Incident[]) =>
    run(() => post(g), t("Marked as seen."), ["incidents"]);
  const finished = groups.filter((g) => g.every((i) => i.endedAt));
  const acknowledgeAll = () =>
    run(
      () => post(finished.flat()),
      t("Marked {n} as seen.", { n: finished.length }),
      ["incidents"],
    );
  const item = (g: Incident[]) => {
    const lines = [
      ...text.causes(g),
      text.together(g),
      text.instances(g),
      text.charging(g),
    ].filter(Boolean) as string[];
    const ongoing = g.some((i) => !i.endedAt);
    const tone = ongoing
      ? "danger"
      : g[0].kind === "BACKEND" || g.every((i) => i.cause === "BACKEND_RESTART")
        ? "info"
        : "warn";
    return (
      <Alert
        key={g.map((i) => i.id).join(",")}
        tone={tone}
        title={text.title(g)}
        action={
          <div className="row" style={{ flexWrap: "wrap", gap: 6 }}>
            {g[0].kind === "SERVER" && (
              <Link
                className="btn btn-sm"
                to={`/notices?new=incident&from=${g.map((i) => i.id).join(",")}`}
              >
                {t("Post as notice")}
              </Link>
            )}
            <button
              type="button"
              className="btn btn-sm btn-ghost"
              disabled={busy}
              onClick={() => acknowledge(g)}
            >
              {t("Mark as seen")}
            </button>
          </div>
        }
      >
        <ul className="incident-lines">
          {lines.map((l) => (
            <li key={l}>{l}</li>
          ))}
        </ul>
        {ongoing && (
          <div className="small muted">
            {t(
              "It stays here until the server reports again, even after you mark it as seen.",
            )}
          </div>
        )}
      </Alert>
    );
  };
  return (
    <section className="stack-sm" aria-label={t("Outages to review")}>
      {groups.length > 1 && (
        <div
          className="row"
          style={{ justifyContent: "space-between", gap: 8 }}
        >
          <span className="small muted">
            {t("Outages to review")} ({groups.length})
          </span>
          {finished.length > 1 && (
            <button
              type="button"
              className="btn btn-sm"
              disabled={busy}
              onClick={acknowledgeAll}
            >
              {t("Mark all as seen")}
            </button>
          )}
        </div>
      )}
      {groups.slice(0, SHOWN).map(item)}
      {groups.length > SHOWN && (
        <details className="incident-more">
          <summary>
            {t("Show {n} earlier", { n: groups.length - SHOWN })}
          </summary>
          <div className="stack-sm">{groups.slice(SHOWN).map(item)}</div>
        </details>
      )}
    </section>
  );
}

// Automatic updates of GPU servers: the interval, the runner release servers may move to, and each server's state.
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import {
  Badge,
  Card,
  ConfirmDialog,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  api,
  fmt,
  useT,
  type NodeResponse,
  type NodeUpdateSettings,
  type RunnerRelease,
} from "@caps/shared";
import { useAction } from "./action";
import { useNodeUpdates, useRunnerReleases } from "./queries";

/** An update that has run for this long counts as stuck; the backend lets an administrator resume the server then. */
const STUCK_MS = 2 * 3600_000;

export function updateStuck(node: NodeResponse, now = Date.now()): boolean {
  return (
    node.updateState === "UPDATING" &&
    !!node.updateStartedAt &&
    now - new Date(node.updateStartedAt).getTime() > STUCK_MS
  );
}

/** Resume a server whose update failed its check, or never finished. */
export function ResumeAfterUpdate({ node }: { node: NodeResponse }) {
  const t = useT();
  const { run, busy } = useAction();
  const [open, setOpen] = useState(false);
  if (node.updateState !== "FAILED" && !updateStuck(node)) return null;
  return (
    <>
      <button
        type="button"
        className="btn btn-sm"
        onClick={() => setOpen(true)}
      >
        {t("Resume")}
      </button>
      {open && (
        <ConfirmDialog
          title={t("Resume {name}?", { name: node.name })}
          confirmLabel={t("Resume")}
          busy={busy}
          onConfirm={() =>
            run(
              () => api.post(`/api/v1/admin/nodes/${node.id}/update/clear`),
              t("{name} takes new instances again.", { name: node.name }),
              ["nodes"],
            ).then(() => setOpen(false))
          }
          onClose={() => setOpen(false)}
        >
          <p>
            {node.updateState === "FAILED"
              ? t(
                  "The server did not pass the check after its update. Look at the server first: once resumed, it takes new instances again.",
                )
              : t(
                  "The update has not finished for more than two hours. Look at the server first: once resumed, it takes new instances again.",
                )}
          </p>
          {node.updateMessage && (
            <p className="small mono" style={{ marginTop: 8 }}>
              {node.updateMessage}
            </p>
          )}
        </ConfirmDialog>
      )}
    </>
  );
}

function ServerUpdateState({
  node,
  approved,
}: {
  node: NodeResponse;
  approved?: string;
}) {
  const t = useT();
  if (node.updateState === "FAILED")
    return (
      <div className="stack-sm" style={{ alignItems: "flex-start" }}>
        <Badge tone="danger">{t("Update failed")}</Badge>
        {node.updateMessage && (
          <span className="small mono">{node.updateMessage}</span>
        )}
      </div>
    );
  if (node.updateState === "UPDATING")
    return (
      <div className="stack-sm" style={{ alignItems: "flex-start" }}>
        <Badge tone={updateStuck(node) ? "warn" : "info"}>
          {t("Updating")}
        </Badge>
        <span className="small muted">
          {t("Started {when}", { when: fmt.relative(node.updateStartedAt) })}
        </span>
      </div>
    );
  const waiting =
    approved && node.runnerVersion && node.runnerVersion !== approved;
  return (
    <div className="stack-sm" style={{ alignItems: "flex-start" }}>
      {waiting ? (
        <span>
          {(node.activeInstances ?? 0) > 0
            ? t("Moves to {version} when its instances have ended", {
                version: approved,
              })
            : t("Moves to {version} shortly", { version: approved })}
        </span>
      ) : node.runnerVersion ? (
        <span className="muted">{t("Nothing waiting")}</span>
      ) : (
        <span className="muted">
          {t("This runner does not report its version yet")}
        </span>
      )}
      {node.updateMessage && (
        <span className="small" style={{ color: "var(--warn)" }}>
          {t("Check needed")}:{" "}
          <span className="mono">{node.updateMessage}</span>
        </span>
      )}
    </div>
  );
}

export function UpdateCard({ nodes }: { nodes: NodeResponse[] }) {
  const t = useT();
  const settings = useNodeUpdates();
  const { run, busy } = useAction();
  const [hours, setHours] = useState("");
  const [dialog, setDialog] = useState<"releases" | "withdraw" | null>(null);
  const current = settings.data;
  useEffect(() => {
    if (current) setHours(String(current.intervalHours ?? 0));
  }, [current?.intervalHours]);
  const parsed = Number(hours);
  const valid =
    hours.trim() !== "" &&
    Number.isInteger(parsed) &&
    parsed >= 0 &&
    parsed <= 720;
  const registered = nodes.filter((n) => n.status !== "DISCOVERED");
  const approved = current?.approved?.version;

  return (
    <Card title={t("Automatic updates")}>
      {settings.isLoading ? (
        <Loading />
      ) : settings.error || !current ? (
        <ErrorAlert error={settings.error} />
      ) : (
        <div className="stack">
          <p className="muted small">
            {t(
              "A server updates itself only while no instance runs on it: it stops taking new instances, updates, checks its GPUs and takes instances again. Running instances are never stopped for an update. Whether a server takes part, and whether it may update system packages and reboot, is set in its runner config (maintenance).",
            )}
          </p>
          <div className="grid-2">
            <div>
              <Field
                label={t("Interval (hours)")}
                htmlFor="upd-hours"
                help={t(
                  "A server applies the system’s security updates once this long has passed since its last update. 0 turns automatic updates off, runner releases included.",
                )}
                error={
                  !valid && hours !== ""
                    ? t("A whole number from 0 to 720.")
                    : undefined
                }
              >
                <div className="row">
                  <input
                    id="upd-hours"
                    type="number"
                    min={0}
                    max={720}
                    step={1}
                    inputMode="numeric"
                    className="input"
                    style={{ maxWidth: 120 }}
                    value={hours}
                    onChange={(e) => setHours(e.target.value)}
                  />
                  <button
                    type="button"
                    className="btn"
                    disabled={
                      busy || !valid || parsed === current.intervalHours
                    }
                    onClick={() =>
                      run(
                        () =>
                          api.put("/api/v1/admin/node-updates/interval", {
                            intervalHours: parsed,
                          }),
                        parsed === 0
                          ? t("Automatic updates are off.")
                          : t("Interval saved."),
                        ["node-updates"],
                      )
                    }
                  >
                    {t("Save")}
                  </button>
                </div>
              </Field>
            </div>
            <div>
              <Field
                label={t("Runner release")}
                htmlFor="upd-release"
                help={t(
                  "A server replaces its runner with the approved release the next time it has no instance, after checking the file’s SHA-256.",
                )}
              >
                {current.approved ? (
                  <p>
                    <b>{current.approved.version}</b>{" "}
                    <span className="muted small">
                      {t("approved {when}", {
                        when: fmt.dateTime(current.approved.approvedAt),
                      })}
                    </span>
                  </p>
                ) : (
                  <p className="muted">
                    {t("None approved: servers keep the runner they have.")}
                  </p>
                )}
                <div className="row" style={{ marginTop: 8 }}>
                  <button
                    type="button"
                    id="upd-release"
                    className="btn"
                    onClick={() => setDialog("releases")}
                  >
                    {current.approved
                      ? t("Change release")
                      : t("Choose release")}
                  </button>
                  {current.approved && (
                    <button
                      type="button"
                      className="btn btn-ghost"
                      onClick={() => setDialog("withdraw")}
                    >
                      {t("Withdraw approval")}
                    </button>
                  )}
                </div>
              </Field>
            </div>
          </div>
          {registered.length > 0 && (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t("Server")}</th>
                    <th>{t("Runner")}</th>
                    <th>{t("Last update")}</th>
                    <th>{t("Update")}</th>
                    <th className="actions">
                      <span className="sr-only">{t("Actions")}</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {registered.map((n) => (
                    <tr key={n.id}>
                      <td className="primary-cell" data-label={t("Server")}>
                        <Link to={`/servers/${n.id}`}>{n.name}</Link>
                      </td>
                      <td data-label={t("Runner")}>{n.runnerVersion ?? "—"}</td>
                      <td
                        data-label={t("Last update")}
                        title={fmt.dateTime(n.lastUpdateAt)}
                      >
                        {n.lastUpdateAt ? (
                          fmt.relative(n.lastUpdateAt)
                        ) : (
                          <span className="muted">{t("Not yet")}</span>
                        )}
                      </td>
                      <td data-label={t("Update")}>
                        <ServerUpdateState node={n} approved={approved} />
                      </td>
                      <td className="actions">
                        <ResumeAfterUpdate node={n} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
      {dialog === "releases" && current && (
        <ReleaseDialog
          settings={current}
          nodes={registered}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === "withdraw" && current?.approved && (
        <ConfirmDialog
          title={t("Withdraw the approval of {version}?", {
            version: current.approved.version,
          })}
          confirmLabel={t("Withdraw approval")}
          busy={busy}
          onConfirm={() =>
            run(
              () => api.del("/api/v1/admin/node-updates/approved"),
              t("Approval withdrawn."),
              ["node-updates"],
            ).then(() => setDialog(null))
          }
          onClose={() => setDialog(null)}
        >
          <p>
            {t(
              "Servers keep the runner they have now. Servers that already moved to this release stay on it.",
            )}
          </p>
        </ConfirmDialog>
      )}
    </Card>
  );
}

function ReleaseDialog({
  settings,
  nodes,
  onClose,
}: {
  settings: NodeUpdateSettings;
  nodes: NodeResponse[];
  onClose: () => void;
}) {
  const t = useT();
  const releases = useRunnerReleases();
  const { run, busy } = useAction();
  const [chosen, setChosen] = useState<RunnerRelease | null>(null);
  const approved = settings.approved?.version;
  const others = chosen
    ? nodes.filter((n) => n.runnerVersion && n.runnerVersion !== chosen.version)
    : [];
  const approve = async () => {
    if (!chosen) return;
    const ok = await run(
      () =>
        api.post("/api/v1/admin/node-updates/approved", {
          version: chosen.version,
          bundleUrl: chosen.bundleUrl,
          sha256: chosen.sha256,
        }),
      t("{version} approved.", { version: chosen.version ?? "" }),
      ["node-updates"],
    );
    if (ok !== undefined) onClose();
  };

  if (chosen)
    return (
      <Modal
        title={t("Approve {version}?", { version: chosen.version ?? "" })}
        onClose={onClose}
        footer={
          <>
            <button
              type="button"
              className="btn"
              onClick={() => setChosen(null)}
            >
              {t("Back")}
            </button>
            <button
              type="button"
              className="btn btn-primary"
              disabled={busy}
              onClick={approve}
            >
              {t("Approve")}
            </button>
          </>
        }
      >
        <div className="stack">
          <p>
            {t(
              "Each server replaces its runner with this release the next time it has no instance. Instances are not stopped, and a server whose update fails its check takes no instances until you resume it.",
            )}
          </p>
          {others.length > 0 ? (
            <p className="small muted">
              {t("Servers on another version: {list}", {
                list: others
                  .map((n) => `${n.name} (${n.runnerVersion})`)
                  .join(", "),
              })}
            </p>
          ) : (
            <p className="small muted">
              {t(
                "Every server that reports its version already runs this release.",
              )}
            </p>
          )}
          <p className="small mono" style={{ overflowWrap: "anywhere" }}>
            SHA-256 {chosen.sha256}
          </p>
        </div>
      </Modal>
    );

  return (
    <Modal
      title={t("Runner releases")}
      onClose={onClose}
      wide
      footer={
        <button type="button" className="btn" onClick={onClose}>
          {t("Close")}
        </button>
      }
    >
      {releases.isLoading ? (
        <Loading />
      ) : releases.error ? (
        <ErrorAlert error={releases.error} />
      ) : (releases.data ?? []).length === 0 ? (
        <p className="muted">{t("No releases yet.")}</p>
      ) : (
        <div className="table-wrap">
          <table className="table responsive">
            <thead>
              <tr>
                <th>{t("Release")}</th>
                <th>{t("Published")}</th>
                <th className="actions">
                  <span className="sr-only">{t("Actions")}</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {(releases.data ?? []).map((r) => (
                <tr key={r.version}>
                  <td className="primary-cell" data-label={t("Release")}>
                    <span className="row">
                      <b>{r.version}</b>
                      {r.version === approved && (
                        <Badge tone="ok">{t("Approved")}</Badge>
                      )}
                      {r.prerelease && (
                        <Badge tone="neutral" dot={false}>
                          {t("Pre-release")}
                        </Badge>
                      )}
                    </span>
                    {r.bundleUrl && (
                      <a
                        className="small"
                        href={r.bundleUrl.replace(
                          /\/releases\/download\/([^/]+)\/.*$/,
                          "/releases/tag/$1",
                        )}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        {t("Release notes on GitHub")}
                      </a>
                    )}
                  </td>
                  <td data-label={t("Published")}>
                    {fmt.dateTime(r.publishedAt)}
                  </td>
                  <td className="actions">
                    {r.bundleUrl && r.sha256 ? (
                      <button
                        type="button"
                        className="btn btn-sm"
                        disabled={r.version === approved}
                        onClick={() => setChosen(r)}
                      >
                        {t("Approve")}
                      </button>
                    ) : (
                      <span className="small muted">
                        {r.bundleUrl
                          ? t("No checksum published")
                          : t("No runner bundle")}
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Modal>
  );
}

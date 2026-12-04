import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { Pencil, Play, RefreshCw, Trash2, PauseCircle } from "lucide-react";
import {
  Alert,
  Badge,
  Card,
  ConfirmDialog,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  PageHeader,
  TierName,
  api,
  fmt,
  instanceStatus,
  nodeStatus,
  type GpuCard,
  type NodeGpu,
  type NodeResponse,
  useT,
  useTierLabel,
} from "@caps/shared";
import { useAction } from "../action";
import { useGpus, useLabs, useNodes } from "../queries";
import { CardBar } from "../fleet";
import { ResumeAfterUpdate, updateStuck } from "../updates";

export function ServerDetailPage() {
  const t = useT();
  const { id } = useParams();
  const nodeId = Number(id);
  const nodes = useNodes();
  const gpus = useGpus(nodeId);
  const navigate = useNavigate();
  const { run, busy } = useAction();
  const [dialog, setDialog] = useState<
    null | "register" | "edit" | "calibrate" | "drain" | "token" | "delete"
  >(null);

  const node = nodes.data?.find((n) => n.id === nodeId);
  if (nodes.isLoading) return <Loading />;
  if (!node)
    return (
      <>
        <PageHeader
          crumbs={[{ to: "/servers", label: t("GPU servers") }]}
          title={t("Server not found")}
        />
        <ErrorAlert error={nodes.error} />
      </>
    );
  const s = nodeStatus(node.status, node.online, node.updateState);
  const keys = ["nodes", "gpus", "tiers"];
  const post = (path: string, ok: string) =>
    run(() => api.post(`/api/v1/admin/nodes/${nodeId}/${path}`), ok, keys).then(
      () => setDialog(null),
    );

  return (
    <>
      <PageHeader
        crumbs={[{ to: "/servers", label: t("GPU servers") }]}
        current={node.name}
        tab={node.name ?? t("GPU servers")}
        title={
          <span className="row" style={{ gap: 12 }}>
            {node.name}
            <Badge tone={s.tone}>{s.label}</Badge>
          </span>
        }
        description={`${node.reportedGpus ?? ""} · ${node.host ?? ""}`}
        actions={
          <>
            {node.status === "DISCOVERED" && (
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => setDialog("register")}
              >
                {t("Register server")}
              </button>
            )}
            {node.status === "READY" && (
              <button
                type="button"
                className="btn btn-primary"
                disabled={busy}
                onClick={() =>
                  post("open", t("{name} is in service.", { name: node.name }))
                }
              >
                <Play size={14} aria-hidden="true" />
                {t("Put in service")}
              </button>
            )}
            {node.status === "ACTIVE" && (
              <button
                type="button"
                className="btn"
                onClick={() => setDialog("drain")}
              >
                <PauseCircle size={14} aria-hidden="true" />
                {t("Drain")}
              </button>
            )}
            {node.status === "DRAINING" && (
              <button
                type="button"
                className="btn btn-primary"
                disabled={busy}
                onClick={() =>
                  post(
                    "resume",
                    t("{name} takes new instances again.", { name: node.name }),
                  )
                }
              >
                <Play size={14} aria-hidden="true" />
                {t("Resume")}
              </button>
            )}
            {node.status !== "DISCOVERED" && node.status !== "PENDING" && (
              <button
                type="button"
                className="btn"
                onClick={() => setDialog("calibrate")}
              >
                <RefreshCw size={14} aria-hidden="true" />
                {t("Recalibrate")}
              </button>
            )}
            {node.status !== "DISCOVERED" && (
              <button
                type="button"
                className="btn"
                onClick={() => setDialog("edit")}
              >
                <Pencil size={14} aria-hidden="true" />
                {t("Edit")}
              </button>
            )}
          </>
        }
      />
      <div className="stack">
        <StatusHelp node={node} />
        <div className="grid-2">
          <Card title={t("Server")}>
            <dl className="kv">
              <dt>{t("Owner lab")}</dt>
              <dd>{node.lab?.name ?? t("None")}</dd>
              <dt>{t("Address")}</dt>
              <dd className="mono">{node.host}</dd>
              <dt>{t("Hardware")}</dt>
              <dd>
                {t("{cpu} CPU cores · {ram} RAM · {disk} disk", {
                  cpu: node.cpuCores ?? "—",
                  ram: fmt.mib(node.ramMib),
                  disk: fmt.gb(node.diskGb),
                })}
              </dd>
              <dt>{t("Driver")}</dt>
              <dd>{node.driverVersion ?? "—"}</dd>
              <dt>{t("Max instances")}</dt>
              <dd>
                {node.maxInstances ?? t("No limit")}{" "}
                <span className="muted small">
                  ({t("{n} running", { n: node.activeInstances ?? 0 })})
                </span>
              </dd>
            </dl>
          </Card>
          <Card title={t("Runner")}>
            <dl className="kv">
              <dt>{t("Version")}</dt>
              <dd>{node.runnerVersion ?? "—"}</dd>
              <dt>{t("Last update")}</dt>
              <dd>
                {node.lastUpdateAt ? (
                  fmt.dateTime(node.lastUpdateAt)
                ) : (
                  <span className="muted">{t("Not yet")}</span>
                )}
              </dd>
              <dt>{t("Last report")}</dt>
              <dd>
                {fmt.relative(node.lastHeartbeatAt)}{" "}
                {node.online ? (
                  <Badge tone="ok">{t("Online")}</Badge>
                ) : (
                  <Badge tone="danger">{t("Offline")}</Badge>
                )}
              </dd>
              <dt>{t("First connected")}</dt>
              <dd>{fmt.dateTime(node.connectedAt)}</dd>
              <dt>{t("Registered")}</dt>
              <dd>{fmt.dateTime(node.registeredAt)}</dd>
              <dt>{t("Calibrated")}</dt>
              <dd>{fmt.dateTime(node.calibratedAt)}</dd>
              <dt>{t("Node token")}</dt>
              <dd>
                {node.tokenIssuedAt ? (
                  t("Issued {when}", { when: fmt.date(node.tokenIssuedAt) })
                ) : (
                  <span style={{ color: "var(--warn)" }}>
                    {t("Not issued: the runner gets one at its next connect")}
                  </span>
                )}
              </dd>
            </dl>
          </Card>
        </div>

        {(node.gpus ?? []).length === 0 ? (
          <Card title={t("GPUs")}>
            <p className="muted">
              {t("GPUs appear after the first calibration.")}
            </p>
          </Card>
        ) : (
          (node.gpus ?? []).map((g) => (
            <GpuPanel
              key={g.id}
              gpu={g}
              card={gpus.data?.find((c) => c.id === g.id)}
              node={node}
            />
          ))
        )}

        <Card title={t("Danger zone")}>
          <div className="stack">
            <div className="row-between">
              <div>
                <b>{t("Reset the node token")}</b>
                <p className="small muted">
                  {t(
                    "Use when the runner was reinstalled or its token leaked. Running instances keep running; the runner reconnects with a new token.",
                  )}
                </p>
              </div>
              <button
                type="button"
                className="btn btn-danger-outline"
                onClick={() => setDialog("token")}
              >
                {t("Reset token")}
              </button>
            </div>
            <div className="divider" />
            <div className="row-between">
              <div>
                <b>{t("Delete server")}</b>
                <p className="small muted">
                  {t(
                    "Only servers that never ran an instance can be deleted. Uninstall the runner first, or it connects again.",
                  )}
                </p>
              </div>
              <button
                type="button"
                className="btn btn-danger-outline"
                onClick={() => setDialog("delete")}
              >
                <Trash2 size={14} aria-hidden="true" />
                {t("Delete")}
              </button>
            </div>
          </div>
        </Card>
      </div>

      {dialog === "register" && (
        <RegisterDialog node={node} onClose={() => setDialog(null)} />
      )}
      {dialog === "edit" && (
        <EditDialog node={node} onClose={() => setDialog(null)} />
      )}
      {dialog === "calibrate" && (
        <ConfirmDialog
          title={t("Recalibrate {name}?", { name: node.name })}
          confirmLabel={t("Recalibrate")}
          busy={busy}
          onConfirm={() => post("calibrate", t("Calibration requested."))}
          onClose={() => setDialog(null)}
        >
          <p>
            {t(
              "The server leaves service and reports its measurements again. It must have no running instances. Afterwards, put it in service again.",
            )}
          </p>
          <p className="small muted" style={{ marginTop: 8 }}>
            {t(
              "The runner reports its stored calibration. To measure again, run tfx-runner calibrate on the server first.",
            )}
          </p>
        </ConfirmDialog>
      )}
      {dialog === "drain" && (
        <ConfirmDialog
          title={t("Drain {name}?", { name: node.name })}
          confirmLabel={t("Drain")}
          busy={busy}
          onConfirm={() =>
            post(
              "drain",
              t("{name} no longer takes new instances.", { name: node.name }),
            )
          }
          onClose={() => setDialog(null)}
        >
          <p>
            {t(
              "No new instances start on this server. Running instances keep running until their users stop them.",
            )}
          </p>
        </ConfirmDialog>
      )}
      {dialog === "token" && (
        <ConfirmDialog
          title={t("Reset the node token of {name}?", { name: node.name })}
          confirmLabel={t("Reset token")}
          danger
          busy={busy}
          onConfirm={() =>
            post(
              "token/revoke",
              t("Token reset. The runner gets a new one at its next connect."),
            )
          }
          onClose={() => setDialog(null)}
        >
          <p>{t("The current token stops working immediately.")}</p>
        </ConfirmDialog>
      )}
      {dialog === "delete" && (
        <ConfirmDialog
          title={t("Delete {name}?", { name: node.name })}
          confirmLabel={t("Delete server")}
          danger
          busy={busy}
          onConfirm={() =>
            run(
              () => api.del(`/api/v1/admin/nodes/${nodeId}`),
              t("Server deleted."),
              keys,
            ).then((r) => r !== undefined && navigate("/servers"))
          }
          onClose={() => setDialog(null)}
        >
          <p>{t("Its GPUs are removed. Events stay in the log.")}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

function StatusHelp({ node }: { node: NodeResponse }) {
  const t = useT();
  const detail = node.updateMessage ? (
    <div className="small mono" style={{ marginTop: 4 }}>
      {node.updateMessage}
    </div>
  ) : null;
  if (node.updateState === "FAILED")
    return (
      <Alert
        tone="danger"
        title={t("The automatic update failed its check")}
        action={<ResumeAfterUpdate node={node} />}
      >
        {t(
          "No new instances are placed on this server until you resume it. Look at the server first.",
        )}
        {detail}
      </Alert>
    );
  if (node.updateState === "UPDATING")
    return updateStuck(node) ? (
      <Alert
        tone="warn"
        title={t("The automatic update has not finished")}
        action={<ResumeAfterUpdate node={node} />}
      >
        {t(
          "It started {when}. A server normally comes back within minutes; check whether it rebooted and whether its runner service runs.",
          { when: fmt.relative(node.updateStartedAt) },
        )}
      </Alert>
    ) : (
      <Alert tone="info" title={t("Updating")}>
        {t(
          "The server takes no new instances until its update has finished. It may restart its runner or reboot; it started {when}.",
          { when: fmt.relative(node.updateStartedAt) },
        )}
      </Alert>
    );
  if (node.status === "DISCOVERED")
    return (
      <Alert tone="info" title={t("Waiting for registration")}>
        {t(
          "Register the server to name it and choose its owner lab. Its runner then reports its calibration.",
        )}
      </Alert>
    );
  if (node.status === "PENDING")
    return (
      <Alert tone="info" title={t("Calibrating")}>
        {t(
          "Waiting for the runner to report its calibration. This takes a few seconds while the runner is online.",
        )}
      </Alert>
    );
  if (node.status === "READY")
    return (
      <Alert tone="warn" title={t("Not in service yet")}>
        {t(
          "Check that its GPUs have an instance tier (below), then put the server in service.",
        )}
      </Alert>
    );
  if (node.status === "CALIBRATION_FAILED")
    return (
      <Alert tone="danger" title={t("Calibration failed")}>
        {t(
          "See the event log for the runner’s message. Fix the cause on the server, then recalibrate.",
        )}
      </Alert>
    );
  if (!node.online)
    return (
      <Alert tone="danger" title={t("The server stopped reporting")}>
        {t(
          "No new instances are placed on it. Running instances may still be up; check the runner service on the server.",
        )}
      </Alert>
    );
  if (node.updateMessage)
    return (
      <Alert tone="warn" title={t("The last update left something to check")}>
        {t("The server is in service. The runner reported:")}
        {detail}
      </Alert>
    );
  return null;
}

function GpuPanel({
  gpu,
  card,
}: {
  gpu: NodeGpu;
  card?: GpuCard;
  node: NodeResponse;
}) {
  const t = useT();
  const tierLabel = useTierLabel();
  const pool = gpu.poolMib ?? 0;
  const grade = gpu.model?.grade;
  return (
    <Card
      title={
        <div className="row" style={{ flexWrap: "wrap" }}>
          <h2>{t("GPU {index}", { index: gpu.deviceIndex ?? 0 })}</h2>
          <span className="muted">{gpu.model?.name}</span>
          {grade ? (
            <Badge>{tierLabel(grade.name)}</Badge>
          ) : (
            <Badge tone="warn">{t("No instance tier")}</Badge>
          )}
          {gpu.unavailableReason ? (
            <Badge tone="warn">
              {t("Unavailable: {reason}", { reason: gpu.unavailableReason })}
            </Badge>
          ) : (
            <Badge tone="ok">{t("Available")}</Badge>
          )}
        </div>
      }
      actions={
        <Link className="btn btn-sm" to="/tiers">
          {t("Instance tiers")}
        </Link>
      }
    >
      <div className="stack">
        <div className="grid-4">
          <div>
            <div className="small muted">{t("Pool")}</div>
            <b>{fmt.mib(pool)}</b>
          </div>
          <div>
            <div className="small muted">{t("In use")}</div>
            <b>{fmt.mib(gpu.allocatedMib)}</b>{" "}
            <span className="muted small">
              ({fmt.percent(gpu.allocatedPct, 1)})
            </span>
          </div>
          <div>
            <div className="small muted">{t("Free")}</div>
            <b>{fmt.mib(gpu.freeMib)}</b>
          </div>
          <div>
            <div className="small muted">{t("Overhead per instance")}</div>
            <b>{fmt.mib((gpu.lossMib ?? 0) + (gpu.marginMib ?? 0))}</b>{" "}
            <span className="muted small">
              (
              {t("loss {l} + margin {m}", {
                l: gpu.lossMib ?? 0,
                m: gpu.marginMib ?? 0,
              })}
              )
            </span>
          </div>
        </div>
        {!grade && (
          <Alert tone="warn">
            {t(
              "This card model has no instance tier, so the card takes no instances. Give the model a tier on the Instance tiers page.",
            )}
          </Alert>
        )}
        {card && (
          <CardBar
            card={card}
            label={t("GPU {index}", { index: gpu.deviceIndex ?? 0 })}
          />
        )}
        {(card?.slices ?? []).length > 0 && (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t("Instance")}</th>
                  <th>{t("User")}</th>
                  <th>{t("Choice")}</th>
                  <th>{t("Memory limit")}</th>
                  <th>{t("Status")}</th>
                </tr>
              </thead>
              <tbody>
                {card!.slices!.map((sl) => (
                  <tr key={sl.instanceId}>
                    <td className="mono" data-label={t("Instance")}>
                      {sl.sshUsername}
                    </td>
                    <td data-label={t("User")}>
                      {sl.user?.name}{" "}
                      <span className="muted small">{sl.user?.studentNo}</span>
                    </td>
                    <td data-label={t("Choice")}>
                      <TierName name={sl.tierName} color={sl.color} />
                      {sl.whole && (sl.cardCount ?? 1) > 1 && (
                        <span className="muted small">
                          {" "}
                          · {t("{n} cards", { n: sl.cardCount ?? 1 })}
                        </span>
                      )}
                    </td>
                    <td className="num" data-label={t("Memory limit")}>
                      {fmt.mib(sl.vramLimitMib)}
                      {sl.computeLimitPct
                        ? ` · ${t("time-slice limit {pct}", { pct: fmt.percent(sl.computeLimitPct) })}`
                        : ""}
                    </td>
                    <td data-label={t("Status")}>
                      <Badge
                        tone={instanceStatus(sl.status).tone}
                        pulse={instanceStatus(sl.status).busy}
                      >
                        {instanceStatus(sl.status).label}
                      </Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </Card>
  );
}

function RegisterDialog({
  node,
  onClose,
}: {
  node: NodeResponse;
  onClose: () => void;
}) {
  const t = useT();
  const labs = useLabs();
  const { run, busy } = useAction();
  const [name, setName] = useState(node.name ?? "");
  const [labId, setLabId] = useState<string>("");
  const save = async () => {
    const ok = await run(
      () =>
        api.post(`/api/v1/admin/nodes/${node.id}/register`, {
          name: name.trim(),
          labId: labId ? Number(labId) : null,
        }),
      t("Registered. Waiting for the calibration report."),
      ["nodes"],
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t("Register {name}", { name: node.name })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>
            {t("Cancel")}
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={save}
            disabled={busy || !name.trim()}
          >
            {t("Register")}
          </button>
        </>
      }
    >
      <div className="stack">
        <p className="muted small">
          {t("Connected from {host} with {gpus}.", {
            host: node.host ?? "",
            gpus: node.reportedGpus ?? "",
          })}
        </p>
        <Field
          label={t("Name")}
          htmlFor="reg-name"
          help={t(
            "Shown to administrators only. E.g. the room number and machine.",
          )}
        >
          <input
            id="reg-name"
            className="input"
            value={name}
            maxLength={50}
            onChange={(e) => setName(e.target.value)}
          />
        </Field>
        <Field label={t("Owner lab")} htmlFor="reg-lab">
          <select
            id="reg-lab"
            className="select"
            value={labId}
            onChange={(e) => setLabId(e.target.value)}
          >
            <option value="">{t("None")}</option>
            {(labs.data ?? []).map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
        </Field>
      </div>
    </Modal>
  );
}

function EditDialog({
  node,
  onClose,
}: {
  node: NodeResponse;
  onClose: () => void;
}) {
  const t = useT();
  const labs = useLabs();
  const { run, busy } = useAction();
  const [name, setName] = useState(node.name ?? "");
  const [labId, setLabId] = useState<string>(
    node.lab?.id ? String(node.lab.id) : "",
  );
  const [max, setMax] = useState<string>(
    node.maxInstances ? String(node.maxInstances) : "",
  );
  const save = async () => {
    const body: Record<string, unknown> = {
      name: name.trim(),
      labId: labId ? Number(labId) : null,
    };
    if (max) body.maxInstances = Number(max);
    const ok = await run(
      () => api.patch(`/api/v1/admin/nodes/${node.id}`, body),
      t("Saved."),
      ["nodes"],
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t("Edit {name}", { name: node.name })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>
            {t("Cancel")}
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={save}
            disabled={busy || !name.trim()}
          >
            {t("Save")}
          </button>
        </>
      }
    >
      <div className="stack">
        <Field label={t("Name")} htmlFor="ed-name">
          <input
            id="ed-name"
            className="input"
            value={name}
            maxLength={50}
            onChange={(e) => setName(e.target.value)}
          />
        </Field>
        <Field label={t("Owner lab")} htmlFor="ed-lab">
          <select
            id="ed-lab"
            className="select"
            value={labId}
            onChange={(e) => setLabId(e.target.value)}
          >
            <option value="">{t("None")}</option>
            {(labs.data ?? []).map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
        </Field>
        <Field
          label={t("Max instances")}
          htmlFor="ed-max"
          help={t(
            "How many instances may run on this server at once, across all GPUs. The runner recommends a value from the server’s RAM.",
          )}
        >
          <input
            id="ed-max"
            type="number"
            min={1}
            className="input"
            value={max}
            onChange={(e) => setMax(e.target.value)}
          />
        </Field>
      </div>
    </Modal>
  );
}

import { Link, useNavigate } from "react-router-dom";
import { ServerCog } from "lucide-react";
import {
  Alert,
  Badge,
  Card,
  CopyBox,
  EmptyState,
  ErrorAlert,
  Loading,
  PageHeader,
  fmt,
  nodeStatus,
  useT,
  useTierLabel,
} from "@caps/shared";
import { useNodes } from "../queries";
import { UpdateCard } from "../updates";

export function ServersPage() {
  const t = useT();
  const tierLabel = useTierLabel();
  const navigate = useNavigate();
  const nodes = useNodes();
  const list = nodes.data ?? [];
  const waiting = list.filter((n) => n.status === "DISCOVERED");

  return (
    <>
      <PageHeader
        title={t("GPU servers")}
        description={t(
          "Lab machines that run the tfx-runner. A server appears here when its runner first connects; register it, let it calibrate, check its GPUs’ instance tier, and put it in service.",
        )}
      />
      <div className="stack">
        {waiting.length > 0 && (
          <Alert
            tone="info"
            title={fmt.plural(
              waiting.length,
              "{n} new server is waiting for registration",
              "{n} new servers are waiting for registration",
            )}
          >
            {waiting.map((n) => (
              <span key={n.id} className="row">
                <Link to={`/servers/${n.id}`}>{n.name}</Link>
                <span className="muted small">
                  {n.reportedGpus} · {n.host}
                </span>
              </span>
            ))}
          </Alert>
        )}
        <section className="card">
          {nodes.isLoading ? (
            <Loading />
          ) : nodes.error ? (
            <div className="card-body">
              <ErrorAlert error={nodes.error} />
            </div>
          ) : list.length === 0 ? (
            <EmptyState
              icon={<ServerCog size={24} />}
              title={t("No GPU servers yet")}
            >
              {t(
                "Install the runner on a GPU server with the registration token. It appears here when it connects.",
              )}
            </EmptyState>
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t("Server")}</th>
                    <th>{t("Status")}</th>
                    <th>{t("GPUs")}</th>
                    <th>{t("GPU memory in use")}</th>
                    <th>{t("Instances")}</th>
                    <th>{t("Last report")}</th>
                  </tr>
                </thead>
                <tbody>
                  {list.map((n) => {
                    const s = nodeStatus(n.status, n.online, n.updateState);
                    return (
                      <tr
                        key={n.id}
                        onClick={(e) =>
                          (e.target as HTMLElement).closest("a") ||
                          navigate(`/servers/${n.id}`)
                        }
                        style={{ cursor: "pointer" }}
                      >
                        <td className="primary-cell" data-label={t("Server")}>
                          <Link to={`/servers/${n.id}`}>{n.name}</Link>
                          <div className="small muted">
                            {n.lab?.name ?? t("No owner lab")} · {n.host}
                          </div>
                        </td>
                        <td data-label={t("Status")}>
                          <Badge tone={s.tone}>{s.label}</Badge>
                          {!n.updateState && n.updateMessage && (
                            <div
                              className="small"
                              style={{ color: "var(--warn)" }}
                            >
                              {t("Update: check needed")}
                            </div>
                          )}
                        </td>
                        <td data-label={t("GPUs")}>
                          {n.reportedGpus ?? "—"}
                          {(n.gpus ?? []).some((g) => g.unavailableReason) && (
                            <div
                              className="small"
                              style={{ color: "var(--warn)" }}
                            >
                              {t("Some GPUs unavailable")}
                            </div>
                          )}
                        </td>
                        <td data-label={t("GPU memory in use")}>
                          {(n.gpus ?? []).length === 0 ? (
                            <span className="subtle">—</span>
                          ) : (
                            <div className="stack-sm" style={{ gap: 2 }}>
                              <span className="small num">
                                {fmt.mib(
                                  (n.gpus ?? []).reduce(
                                    (a, g) => a + (g.allocatedMib ?? 0),
                                    0,
                                  ),
                                )}{" "}
                                /{" "}
                                {fmt.mib(
                                  (n.gpus ?? []).reduce(
                                    (a, g) => a + (g.poolMib ?? 0),
                                    0,
                                  ),
                                )}
                              </span>
                              <span className="small muted">
                                {[
                                  ...new Set(
                                    (n.gpus ?? [])
                                      .map((g) => g.model?.grade?.name)
                                      .filter(Boolean),
                                  ),
                                ]
                                  .map((x) => tierLabel(x))
                                  .join(", ") || t("No instance tier")}
                              </span>
                            </div>
                          )}
                        </td>
                        <td className="num" data-label={t("Instances")}>
                          {n.activeInstances ?? 0}
                          {n.maxInstances ? (
                            <span className="muted"> / {n.maxInstances}</span>
                          ) : null}
                        </td>
                        <td
                          data-label={t("Last report")}
                          title={fmt.dateTime(n.lastHeartbeatAt)}
                        >
                          {fmt.relative(n.lastHeartbeatAt)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
        {list.length > 0 && <UpdateCard nodes={list} />}
        <Card title={t("Adding a server")}>
          <ol className="steps">
            <li>
              {t(
                "On the server: install Docker and the NVIDIA Container Toolkit, then run the runner’s install.sh with the registration token and the NAS credentials (see runner/README.md).",
              )}
            </li>
            <li>
              {t(
                "Run tfx-runner calibrate once, then start the service. The server appears above as “Waiting for registration”.",
              )}
            </li>
            <li>
              {t(
                "Register it here: name it and choose the owner lab. It reports its calibration and becomes “Ready”.",
              )}
            </li>
            <li>
              {t(
                "Check that its GPU models have an instance tier, then put the server in service.",
              )}
            </li>
          </ol>
          <div style={{ marginTop: 12 }}>
            <CopyBox text="sudo ./install.sh --binary ./tfx-runner --libvgpu ./libvgpu.so --config ./config.json --nas //NAS/share/folder --nas-credentials ./nas.cred --datasets datasets --pin-packages" />
          </div>
        </Card>
      </div>
    </>
  );
}

import { describe, expect, it } from "vitest";
import type { Incident } from "@caps/shared";
import { groupIncidents } from "./incidents";

const server = (
  id: string,
  name: string,
  alsoSilent: string[] = [],
): Incident => ({
  id,
  kind: "SERVER",
  node: { id: Number(id.slice(7)), name },
  startedAt: "2026-11-30T06:38:51Z",
  durationSeconds: 34,
  alsoSilent,
  instances: [],
  chargingPaused: true,
});

describe("groupIncidents", () => {
  it("puts servers that stopped together in one group and keeps others apart", () => {
    const groups = groupIncidents([
      server("server-4", "gpu2", ["gpu1"]),
      server("server-3", "gpu1", ["gpu2"]),
      server("server-2", "gpu1"),
      {
        id: "backend-7",
        kind: "BACKEND",
        startedAt: "2026-11-30T05:00:00Z",
        durationSeconds: 30,
        chargingPaused: false,
      },
    ]);
    expect(groups.map((g) => g.map((i) => i.id))).toEqual([
      ["server-4", "server-3"],
      ["server-2"],
      ["backend-7"],
    ]);
  });

  it("does not join the same servers stopping at another time", () => {
    const later = {
      ...server("server-9", "gpu2", ["gpu1"]),
      startedAt: "2026-12-01T09:00:00Z",
    };
    const groups = groupIncidents([
      later,
      server("server-4", "gpu2", ["gpu1"]),
      server("server-3", "gpu1", ["gpu2"]),
    ]);
    expect(groups.map((g) => g.map((i) => i.id))).toEqual([
      ["server-9"],
      ["server-4", "server-3"],
    ]);
  });

  it("puts servers cut off by a backend restart under that restart", () => {
    const cut = (id: string, name: string, at: string): Incident => ({
      ...server(id, name, ["gpu1", "gpu2"]),
      cause: "BACKEND_RESTART",
      startedAt: at,
    });
    const groups = groupIncidents([
      cut("server-12", "gpu2", "2026-12-04T01:59:10Z"),
      cut("server-11", "gpu1", "2026-12-04T01:59:08Z"),
      {
        id: "backend-9",
        kind: "BACKEND",
        startedAt: "2026-12-04T01:59:20Z",
        endedAt: "2026-12-04T01:59:38Z",
        durationSeconds: 18,
        chargingPaused: false,
      },
      cut("server-8", "gpu1", "2026-12-03T07:35:00Z"),
      {
        id: "backend-8",
        kind: "BACKEND",
        startedAt: "2026-12-03T07:35:05Z",
        endedAt: "2026-12-03T07:35:23Z",
        durationSeconds: 18,
        chargingPaused: false,
      },
    ]);
    expect(groups.map((g) => g.map((i) => i.id))).toEqual([
      ["backend-9", "server-12", "server-11"],
      ["backend-8", "server-8"],
    ]);
  });
});

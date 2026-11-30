// The fleet picture: every graphics card as a bar of its memory, cut into the seats of each size, grouped by GPU grade,
// in the style of the memory-partition diagrams of an OS textbook (정상원, 11-30): in use, free, unusable leftover
// (fragmentation) and overflow are visible at a glance. With a draft (a size being edited) it shows the result before
// saving: seats that grow, cards the size leaves because of its grades, and cards it no longer fits.
import { fmt, useT, type AdminTier, type GpuCard, type TierColor } from '@caps/shared';

export type Draft = { id?: number; name: string; color: TierColor; usableMib: number; gradeIds: number[] };

export type Seat = { tierId: number; name: string; color: string; needMib: number; inUse: boolean; changed: boolean };
export type CardPicture = {
  card: GpuCard;
  seats: Seat[];
  /** Seats of the draft size that leave this card (not in its grades); conflicting if in use */
  removed: { count: number; inUse: number };
  plannedMib: number;
  poolMib: number;
  /** Space no size allowed here can use (fragmentation) */
  wasteMib: number;
  /** Space at least one allowed size still fits in */
  freeMib: number;
  overMib: number;
  /** How many seats of the draft size an empty card of this kind would hold (0 if not allowed here) */
  draftFits: number;
};

const allowed = (gradeIds: number[], gradeId?: number | null) => gradeIds.length === 0 || (gradeId != null && gradeIds.includes(gradeId));

/** One card, now or with the draft applied (pure: unit-tested) */
export function pictureOf(card: GpuCard, tiers: AdminTier[], draft?: Draft): CardPicture {
  const loss = card.model?.lossMib ?? 0;
  const margin = card.model?.marginMib ?? 0;
  const gradeId = card.model?.grade?.id;
  const pool = card.poolMib ?? 0;
  const seats: Seat[] = [];
  const removed = { count: 0, inUse: 0 };
  for (const line of card.tiers ?? []) {
    const isDraft = draft?.id !== undefined && line.id === draft.id;
    if (isDraft && !allowed(draft.gradeIds, gradeId)) {
      removed.count += line.slots ?? 0;
      removed.inUse += line.used ?? 0;
      continue;
    }
    const needMib = isDraft ? draft.usableMib + loss + margin : line.needMib ?? 0;
    for (let i = 0; i < (line.slots ?? 0); i++) {
      seats.push({
        tierId: line.id ?? 0,
        name: isDraft ? draft.name : line.name ?? '',
        color: isDraft ? draft.color : line.color ?? 'GRAY',
        needMib,
        inUse: i < (line.used ?? 0),
        changed: isDraft && needMib !== line.needMib,
      });
    }
  }
  const planned = seats.reduce((s, x) => s + x.needMib, 0);
  const left = pool - planned;
  // The smallest seat that may go on this card: sizes allowed on its grade (the draft replaces its own size)
  const needs = tiers
    .filter((tr) => tr.id !== draft?.id)
    .filter((tr) => allowed((tr.grades ?? []).map((g) => g.id ?? 0), gradeId))
    .map((tr) => (tr.usableMib ?? 0) + loss + margin);
  if (draft && allowed(draft.gradeIds, gradeId)) needs.push(draft.usableMib + loss + margin);
  const smallest = needs.length ? Math.min(...needs) : Infinity;
  const free = left >= smallest ? left : 0;
  return {
    card,
    seats,
    removed,
    plannedMib: planned,
    poolMib: pool,
    wasteMib: left > 0 && left < smallest ? left : 0,
    freeMib: left > 0 ? free : 0,
    overMib: left < 0 ? -left : 0,
    draftFits: draft && allowed(draft.gradeIds, gradeId) ? Math.floor(pool / Math.max(1, draft.usableMib + loss + margin)) : 0,
  };
}

/** Seats per size over the whole fleet */
export function seatsBySize(pictures: CardPicture[]): Map<number, number> {
  const m = new Map<number, number>();
  for (const p of pictures) for (const s of p.seats) m.set(s.tierId, (m.get(s.tierId) ?? 0) + 1);
  return m;
}

function CardBar({ p }: { p: CardPicture }) {
  const t = useT();
  const total = Math.max(p.poolMib, p.plannedMib) || 1;
  const pct = (mib: number) => `${(mib / total) * 100}%`;
  const label = `${p.card.node?.name ?? ''} · GPU ${p.card.deviceIndex ?? 0}`;
  return (
    <div className="fleet-card">
      <div className="row-between small" style={{ gap: 8, flexWrap: 'wrap' }}>
        <span>
          <b>{label}</b> <span className="muted">{p.card.model?.name} · {t('{gib} usable', { gib: fmt.mib(p.poolMib) })}</span>
        </span>
        <span className="muted">
          {p.overMib > 0
            ? <span style={{ color: 'var(--danger)', fontWeight: 600 }}>{t('Over by {gib}: lower the seats on this card', { gib: fmt.mib(p.overMib) })}</span>
            : p.wasteMib > 0
              ? t('{gib} left that no size fits', { gib: fmt.mib(p.wasteMib) })
              : p.freeMib > 0
                ? t('{gib} free for more seats', { gib: fmt.mib(p.freeMib) })
                : t('Fully used')}
        </span>
      </div>
      <div className="slice-bar fleet-bar" role="img" aria-label={t('{card}: {n} seats, {free} free, {waste} unusable', { card: label, n: p.seats.length, free: fmt.mib(p.freeMib), waste: fmt.mib(p.wasteMib) })}>
        {p.seats.map((s, i) => (
          <span
            key={i}
            className={`${s.color}${s.inUse ? '' : ' vacant'}${s.changed ? ' changed' : ''}`}
            style={{ width: pct(s.needMib) }}
            title={`${s.name} · ${fmt.mib(s.needMib)} · ${s.inUse ? t('in use') : t('free seat')}`}
          >
            {s.name}
          </span>
        ))}
        {p.freeMib > 0 && <span className="free" style={{ width: pct(p.freeMib) }} title={t('Free: room for more seats')} />}
        {p.wasteMib > 0 && <span className="waste" style={{ width: pct(p.wasteMib) }} title={t('Left over: smaller than any size allowed on this card')} />}
        {p.overMib > 0 && <span className="over" style={{ width: pct(p.overMib) }} title={t('Over the card’s memory')} />}
      </div>
      {p.removed.count > 0 && (
        <div className="small" style={{ color: p.removed.inUse > 0 ? 'var(--danger)' : 'var(--text-muted)' }}>
          {p.removed.inUse > 0
            ? t('{n} seats leave this card, but {u} are in use: saving is refused until they stop.', { n: p.removed.count, u: p.removed.inUse })
            : t('{n} free seats leave this card (it is not in the chosen grades).', { n: p.removed.count })}
        </div>
      )}
    </div>
  );
}

/** All cards grouped by grade (lowest rank first), with the draft applied if there is one */
export function FleetPicture({ cards, tiers, draft }: { cards: GpuCard[]; tiers: AdminTier[]; draft?: Draft }) {
  const t = useT();
  const pictures = cards.map((c) => pictureOf(c, tiers, draft));
  const groups = new Map<string, { name: string; rank: number; items: CardPicture[] }>();
  for (const p of pictures) {
    const g = p.card.model?.grade;
    const key = g?.id ? String(g.id) : 'none';
    if (!groups.has(key)) groups.set(key, { name: g?.name ?? t('No grade'), rank: g?.rank ?? -1, items: [] });
    groups.get(key)!.items.push(p);
  }
  if (cards.length === 0) return <p className="muted">{t('No graphics card is registered yet.')}</p>;
  return (
    <div className="stack">
      {[...groups.values()]
        .sort((a, b) => a.rank - b.rank)
        .map((g) => (
          <div key={g.name} className="fleet-grade">
            <div className="fleet-grade-head">
              <b>{g.name}</b>
              <span className="small muted">{[...new Set(g.items.map((p) => p.card.model?.name))].join(', ')}</span>
            </div>
            <div className="stack-sm">
              {g.items.map((p) => (
                <CardBar key={p.card.id} p={p} />
              ))}
            </div>
          </div>
        ))}
      <div className="legend">
        <span><span className="fleet-key used" /> {t('Seat in use')}</span>
        <span><span className="fleet-key vacant" /> {t('Free seat')}</span>
        <span><span className="fleet-key free" /> {t('Room for more seats')}</span>
        <span><span className="fleet-key waste" /> {t('Left over (no size fits)')}</span>
        {draft && <span><span className="fleet-key over" /> {t('Over the card’s memory')}</span>}
      </div>
    </div>
  );
}

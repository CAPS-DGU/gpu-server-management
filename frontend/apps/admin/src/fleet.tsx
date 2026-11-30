// The fleet picture: every graphics card as a bar of its memory, in the style of the memory-partition diagrams of an OS
// textbook (정상원, 11-30). Cards are grouped by instance tier. Each running instance is a segment (a whole-card
// instance fills its cards); the rest is free, and free memory too small for the tier's smallest shared choice is
// hatched as leftover (fragmentation). Placement fills the fullest card first so whole cards stay free.
import { fmt, gpuShortName, useT, useTierLabel, type GpuCard } from '@caps/shared';

export type Segment = { instanceId: number; label: string; tierName: string; color: string; mib: number; whole: boolean; cards: number };
export type CardPicture = {
  card: GpuCard;
  segments: Segment[];
  poolMib: number;
  usedMib: number;
  /** Free memory some choice of the tier still fits in */
  freeMib: number;
  /** Free memory no shared choice of the tier fits in (fragmentation) */
  leftoverMib: number;
};

/** One card now (pure: unit-tested) */
export function pictureOf(card: GpuCard): CardPicture {
  const pool = card.poolMib ?? 0;
  const segments: Segment[] = (card.slices ?? []).map((s) => ({
    instanceId: s.instanceId ?? 0,
    label: s.sshUsername ?? '',
    tierName: s.tierName ?? '',
    color: s.color ?? 'GRAY',
    mib: s.debitMib ?? 0,
    whole: !!s.whole,
    cards: s.cardCount ?? 1,
  }));
  const used = Math.min(pool, segments.reduce((n, s) => n + s.mib, 0));
  const leftover = card.leftoverMib ?? 0;
  return { card, segments, poolMib: pool, usedMib: used, leftoverMib: leftover, freeMib: Math.max(0, (card.freeMib ?? 0) - leftover) };
}

export function CardBar({ card, label }: { card: GpuCard; label?: string }) {
  const t = useT();
  const p = pictureOf(card);
  const total = Math.max(p.poolMib, 1);
  const pct = (mib: number) => `${(mib / total) * 100}%`;
  const name = label ?? `${card.node?.name ?? ''} · GPU ${card.deviceIndex ?? 0}`;
  // Per card only choices that fit on one card; a choice of n cards needs n empty cards (see the tier's table)
  const rooms = (card.options ?? []).filter((o) => (o.room ?? 0) > 0 && (o.cardCount ?? 1) === 1);
  return (
    <div className="fleet-card">
      <div className="row-between small" style={{ gap: 8, flexWrap: 'wrap' }}>
        <span>
          <b>{name}</b> <span className="muted">{gpuShortName(card.model?.name)} · {t('{gib} usable', { gib: fmt.mib(p.poolMib) })}</span>
        </span>
        <span className="muted">
          {!card.accepting
            ? card.unavailableReason
              ? t('Not taking instances: {reason}', { reason: card.unavailableReason })
              : t('Not taking new instances')
            : p.segments.some((s) => s.whole)
              ? t('Whole card in use')
              : p.freeMib > 0
                ? t('{gib} free', { gib: fmt.mib(p.freeMib) })
                : p.leftoverMib > 0
                  ? t('{gib} left that no choice fits', { gib: fmt.mib(p.leftoverMib) })
                  : t('Fully used')}
        </span>
      </div>
      <div
        className="slice-bar fleet-bar"
        role="img"
        aria-label={t('{card}: {n} instances, {free} free, {waste} unusable', { card: name, n: p.segments.length, free: fmt.mib(p.freeMib), waste: fmt.mib(p.leftoverMib) })}
      >
        {p.segments.map((s) => (
          <span key={s.instanceId} className={s.color} style={{ width: pct(s.whole ? p.poolMib : s.mib) }} title={`${s.label} · ${s.tierName} · ${fmt.mib(s.mib)}`}>
            {s.label}
          </span>
        ))}
        {p.freeMib > 0 && <span className="free" style={{ width: pct(p.freeMib) }} title={t('Free')} />}
        {p.leftoverMib > 0 && <span className="waste" style={{ width: pct(p.leftoverMib) }} title={t('Left over: smaller than any shared choice of this tier')} />}
      </div>
      {card.accepting && rooms.length > 0 && (
        <div className="small muted" style={{ marginTop: 4 }}>
          {t('Room now:')} {rooms.map((o) => `${o.name} × ${o.room}`).join(' · ')}
        </div>
      )}
    </div>
  );
}

/** All cards grouped by instance tier (lowest rank first); cards whose model has no tier last */
export function FleetPicture({ cards, only }: { cards: GpuCard[]; only?: number }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const shown = only === undefined ? cards : cards.filter((c) => c.model?.grade?.id === only);
  const groups = new Map<string, { name: string; rank: number; items: GpuCard[] }>();
  for (const c of shown) {
    const g = c.model?.grade;
    const key = g?.id ? String(g.id) : 'none';
    if (!groups.has(key)) groups.set(key, { name: g?.name ?? '', rank: g?.rank ?? 1e9, items: [] });
    groups.get(key)!.items.push(c);
  }
  if (shown.length === 0) return <p className="muted" style={{ margin: 0 }}>{only === undefined ? t('No graphics card is registered yet.') : t('No graphics card of this tier is registered yet.')}</p>;
  return (
    <div className="stack">
      {[...groups.values()]
        .sort((a, b) => a.rank - b.rank)
        .map((g) => (
          <div key={g.name || 'none'} className={only === undefined ? 'fleet-grade' : undefined}>
            {only === undefined && (
              <div className="fleet-grade-head">
                <b>{g.name ? tierLabel(g.name) : t('No tier')}</b>
                <span className="small muted">{[...new Set(g.items.map((c) => gpuShortName(c.model?.name)))].join(', ')}</span>
              </div>
            )}
            <div className="stack-sm">
              {g.items.map((c) => (
                <CardBar key={c.id} card={c} />
              ))}
            </div>
          </div>
        ))}
      <div className="legend">
        <span><span className="fleet-key used" /> {t('Instance')}</span>
        <span><span className="fleet-key free" /> {t('Free')}</span>
        <span><span className="fleet-key waste" /> {t('Left over (no choice fits)')}</span>
      </div>
    </div>
  );
}

/** "4 GB" or "2 × 48 GB" */
export function vramLabel(o: { vramGib?: number; cardCount?: number }) {
  // No-break spaces keep "12 GB" and "2 × 48 GB" on one line
  return (o.cardCount ?? 1) > 1 ? `${o.cardCount}\u00a0×\u00a0${o.vramGib}\u00a0GB` : `${o.vramGib ?? '?'}\u00a0GB`;
}


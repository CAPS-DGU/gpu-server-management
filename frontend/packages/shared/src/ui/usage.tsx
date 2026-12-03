import type { GpuMemoryUsage } from '../api/types';
import * as fmt from '../format';
import { useT } from '../i18n';
import { Meter } from './core';

/**
 * GPU memory in use, as the GPU server measured it (host NVML, every few seconds), against a limit.
 * Neutral colour on purpose: this is information, not a warning (no memory-limit alerts, decision of 11-16).
 */
export function GpuMemoryUse({ usage, limitMib, compact }: { usage?: GpuMemoryUsage | null; limitMib?: number; compact?: boolean }) {
  const t = useT();
  if (!usage || usage.usedMib === undefined || usage.usedMib === null) {
    return <span className="subtle small">{compact ? '—' : t('Not measured yet')}</span>;
  }
  const used = usage.usedMib;
  const max = limitMib && limitMib > 0 ? limitMib : Math.max(used, 1);
  return (
    <div style={{ minWidth: compact ? 130 : 200, maxWidth: 360 }}>
      <Meter value={used} max={max} tone="accent" label={t('GPU memory in use')} />
      <div className="meter-label">
        <span>{limitMib ? t('{used} of {limit}', { used: fmt.gpuMem(used), limit: fmt.gpuMem(limitMib) }) : fmt.gpuMem(used)}</span>
        {usage.peakMib !== undefined && usage.peakMib !== null && <span>{t('peak {peak}', { peak: fmt.gpuMem(usage.peakMib) })}</span>}
      </div>
    </div>
  );
}

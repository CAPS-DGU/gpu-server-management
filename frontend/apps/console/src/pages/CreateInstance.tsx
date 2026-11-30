import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { HardDrive, KeyRound } from 'lucide-react';
import { AddKeyDialog } from './SshKeys';
import {
  Alert,
  Card,
  ErrorAlert,
  Field,
  Loading,
  PageHeader,
  TierName,
  api,
  checkInstanceName,
  errorCode,
  errorMessage,
  fmt,
  type InstanceDetail,
  type TierCard,
  useAuth,
  useT,
} from '@caps/shared';
import { useQueryClient } from '@tanstack/react-query';
import { useConfig, useHomes, useImages, useRefreshInstances, useTiers } from '../queries';

export function CreateInstancePage() {
  const t = useT();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { me, reloadMe } = useAuth();
  const qc = useQueryClient();
  const tiers = useTiers();
  const images = useImages();
  const config = useConfig();
  const homes = useHomes();
  const refresh = useRefreshInstances();

  const [tierId, setTierId] = useState<number | null>(null);
  const [imageId, setImageId] = useState<number | null>(null);
  const [name, setName] = useState(params.get('name') ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [addingKey, setAddingKey] = useState(false);

  const list = tiers.data?.tiers ?? [];
  useEffect(() => {
    if (tierId !== null || list.length === 0) return;
    const wanted = Number(params.get('tier'));
    const pick =
      list.find((x) => x.id === wanted && (x.availableSlots ?? 0) > 0) ??
      list.find((x) => x.id === tiers.data?.defaultTierId && (x.availableSlots ?? 0) > 0) ??
      list.find((x) => (x.availableSlots ?? 0) > 0);
    if (pick?.id) setTierId(pick.id);
  }, [list, tierId, params, tiers.data?.defaultTierId]);
  useEffect(() => {
    if (imageId === null && images.data?.length) setImageId((images.data.find((i) => i.isDefault) ?? images.data[0]).id ?? null);
  }, [images.data, imageId]);

  const tier = list.find((x) => x.id === tierId);
  const hasSeat = (x: TierCard) => (x.availableSlots ?? 0) > 0;
  const wanted = list.find((x) => x.id === Number(params.get('tier')));
  const freeOthers = list.filter((x) => hasSeat(x) && x.id !== tierId);
  const allFull = list.length > 0 && !list.some(hasSeat);
  // No seat anywhere because no GPU server is online (or all are in maintenance), not because others use them
  const noServer = allFull && list.every((x) => (x.totalSlots ?? 0) === 0);
  const noCapacity = errorCode(error) === 'NO_CAPACITY';
  const nameError = checkInstanceName(name);
  const sshUser = name ? `${me?.studentNo}-${name}` : me?.studentNo ?? '';
  const existingHome = useMemo(() => homes.data?.find((h) => h.name === sshUser), [homes.data, sshUser]);
  const noKeys = (me?.sshKeyCount ?? 0) === 0;
  // With notebooks on, an instance is usable in the browser without any SSH key: a missing key is a hint, not a block
  const notebooks = !!config.data?.notebooksEnabled;
  const keyBlocks = noKeys && !notebooks;

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!tierId || nameError || keyBlocks) return;
    setBusy(true);
    setError(null);
    try {
      const created = await api.post<InstanceDetail>('/api/v1/instances', { tierId, imageId, name: name || null });
      refresh();
      navigate(`/instances/${created.id}`);
    } catch (err) {
      setError(err);
      if (errorCode(err) === 'NO_CAPACITY') tiers.refetch();
    } finally {
      setBusy(false);
    }
  };

  if (tiers.isLoading || images.isLoading) return <Loading />;

  return (
    <>
    <form onSubmit={submit} noValidate>
      <PageHeader
        crumbs={<Link to="/instances">{t('Instances')}</Link>}
        title={t('Create instance')}
        description={t('Choose how much GPU memory you need. The instance starts on whichever GPU server has a free seat of that size.')}
      />
      <div className="stack">
        {noKeys && notebooks && (
          <Alert
            tone="info"
            title={t('No SSH key yet — you can still start')}
            action={
              <button type="button" className="btn btn-sm" onClick={() => setAddingKey(true)}>
                <KeyRound size={14} aria-hidden="true" />
                {t('Add SSH key')}
              </button>
            }
          >
            {t('Open JupyterLab in the browser as soon as the instance runs; no key is needed for that. To connect from a terminal, VS Code or to copy files with scp, add the public key of your computer (now or later).')}{' '}
            <Link to="/ssh-keys">{t('How to create a key')}</Link>
          </Alert>
        )}
        {keyBlocks && (
          <Alert
            tone="warn"
            title={t('You have no SSH key yet')}
            action={
              <button type="button" className="btn btn-sm" onClick={() => setAddingKey(true)}>
                <KeyRound size={14} aria-hidden="true" />
                {t('Add SSH key')}
              </button>
            }
          >
            {t('You need one to log in to the instance. Add it here; you stay on this page.')}{' '}
            <Link to="/ssh-keys">{t('How to create a key')}</Link>
          </Alert>
        )}
        <ErrorAlert error={tiers.error} />

        <Card title={t('1. Size')}>
          {list.length === 0 ? (
            <Alert tone="info">{t('No sizes are offered right now. GPU servers may be under maintenance.')}</Alert>
          ) : (
            <div className="choices" role="radiogroup" aria-label={t('Size')}>
              {list.map((x) => (
                <TierChoice key={x.id} tier={x} selected={x.id === tierId} onSelect={() => setTierId(x.id ?? null)} />
              ))}
            </div>
          )}
          {wanted && !hasSeat(wanted) && tierId !== wanted.id && (
            <div style={{ marginTop: 12 }}>
              <Alert tone="info">
                {tier
                  ? t('{wanted} has no free seat right now, so {chosen} is selected. Your home works with any size.', { wanted: wanted.name ?? '', chosen: tier.name ?? '' })
                  : t('{wanted} has no free seat right now.', { wanted: wanted.name ?? '' })}
              </Alert>
            </div>
          )}
          {allFull && (
            <div style={{ marginTop: 12 }}>
              {noServer ? (
                <Alert tone="warn" title={t('No GPU server is available right now')}>
                  {t('The GPU servers are offline or under maintenance. Your home and its files are kept. This page updates by itself; try again later.')}
                </Alert>
              ) : (
                <Alert tone="warn" title={t('Every size is full right now')}>
                  {t('Seats free up when other instances stop. This page updates by itself; try again in a few minutes.')}
                </Alert>
              )}
            </div>
          )}
          <p className="small muted" style={{ marginTop: 12 }}>
            {t('The GPU memory is a hard limit: a program that asks for more gets an ordinary “CUDA out of memory” error and keeps running. Sizes do not promise a share of GPU speed; on a shared GPU the speed depends on what the neighbours run.')}
          </p>
        </Card>

        {(images.data?.length ?? 0) > 1 && (
          <Card title={t('2. Software image')}>
            <div className="choices" role="radiogroup" aria-label={t('Software image')}>
              {images.data!.map((img) => (
                <button key={img.id} type="button" className="choice" role="radio" aria-checked={img.id === imageId} onClick={() => setImageId(img.id ?? null)}>
                  <b>{img.name}</b>
                  <span className="small muted">{img.libraries}</span>
                </button>
              ))}
            </div>
          </Card>
        )}

        <Card title={(images.data?.length ?? 0) > 1 ? t('3. Name and home') : t('2. Name and home')}>
          <div className="grid-2">
            <Field
              label={t('Instance name (optional)')}
              htmlFor="inst-name"
              error={nameError}
              help={t('Leave it empty and your user name is {id}. Add a name to run several instances side by side.', { id: me?.studentNo ?? '' })}
            >
              <div className="input-group">
                <span className="addon">{me?.studentNo}-</span>
                <input
                  id="inst-name"
                  className="input"
                  value={name}
                  maxLength={12}
                  autoCapitalize="none"
                  spellCheck={false}
                  placeholder={t('e.g. lab3')}
                  onChange={(e) => setName(e.target.value.toLowerCase())}
                  aria-invalid={!!nameError}
                />
              </div>
            </Field>
            <div className="stack-sm">
              <div className="label" style={{ fontWeight: 600, fontSize: 13 }}>{t('User name and home')}</div>
              <div className="row">
                <HardDrive size={16} aria-hidden="true" />
                <span className="mono">{sshUser}</span>
              </div>
              <p className="small muted">
                {existingHome
                  ? existingHome.inUse
                    ? t('Another active instance is using this name. Choose a different name.')
                    : t('You already have this home ({used} used). The new instance continues with its files.', { used: fmt.mib(existingHome.usedMib) })
                  : t('A new home is created on the department NAS. It stays after the instance stops and follows this name to any GPU server.')}
              </p>
            </div>
          </div>
        </Card>

        <Card>
          <div className="row-between">
            <div className="stack-sm" style={{ gap: 2 }}>
              <div className="muted small">{t('Summary')}</div>
              {tier ? (
                <div className="row">
                  <TierName name={tier.name} color={tier.color} />
                  <span>·</span>
                  <span>{t('{mem} GPU memory', { mem: fmt.mib(tier.usableMib) })}</span>
                  {(tier.gpuModels ?? []).length > 0 && (
                    <>
                      <span>·</span>
                      <span>{gpuShortName(tier.gpuModels ?? [])}</span>
                    </>
                  )}
                  <span>·</span>
                  <span>{t('{disk} home', { disk: fmt.gb(tier.diskQuotaGb) })}</span>
                  <span>·</span>
                  <b>{fmt.creditsPerHour(tier.creditPerHour)}</b>
                </div>
              ) : (
                <span className="muted">{t('Choose a size')}</span>
              )}
              <div className="small muted">
                {t('You will connect with')} <span className="mono">ssh {sshUser}@{config.data?.accessHost ?? '…'}</span>
              </div>
            </div>
            <div className="row">
              <Link to="/instances" className="btn">
                {t('Cancel')}
              </Link>
              <button type="submit" className="btn btn-primary btn-lg" disabled={busy || !tier || !!nameError || keyBlocks || (tier.availableSlots ?? 0) <= 0 || !!existingHome?.inUse}>
                {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
                {t('Create instance')}
              </button>
            </div>
          </div>
          {error ? (
            <div style={{ marginTop: 12 }}>
              <Alert tone="danger">
                <div className="stack-sm">
                  <span>{errorMessage(error)}</span>
                  {noCapacity && <FreeSizes tiers={freeOthers} onPick={(id) => { setTierId(id); setError(null); }} />}
                </div>
              </Alert>
            </div>
          ) : tier && !hasSeat(tier) && freeOthers.length > 0 ? (
            <div style={{ marginTop: 12 }}>
              <Alert tone="info">
                <FreeSizes tiers={freeOthers} onPick={setTierId} />
              </Alert>
            </div>
          ) : null}
        </Card>
      </div>
    </form>
    {addingKey && (
      <AddKeyDialog
        onClose={() => setAddingKey(false)}
        onAdded={() => {
          qc.invalidateQueries({ queryKey: ['ssh-keys'] });
          reloadMe();
        }}
      />
    )}
    </>
  );
}

/** Points at sizes that have a free seat, one click each. */
function FreeSizes({ tiers, onPick }: { tiers: TierCard[]; onPick: (id: number) => void }) {
  const t = useT();
  if (tiers.length === 0) return <span>{t('No other size has a free seat right now. Try again in a few minutes.')}</span>;
  return (
    <div className="row" style={{ flexWrap: 'wrap' }}>
      <span>{t('Free now:')}</span>
      {tiers.map((x) => (
        <button key={x.id} type="button" className="btn btn-sm" onClick={() => x.id && onPick(x.id)}>
          <TierName name={x.name} color={x.color} />
          <span className="muted">{fmt.mib(x.usableMib)}</span>
        </button>
      ))}
    </div>
  );
}

function TierChoice({ tier, selected, onSelect }: { tier: TierCard; selected: boolean; onSelect: () => void }) {
  const t = useT();
  const free = tier.availableSlots ?? 0;
  const disabled = free <= 0;
  return (
    <button type="button" className="choice" role="radio" aria-checked={selected} aria-disabled={disabled} disabled={disabled} onClick={onSelect}>
      <div className="row-between">
        <TierName name={tier.name} color={tier.color} />
        {tier.practice && <span className="badge accent" style={{ height: 20 }}>{t('Course')}</span>}
      </div>
      <div className="big">{fmt.mib(tier.usableMib)}</div>
      {(tier.gpuModels ?? []).length > 0 && <div className="small muted">{gpuShortName(tier.gpuModels ?? [])}</div>}
      {tier.runTimeLimitHours && <div className="small muted">{t('Runs up to {h} h at a time', { h: tier.runTimeLimitHours })}</div>}
      <div className="specs">
        <span>{t('GPU memory')}</span>
        <b>{fmt.mib(tier.usableMib)}</b>
        <span>{t('Home')}</span>
        <b>{fmt.gb(tier.diskQuotaGb)}</b>
        <span>{t('Price')}</span>
        <b>{fmt.creditsPerHour(tier.creditPerHour, true)}</b>
      </div>
      <div className={`small ${disabled ? '' : 'muted'}`} style={disabled ? { color: 'var(--danger)', fontWeight: 600 } : undefined}>
        {disabled
          ? (tier.totalSlots ?? 0) === 0
            ? t('No GPU server online')
            : t('No free seats right now')
          : (tier.totalSlots ?? 0) === 1
            ? t('{free} of 1 seat free', { free })
            : t('{free} of {total} seats free', { free, total: tier.totalSlots ?? 0 })}
      </div>
    </button>
  );
}

/** "RTX 3060, RTX 2060 SUPER": the cards a size runs on, without the vendor prefix */
function gpuShortName(models: string[]) {
  return models.map((m) => m.replace(/^NVIDIA\s+(GeForce\s+)?/i, '')).join(', ');
}

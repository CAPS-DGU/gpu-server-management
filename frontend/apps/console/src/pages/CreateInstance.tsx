import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { HardDrive, KeyRound } from 'lucide-react';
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
import { useConfig, useHomes, useImages, useRefreshInstances, useTiers } from '../queries';

export function CreateInstancePage() {
  const t = useT();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { me } = useAuth();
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
  const nameError = checkInstanceName(name);
  const sshUser = name ? `${me?.studentNo}-${name}` : me?.studentNo ?? '';
  const existingHome = useMemo(() => homes.data?.find((h) => h.name === sshUser), [homes.data, sshUser]);
  const noKeys = (me?.sshKeyCount ?? 0) === 0;

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!tierId || nameError || noKeys) return;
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
    <form onSubmit={submit} noValidate>
      <PageHeader
        crumbs={<Link to="/instances">{t('Instances')}</Link>}
        title={t('Create instance')}
        description={t('Choose how much GPU memory you need. The instance starts on whichever GPU server has a free seat of that size.')}
      />
      <div className="stack">
        {noKeys && (
          <Alert tone="warn" title={t('You have no SSH key yet')} action={<Link to="/ssh-keys" className="btn btn-sm"><KeyRound size={14} aria-hidden="true" />{t('Add SSH key')}</Link>}>
            {t('You need one to log in to the instance.')}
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
              help={t('Leave empty for your default instance. Name it to run several, e.g. “lab3”.')}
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
                  placeholder={t('default')}
                  onChange={(e) => setName(e.target.value.toLowerCase())}
                  aria-invalid={!!nameError}
                />
              </div>
            </Field>
            <div className="stack-sm">
              <div className="label" style={{ fontWeight: 600, fontSize: 13 }}>{t('Home directory')}</div>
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
              <button type="submit" className="btn btn-primary btn-lg" disabled={busy || !tier || !!nameError || noKeys || (tier.availableSlots ?? 0) <= 0 || !!existingHome?.inUse}>
                {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
                {t('Create instance')}
              </button>
            </div>
          </div>
          {error ? (
            <div style={{ marginTop: 12 }}>
              <Alert tone="danger">{errorMessage(error)}</Alert>
            </div>
          ) : null}
        </Card>
      </div>
    </form>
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
      <div className="specs">
        <span>{t('GPU memory')}</span>
        <b>{fmt.mib(tier.usableMib)}</b>
        <span>{t('Home')}</span>
        <b>{fmt.gb(tier.diskQuotaGb)}</b>
        <span>{t('Price')}</span>
        <b>{fmt.creditsPerHour(tier.creditPerHour, true)}</b>
      </div>
      <div className={`small ${disabled ? '' : 'muted'}`} style={disabled ? { color: 'var(--danger)', fontWeight: 600 } : undefined}>
        {disabled ? t('No free seats right now') : t('{free} of {total} seats free', { free, total: tier.totalSlots ?? 0 })}
      </div>
    </button>
  );
}

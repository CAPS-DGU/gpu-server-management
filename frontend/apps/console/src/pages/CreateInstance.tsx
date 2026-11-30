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
  gpuShortName,
  type InstanceDetail,
  type InstanceTierCard,
  type TierCard,
  useAuth,
  useT,
  useTierLabel,
} from '@caps/shared';
import { useQueryClient } from '@tanstack/react-query';
import { useConfig, useHomes, useImages, useRefreshInstances, useTiers } from '../queries';

// Create instance: pick an instance tier (compute class: Mini … Heavy), then the GPU memory from that tier's
// menu (정상원, 11-30). Each choice shows the card it lands on in grey ("≈ RTX 3060") and whether the card is shared
// (time limit) or whole (no limit). Tiers and choices that no server can take right now are greyed out, not hidden.
export function CreateInstancePage() {
  const t = useT();
  const tierLabel = useTierLabel();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { me, reloadMe } = useAuth();
  const qc = useQueryClient();
  const tiers = useTiers();
  const images = useImages();
  const config = useConfig();
  const homes = useHomes();
  const refresh = useRefreshInstances();

  const [groupId, setGroupId] = useState<number | null>(null);
  const [tierId, setTierId] = useState<number | null>(null);
  const [imageId, setImageId] = useState<number | null>(null);
  const [name, setName] = useState(params.get('name') ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [addingKey, setAddingKey] = useState(false);

  const groups = useMemo(() => tiers.data?.tiers ?? [], [tiers.data]);
  const options = useMemo(() => groups.flatMap((g) => (g.options ?? []).map((o) => ({ group: g, option: o }))), [groups]);
  const available = (o?: TierCard) => o?.state === 'AVAILABLE';

  // First choice, once: the one in the link (?tier=), the suggested one, else the first that can start now.
  // Once the page has a choice the user's clicks rule, also a tier whose choices are all in use.
  const [initialized, setInitialized] = useState(false);
  useEffect(() => {
    if (initialized || options.length === 0) return;
    setInitialized(true);
    const wanted = Number(params.get('tier'));
    const pick =
      options.find((x) => x.option.id === wanted && available(x.option)) ??
      options.find((x) => x.option.id === tiers.data?.defaultTierId && available(x.option)) ??
      options.find((x) => available(x.option));
    if (pick) {
      setGroupId(pick.group.id ?? null);
      setTierId(pick.option.id ?? null);
    } else if (groupId === null && groups[0]) {
      setGroupId(groups[0].id ?? null);
    }
  }, [options, groups, initialized, groupId, params, tiers.data?.defaultTierId]);
  useEffect(() => {
    if (imageId === null && images.data?.length) setImageId((images.data.find((i) => i.isDefault) ?? images.data[0]).id ?? null);
  }, [images.data, imageId]);

  const group = groups.find((g) => g.id === groupId);
  const tier = options.find((x) => x.option.id === tierId)?.option;
  const wanted = options.find((x) => x.option.id === Number(params.get('tier')))?.option;
  const freeOthers = options.filter((x) => available(x.option) && x.option.id !== tierId);
  const anyAvailable = options.some((x) => available(x.option));
  const anyFull = options.some((x) => x.option.state === 'FULL');
  const noCapacity = errorCode(error) === 'NO_CAPACITY';
  const nameError = checkInstanceName(name);
  const sshUser = name ? `${me?.studentNo}-${name}` : me?.studentNo ?? '';
  const existingHome = useMemo(() => homes.data?.find((h) => h.name === sshUser), [homes.data, sshUser]);
  const noKeys = (me?.sshKeyCount ?? 0) === 0;
  // With notebooks on, an instance is usable in the browser without any SSH key: a missing key is a hint, not a block
  const notebooks = !!config.data?.notebooksEnabled;
  const keyBlocks = noKeys && !notebooks;

  const chooseGroup = (g: InstanceTierCard) => {
    setGroupId(g.id ?? null);
    // Keep the memory choice inside the tier: the first that can start now, else none
    const first = (g.options ?? []).find(available);
    setTierId(first?.id ?? null);
    setError(null);
  };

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
        description={t('Choose an instance tier (how fast the graphics card is), then how much GPU memory you need. The instance starts on a GPU server of that tier with room for it.')}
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

        <Card title={t('1. Instance tier')}>
          {groups.length === 0 ? (
            <Alert tone="info">{t('No instance tiers are offered right now. GPU servers may be under maintenance.')}</Alert>
          ) : (
            <div className="choices" role="radiogroup" aria-label={t('Instance tier')}>
              {groups.map((g) => (
                <GroupChoice key={g.id} group={g} selected={g.id === groupId} onSelect={() => chooseGroup(g)} />
              ))}
            </div>
          )}
          {!anyAvailable && options.length > 0 && (
            <div style={{ marginTop: 12 }}>
              {anyFull ? (
                <Alert tone="warn" title={t('Everything is in use right now')}>
                  {t('Room frees up when other instances stop. This page updates by itself; try again in a few minutes.')}
                </Alert>
              ) : (
                <Alert tone="warn" title={t('No GPU server is available right now')}>
                  {t('The GPU servers are offline or under maintenance. Your home and its files are kept. This page updates by itself; try again later.')}
                </Alert>
              )}
            </div>
          )}
        </Card>

        {group && (
          <Card title={t('2. GPU memory')}>
            <div className="choices compact" role="radiogroup" aria-label={t('GPU memory')}>
              {(group.options ?? []).map((o) => (
                <OptionChoice key={o.id} option={o} selected={o.id === tierId} onSelect={() => { setTierId(o.id ?? null); setError(null); }} />
              ))}
            </div>
            {wanted && !available(wanted) && tierId !== wanted.id && (
              <div style={{ marginTop: 12 }}>
                <Alert tone="info">
                  {tier
                    ? t('{wanted} cannot start right now, so {chosen} is selected. Your home works with any choice.', { wanted: tierLabel(wanted.name), chosen: tierLabel(tier.name) })
                    : t('{wanted} cannot start right now.', { wanted: tierLabel(wanted.name) })}
                </Alert>
              </div>
            )}
            {tier && <OptionDetail option={tier} />}
            <p className="small muted" style={{ marginTop: 12 }}>
              {t('The GPU memory is a hard limit: a program that asks for more gets an ordinary “CUDA out of memory” error and keeps running. On a shared card the speed depends on what the neighbours run; a whole card is yours alone.')}
            </p>
          </Card>
        )}

        {(images.data?.length ?? 0) > 1 && (
          <Card title={t('3. Software image')}>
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

        <Card title={(images.data?.length ?? 0) > 1 ? t('4. Name and home') : t('3. Name and home')}>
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
                <div className="row" style={{ flexWrap: 'wrap' }}>
                  <TierName name={tier.name} color={tier.color} />
                  {tier.hint?.model && (
                    <>
                      <span>·</span>
                      <span className="muted">{hintText(t, tier)}</span>
                    </>
                  )}
                  <span>·</span>
                  <span>{t('{disk} home', { disk: fmt.gb(tier.diskQuotaGb) })}</span>
                  <span>·</span>
                  <b>{fmt.creditsPerHour(tier.creditPerHour)}</b>
                </div>
              ) : (
                <span className="muted">{t('Choose a tier and GPU memory')}</span>
              )}
              <div className="small muted">
                {t('You will connect with')} <span className="mono">ssh {sshUser}@{config.data?.accessHost ?? '…'}</span>
              </div>
            </div>
            <div className="row">
              <Link to="/instances" className="btn">
                {t('Cancel')}
              </Link>
              <button type="submit" className="btn btn-primary btn-lg" disabled={busy || !tier || !!nameError || keyBlocks || !available(tier) || !!existingHome?.inUse}>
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
                  {noCapacity && <FreeChoices choices={freeOthers.map((x) => x.option)} onPick={(id) => { pickOption(id); setError(null); }} />}
                </div>
              </Alert>
            </div>
          ) : tier && !available(tier) && freeOthers.length > 0 ? (
            <div style={{ marginTop: 12 }}>
              <Alert tone="info">
                <FreeChoices choices={freeOthers.map((x) => x.option)} onPick={pickOption} />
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

  function pickOption(id: number) {
    const found = options.find((x) => x.option.id === id);
    if (!found) return;
    setGroupId(found.group.id ?? null);
    setTierId(id);
  }
}

type T = ReturnType<typeof useT>;

/** "≈ RTX 3060 · shared card" or "≈ 2 × RTX A6000 · whole cards" */
function hintText(t: T, o: TierCard) {
  const card = gpuShortName(o.hint?.model);
  const cards = o.hint?.cards ?? 1;
  if (o.kind === 'WHOLE') {
    return cards > 1 ? t('≈ {n} × {card} · whole cards', { n: cards, card }) : t('≈ {card} · whole card', { card });
  }
  return t('≈ {card} · shared card', { card });
}

/** "6 GB" or "2 × 48 GB": the menu label of a choice inside its tier */
function vramLabel(o: TierCard) {
  // No-break spaces keep "12 GB" and "2 × 48 GB" on one line
  return (o.cardCount ?? 1) > 1 ? `${o.cardCount}\u00a0×\u00a0${o.vramGib}\u00a0GB` : `${o.vramGib}\u00a0GB`;
}

function stateText(t: T, state?: string) {
  return state === 'FULL' ? t('In use right now') : state === 'UNAVAILABLE' ? t('No server for this yet') : '';
}

/** Points at choices that can start now, one click each. */
function FreeChoices({ choices, onPick }: { choices: TierCard[]; onPick: (id: number) => void }) {
  const t = useT();
  if (choices.length === 0) return <span>{t('Nothing else can start right now. Try again in a few minutes.')}</span>;
  return (
    <div className="row" style={{ flexWrap: 'wrap' }}>
      <span>{t('Free now:')}</span>
      {choices.slice(0, 6).map((x) => (
        <button key={x.id} type="button" className="btn btn-sm" onClick={() => x.id && onPick(x.id)}>
          <TierName name={x.name} color={x.color} />
        </button>
      ))}
    </div>
  );
}

function GroupChoice({ group, selected, onSelect }: { group: InstanceTierCard; selected: boolean; onSelect: () => void }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const disabled = group.state === 'UNAVAILABLE';
  const opts = group.options ?? [];
  const cheapest = opts.filter((o) => o.state !== 'UNAVAILABLE').map((o) => Number(o.creditPerHour ?? 0));
  const cards = [...new Set(opts.filter((o) => o.hint?.model).map((o) => gpuShortName(o.hint?.model)))];
  return (
    <button type="button" className="choice" role="radio" aria-checked={selected} aria-disabled={disabled} disabled={disabled} onClick={onSelect}>
      <div className="row-between">
        <b style={{ fontSize: 16 }}>{tierLabel(group.name)}</b>
        {group.state === 'FULL' && <span className="badge warn" style={{ height: 20 }}>{t('In use')}</span>}
        {disabled && <span className="badge neutral" style={{ height: 20 }}>{t('Not available')}</span>}
      </div>
      {group.description && <div className="small muted">{t(group.description)}</div>}
      <div className="specs">
        <span>{t('GPU memory')}</span>
        <b>{opts.map(vramLabel).join(' · ')}</b>
        {cards.length > 0 && (
          <>
            <span>{t('Cards')}</span>
            <b>{cards.join(', ')}</b>
          </>
        )}
        <span>{t('Price')}</span>
        <b>{cheapest.length ? t('from {price}', { price: fmt.creditsPerHour(Math.min(...cheapest), true) }) : t('{n} credits per GB-hour', { n: Number(group.creditPerGibHour ?? 0) })}</b>
      </div>
      {disabled && <div className="small muted">{t('No GPU server of this tier yet')}</div>}
    </button>
  );
}

function OptionChoice({ option, selected, onSelect }: { option: TierCard; selected: boolean; onSelect: () => void }) {
  const t = useT();
  const disabled = option.state !== 'AVAILABLE';
  return (
    <button type="button" className="choice" role="radio" aria-checked={selected} aria-disabled={disabled} disabled={disabled} onClick={onSelect}>
      <div className="row-between">
        <span className="big">{vramLabel(option)}</span>
        {option.practice && <span className="badge accent" style={{ height: 20 }}>{t('Course')}</span>}
      </div>
      <div className="small muted">{option.hint?.model ? hintText(t, option) : option.kind === 'WHOLE' ? t('Whole card') : t('Shared card')}</div>
      <div className="row-between small">
        <b>{fmt.creditsPerHour(option.creditPerHour, true)}</b>
        {disabled && <span style={{ color: option.state === 'FULL' ? 'var(--warn)' : 'var(--text-muted)', fontWeight: 600 }}>{stateText(t, option.state)}</span>}
      </div>
    </button>
  );
}

/** What the chosen memory means: the card, sharing, time limit, home */
function OptionDetail({ option }: { option: TierCard }) {
  const t = useT();
  const whole = option.kind === 'WHOLE';
  return (
    <div className="option-detail small" style={{ marginTop: 12 }}>
      <div className="specs">
        <span>{t('Card')}</span>
        <b>{option.hint?.model ? hintText(t, option) : '—'}</b>
        <span>{t('GPU memory')}</span>
        <b>{whole ? t('All of the card’s memory') : t('{mem}, a hard limit', { mem: fmt.mib(option.usableMib) })}</b>
        <span>{t('Run time')}</span>
        <b>{option.runTimeLimitHours ? t('Up to {h} h at a time (shared card)', { h: option.runTimeLimitHours }) : t('No limit')}</b>
        <span>{t('Home')}</span>
        <b>{fmt.gb(option.diskQuotaGb)}</b>
        <span>{t('Price')}</span>
        <b>{fmt.creditsPerHour(option.creditPerHour)}</b>
      </div>
    </div>
  );
}

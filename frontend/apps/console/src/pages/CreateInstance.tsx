import { useEffect, useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { KeyRound, Upload } from 'lucide-react';
import {
  Alert,
  ApiError,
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
  creditsLeft,
  outOfCredits,
  gpuShortName,
  type ImageSummary,
  type InstanceDetail,
  type InstanceTierCard,
  type TierCard,
  useAuth,
  useT,
  useTierLabel,
  OsLogo,
} from '@caps/shared';
import { NoCreditsNotice } from '../credits';
import { labBlock, labPays } from '../lab';
import { keyExpired, useConfig, useCredits, useHomes, useImages, useInstances, useMyLab, useRefreshInstances, useSshKeys, useTiers } from '../queries';
import { CreateKeyDialog, ImportKeyDialog } from '../keys';
import { openHelp } from '../help';

// Create instance, laid out as the AWS launch page: cards in order (name, software image, instance tier,
// GPU memory, SSH key), each with one line and an "Info" link, and a summary with the button beside them.
// Tier and memory are 정상원's 11-30 model: pick a tier (compute class), then the GPU memory from its menu;
// the likely card is shown in grey ("≈ RTX 3060"). What cannot start now stays visible, greyed, with a label.
export function CreateInstancePage() {
  const t = useT();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { me } = useAuth();
  const tiers = useTiers();
  const images = useImages();
  const config = useConfig();
  const homes = useHomes();
  const keys = useSshKeys();
  const credits = useCredits();
  const refresh = useRefreshInstances();
  const myLab = useMyLab();
  const latest = useInstances('latest');

  const [groupId, setGroupId] = useState<number | null>(null);
  const [tierId, setTierId] = useState<number | null>(null);
  const [imageId, setImageId] = useState<number | null>(null);
  const [name, setName] = useState(params.get('name') ?? '');
  const [noKey, setNoKey] = useState(false);
  const [payerPick, setPayerPick] = useState<'LAB' | 'PERSONAL' | null>(null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [keyDialog, setKeyDialog] = useState<'create' | 'import' | null>(null);

  const groups = useMemo(() => tiers.data?.tiers ?? [], [tiers.data]);
  const options = useMemo(() => groups.flatMap((g) => (g.options ?? []).map((o) => ({ group: g, option: o }))), [groups]);
  const available = (o?: TierCard) => o?.state === 'AVAILABLE';

  // First choice, once: the one in the link (?tier=), the suggested one, else the first that can start now.
  // After that the user's clicks rule.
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
    } else if (groups[0]) {
      setGroupId(groups[0].id ?? null);
    }
  }, [options, groups, initialized, params, tiers.data?.defaultTierId]);
  useEffect(() => {
    if (imageId === null && images.data?.length) setImageId((images.data.find((i) => i.isDefault) ?? images.data[0]).id ?? null);
  }, [images.data, imageId]);

  const group = groups.find((g) => g.id === groupId);
  const tier = options.find((x) => x.option.id === tierId)?.option;
  const image = images.data?.find((i) => i.id === imageId);
  // Distributions in the order of the list (the default image's first); each has up to two images: with the default packages, or the operating system only
  // (An image without the fields, from a backend that predates them, is its own distribution and has the packages.)
  const osOf = (i: ImageSummary) => i.osName || i.name || '';
  const hasPackages = (i?: ImageSummary) => i?.packages !== false;
  // The default image's distribution first, then by family (Ubuntu, Debian, Red Hat), newer versions first
  const distributions = useMemo(() => {
    const list = images.data ?? [];
    const first = list.find((i) => i.isDefault);
    const family = (i: ImageSummary) => { const k = ['UBUNTU', 'DEBIAN', 'RHEL'].indexOf(i.osFamily ?? ''); return k < 0 ? 3 : k; };
    const sorted = [...list].sort((a, b) => family(a) - family(b) || osOf(b).localeCompare(osOf(a), undefined, { numeric: true }));
    return [...new Set([...(first ? [first] : []), ...sorted].map(osOf))];
  }, [images.data]);
  const imageOf = (os: string, packages: boolean) => (images.data ?? []).find((i) => osOf(i) === os && hasPackages(i) === packages);
  const chooseOs = (os: string) => setImageId((imageOf(os, hasPackages(image)) ?? imageOf(os, true) ?? imageOf(os, false))?.id ?? null);
  const anyAvailable = options.some((x) => available(x.option));
  const nameError = checkInstanceName(name);
  const sshUser = name ? `${me?.studentNo}-${name}` : me?.studentNo ?? '';
  const myHomes = homes.data ?? [];
  const existingHome = myHomes.find((h) => h.name === sshUser);
  const registered = (keys.data ?? []).filter((k) => !keyExpired(k));
  const hasKey = registered.length > 0;
  // With browser tools an instance can be used without SSH, so "no key" is a choice; without them a key is needed
  const browserTools = !!config.data?.notebooksEnabled && image?.packages !== false;
  const keyMissing = !hasKey && !(browserTools && noKey);
  // Which credits the instance uses (a member of a lab that has credits chooses; otherwise there is nothing to choose).
  // The lab is the default. A name used before keeps what was chosen for it. While the lab cannot pay (used up for the
  // week), the user's own credits are used for this run only, and the choice for the instance stays the lab.
  const pays = labPays(myLab.data);
  const block = labBlock(myLab.data);
  const setBefore = (latest.data?.content ?? []).find((x) => x.sshUsername === sshUser)?.payPersonal ? 'PERSONAL' : 'LAB';
  const chosen = payerPick ?? setBefore;
  const payer = !pays ? null : chosen === 'LAB' && block ? 'PERSONAL' : chosen;
  const payerOnce = pays && chosen === 'LAB' && !!block;

  const chooseGroup = (g: InstanceTierCard) => {
    setGroupId(g.id ?? null);
    setTierId((g.options ?? []).find(available)?.id ?? null);
    setError(null);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    // No credits: say so before asking for anything else (a key, a name). The balance is read again first,
    // because an administrator may have granted credits since the page loaded
    if (payer !== 'LAB' && outOfCredits(credits.data) && outOfCredits((await credits.refetch()).data)) {
      setError(new ApiError(409, 'INSUFFICIENT_CREDIT', ''));
      return;
    }
    setTried(true);
    if (!tier || !available(tier) || nameError || keyMissing || existingHome?.inUse) {
      // Show the user where the form stopped
      requestAnimationFrame(() => document.querySelector('.field-error, .field .error')?.scrollIntoView({ block: 'center', behavior: 'smooth' }));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const created = await api.post<InstanceDetail>('/api/v1/instances', { tierId, imageId, name: name || null, ...(payer ? { payer, payerOnce } : {}) });
      refresh();
      navigate(`/instances/${created.id}`);
    } catch (err) {
      setError(err);
      if (errorCode(err) === 'NO_CAPACITY' || errorCode(err) === 'SERVER_MAINTENANCE') tiers.refetch();
      if (errorCode(err) === 'LAB_CREDIT_UNAVAILABLE') myLab.refetch();
    } finally {
      setBusy(false);
    }
  };

  if (tiers.isLoading || images.isLoading) return <Loading />;

  const prefix = `${me?.studentNo ?? ''}-`;
  const otherNames = myHomes.map((h) => h.name ?? '').filter((n) => n.startsWith(prefix)).map((n) => n.slice(prefix.length));

  return (
    <>
      <form onSubmit={submit} noValidate>
        <PageHeader crumbs={[{ to: '/instances', label: t('Instances') }]} current={t('Create instance')} title={t('Create instance')} />
        {/* Said before the form is filled in. Create answers with the same reason beside the button, and the backend
            refuses the request in any case (409 INSUFFICIENT_CREDIT) */}
        <NoCreditsNotice spaced />
        <div className="launch">
          <div className="stack">
            <ErrorAlert error={tiers.error} />

            <Section title={t('Name')}>
              <Field label={t('Name')} htmlFor="inst-name" error={nameError ?? (existingHome?.inUse ? t('An instance with this name is active. Choose another name.') : undefined)} help={t('Optional. Each name has its own home.')}>
                <div className="input-group" style={{ maxWidth: 420 }}>
                  <span className="addon">{prefix}</span>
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
              {otherNames.length > 0 && (
                <div className="row small" style={{ marginTop: 10 }}>
                  <span className="muted">{t('Your names:')}</span>
                  <button type="button" className="btn btn-sm" aria-pressed={name === ''} onClick={() => setName('')}>
                    {me?.studentNo}
                  </button>
                  {otherNames.map((n) => (
                    <button key={n} type="button" className="btn btn-sm" aria-pressed={name === n} onClick={() => setName(n)}>
                      {prefix}
                      {n}
                    </button>
                  ))}
                </div>
              )}
            </Section>

            <Section title={t('Software image')} intro={t('The operating system and software the instance starts with.')}>
              {params.get('image') === 'gone' && (
                <div style={{ marginBottom: 12 }}>
                  <Alert tone="warn">{t('The software image this instance used is no longer offered. Choose another one.')}</Alert>
                </div>
              )}
              <div className="choices compact tiles" role="radiogroup" aria-label={t('Operating system')}>
                {distributions.map((os) => (
                  <button key={os} type="button" className="choice" role="radio" aria-checked={!!image && osOf(image) === os} onClick={() => chooseOs(os)}>
                    <span className="row" style={{ gap: 2 }}>
                      <OsLogo name={os} size={20} />
                      <b>{os}</b>
                    </span>
                  </button>
                ))}
              </div>
              {image && (
                <div className="stack-sm" role="radiogroup" aria-label={t('Packages')} style={{ marginTop: 14 }}>
                  <PackageChoice image={imageOf(osOf(image), true)} selected={hasPackages(image)} title={t('Default packages')} fallback={t('Python, PyTorch and JupyterLab')} onSelect={setImageId} />
                  <PackageChoice image={imageOf(osOf(image), false)} selected={!hasPackages(image)} title={t('Operating system only')} fallback={t('Python and development tools. No JupyterLab.')} onSelect={setImageId} />
                </div>
              )}
            </Section>

            <Section title={t('Instance tier')} intro={t('The class of graphics card the instance runs on.')}>
              {groups.length === 0 ? (
                <Alert tone="info">{t('No instance tiers are offered right now.')}</Alert>
              ) : (
                <div className="choices" role="radiogroup" aria-label={t('Instance tier')}>
                  {groups.map((g) => (
                    <GroupChoice key={g.id} group={g} selected={g.id === groupId} onSelect={() => chooseGroup(g)} />
                  ))}
                </div>
              )}
              {!anyAvailable && options.length > 0 && (
                <div style={{ marginTop: 12 }}>
                  <Alert tone="warn">{t('Nothing can start right now. This page updates by itself.')}</Alert>
                </div>
              )}
            </Section>

            {group && (
              <Section title={t('GPU memory')} intro={t('How much GPU memory the instance can use.')}>
                <div className="choices compact" role="radiogroup" aria-label={t('GPU memory')}>
                  {(group.options ?? []).map((o) => (
                    <OptionChoice key={o.id} option={o} selected={o.id === tierId} onSelect={() => { setTierId(o.id ?? null); setError(null); }} />
                  ))}
                </div>
                {tried && !tier && <div className="field-error" role="alert">{t('Choose a GPU memory size.')}</div>}
              </Section>
            )}

            {pays && (
              <Section title={t('Credits to use')} intro={t('Which credits the instance uses while it runs. You can change this later in the settings of the instance.')}>
                <div className="choices compact" role="radiogroup" aria-label={t('Credits to use')}>
                  <button type="button" className="choice" role="radio" aria-checked={payer === 'LAB'} aria-disabled={!!block} disabled={!!block} onClick={() => setPayerPick('LAB')}>
                    <span className="big">{t('Lab credits')}</span>
                    <div className="small">{myLab.data?.lab?.name}</div>
                    <div className="small" style={{ color: block ? 'var(--warn)' : 'var(--text-muted)', fontWeight: block ? 600 : 400 }}>
                      {block === 'lab' ? t('Used up for this week') : block === 'limit' ? t('Your weekly limit is used up') : t('{n} left this week', { n: fmt.credits(myLab.data?.myAvailable) })}
                    </div>
                  </button>
                  <button type="button" className="choice" role="radio" aria-checked={payer === 'PERSONAL'} onClick={() => setPayerPick('PERSONAL')}>
                    <span className="big">{t('My credits')}</span>
                    <div className="small muted">{t('{n} left', { n: fmt.credits(creditsLeft(credits.data) ?? 0) })}</div>
                  </button>
                </div>
                {payerOnce && (
                  <p className="small muted" style={{ marginTop: 10 }}>
                    {t('This run uses your own credits. The lab credits are available again on {date}, and the instance uses them from the next start after that.', { date: fmt.date(myLab.data?.resetsOn) })}
                  </p>
                )}
              </Section>
            )}

            <Section title={t('SSH key (login)')} intro={t('SSH logins to the instance use a key, not a password.')}>
              {hasKey ? (
                <div className="row-between">
                  <div>
                    <div className="small muted">{t('Your keys')}</div>
                    <b>{registered.map((k) => k.name).join(', ')}</b>
                  </div>
                  <KeyButtons onOpen={setKeyDialog} />
                </div>
              ) : (
                <div className="stack-sm">
                  <KeyButtons onOpen={setKeyDialog} primary />
                  {browserTools && (
                    <label className="check" style={{ marginTop: 6 }}>
                      <input type="checkbox" checked={noKey} onChange={(e) => setNoKey(e.target.checked)} />
                      <span>{t('Proceed without an SSH key (JupyterLab in the web browser only)')}</span>
                    </label>
                  )}
                  {tried && keyMissing && <div className="field-error" role="alert">{t('Create or import an SSH key.')}</div>}
                </div>
              )}
            </Section>
          </div>

          <aside className="launch-summary card" aria-label={t('Summary')}>
            <div className="card-header">
              <h2>{t('Summary')}</h2>
            </div>
            <div className="card-body stack">
              <dl className="summary-list">
                <dt>{t('Name')}</dt>
                <dd className="mono">{sshUser}</dd>
                <dt>{t('Software image')}</dt>
                <dd>{image ? <><OsLogo name={image.osName ?? image.name} size={16} />{imageLabel(image)}</> : '—'}</dd>
                <dt>{t('Instance tier')}</dt>
                <dd>{tier ? <TierName name={tier.name} color={tier.color} /> : <span className="muted">—</span>}</dd>
                <dt>{t('GPU')}</dt>
                <dd>{tier ? <ShareText option={tier} /> : '—'}</dd>
                <dt>{t('Run time')}</dt>
                <dd>{tier ? (tier.runTimeLimitHours ? t('Up to {h} hours at a time', { h: tier.runTimeLimitHours }) : t('No limit')) : '—'}</dd>
                <dt>{t('Home')}</dt>
                <dd>
                  {tier ? fmt.gb(tier.diskQuotaGb) : '—'}
                  {existingHome && <span className="muted"> · {t('{used} used', { used: fmt.gpuMem(existingHome.usedMib) })}</span>}
                </dd>
                <dt>{t('SSH key')}</dt>
                <dd>{hasKey ? registered.map((k) => k.name).join(', ') : t('None')}</dd>
                {payer && (
                  <>
                    <dt>{t('Credits to use')}</dt>
                    <dd>{payer === 'LAB' ? t('Lab credits ({lab})', { lab: myLab.data?.lab?.name ?? '' }) : t('My credits')}</dd>
                  </>
                )}
                <dt>{t('Price')}</dt>
                <dd>
                  <b>{tier ? fmt.creditsPerHour(tier.creditPerHour) : '—'}</b>
                </dd>
              </dl>
              {error ? <Alert tone="danger">{errorMessage(error)}</Alert> : null}
              <div className="row" style={{ justifyContent: 'flex-end' }}>
                <Link to="/instances" className="btn">
                  {t('Cancel')}
                </Link>
                <button type="submit" className="btn btn-primary" disabled={busy}>
                  {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
                  {t('Create instance')}
                </button>
              </div>
            </div>
          </aside>
        </div>
      </form>
      {keyDialog === 'create' && <CreateKeyDialog onClose={() => setKeyDialog(null)} />}
      {keyDialog === 'import' && <ImportKeyDialog onClose={() => setKeyDialog(null)} />}
    </>
  );
}

/** "Ubuntu 24.04 · PyTorch 2.13 + JupyterLab", or just "Debian 12" for an image without the default packages */
export function imageLabel(image: { name?: string; osName?: string; packages?: boolean }) {
  if (!image.osName) return image.name ?? '—';
  return image.packages === false ? image.osName : `${image.osName} · ${image.name ?? ''}`;
}

function PackageChoice({ image, selected, title, fallback, onSelect }: { image?: ImageSummary; selected: boolean; title: string; fallback: string; onSelect: (id: number | null) => void }) {
  const t = useT();
  return (
    <label className={`check option-check${image ? '' : ' disabled'}`}>
      <input type="radio" name="image-packages" checked={selected && !!image} disabled={!image} onChange={() => image && onSelect(image.id ?? null)} />
      <span>
        <b>{title}</b>
        {!image && <span className="badge neutral" style={{ height: 20, marginLeft: 8 }}>{t('Not available')}</span>}
        <span className="small muted" style={{ display: 'block' }}>{image?.libraries || fallback}</span>
      </span>
    </label>
  );
}

/** A card of the form: title, an "Info" link that opens the help for this page, one line, then the fields. */
function Section({ title, intro, children }: { title: string; intro?: string; children: ReactNode }) {
  const t = useT();
  return (
    <section className="card">
      <div className="card-header">
        <h2>
          {title}{' '}
          <button type="button" className="link-btn info-link" onClick={openHelp}>
            {t('Info')}
          </button>
        </h2>
      </div>
      <div className="card-body">
        {intro && <p className="muted" style={{ marginBottom: 14 }}>{intro}</p>}
        {children}
      </div>
    </section>
  );
}

function KeyButtons({ onOpen, primary }: { onOpen: (d: 'create' | 'import') => void; primary?: boolean }) {
  const t = useT();
  return (
    <span className="row">
      <button type="button" className={`btn btn-sm${primary ? ' btn-primary' : ''}`} onClick={() => onOpen('create')}>
        <KeyRound size={14} aria-hidden="true" />
        {t('Create SSH key')}
      </button>
      <button type="button" className="btn btn-sm" onClick={() => onOpen('import')}>
        <Upload size={14} aria-hidden="true" />
        {t('Import public key')}
      </button>
    </span>
  );
}

type T = ReturnType<typeof useT>;

/** "6 GB" or "2 × 48 GB": the menu label of a choice inside its tier */
function vramLabel(o: TierCard) {
  // No-break spaces keep "12 GB" and "2 × 48 GB" on one line
  return (o.cardCount ?? 1) > 1 ? `${o.cardCount} × ${o.vramGib} GB` : `${o.vramGib} GB`;
}

/** "Shared GPU", "1 GPU", "2 GPUs" */
function shareLabel(t: T, o: TierCard) {
  const cards = o.cardCount ?? 1;
  return o.kind === 'WHOLE' ? (cards > 1 ? t('{n} GPUs', { n: cards }) : t('1 GPU')) : t('Shared GPU');
}

/** The card the choice is likely to land on, in grey: "≈ RTX 3060" (정상원 11-30) */
function ShareText({ option }: { option: TierCard }) {
  const t = useT();
  const model = gpuShortName(option.hint?.model);
  return (
    <>
      {shareLabel(t, option)}
      {model && <span className="muted"> · ≈ {model}</span>}
    </>
  );
}

function GroupChoice({ group, selected, onSelect }: { group: InstanceTierCard; selected: boolean; onSelect: () => void }) {
  const t = useT();
  const tierLabel = useTierLabel();
  const disabled = group.state === 'UNAVAILABLE';
  const opts = group.options ?? [];
  const prices = opts.filter((o) => o.state !== 'UNAVAILABLE').map((o) => Number(o.creditPerHour ?? 0));
  const cards = [...new Set(opts.filter((o) => o.hint?.model).map((o) => gpuShortName(o.hint?.model)))];
  return (
    <button type="button" className="choice" role="radio" aria-checked={selected} aria-disabled={disabled} disabled={disabled} onClick={onSelect}>
      <div className="row-between">
        <b style={{ fontSize: 16 }}>{tierLabel(group.name)}</b>
        {group.state === 'FULL' && <span className="badge warn" style={{ height: 20 }}>{t('All in use')}</span>}
        {group.state === 'MAINTENANCE' && <span className="badge info" style={{ height: 20 }}>{t('Server maintenance')}</span>}
        {disabled && <span className="badge neutral" style={{ height: 20 }}>{t('Not available')}</span>}
      </div>
      {group.description && <div className="small muted">{t(group.description)}</div>}
      <div className="specs">
        {cards.length > 0 && (
          <>
            <span>{t('GPU')}</span>
            <b>{cards.join(', ')}</b>
          </>
        )}
        <span>{t('GPU memory')}</span>
        <b>{opts.map(vramLabel).join(' · ')}</b>
        {prices.length > 0 && (
          <>
            <span>{t('Price')}</span>
            <b>{t('from {price}', { price: fmt.creditsPerHour(Math.min(...prices), true) })}</b>
          </>
        )}
      </div>
    </button>
  );
}

function OptionChoice({ option, selected, onSelect }: { option: TierCard; selected: boolean; onSelect: () => void }) {
  const t = useT();
  const disabled = option.state !== 'AVAILABLE';
  const model = gpuShortName(option.hint?.model);
  return (
    <button type="button" className="choice" role="radio" aria-checked={selected} aria-disabled={disabled} disabled={disabled} onClick={onSelect}>
      <span className="big">{vramLabel(option)}</span>
      <div className="small">
        {shareLabel(t, option)}
        {option.runTimeLimitHours ? <span className="muted"> · {t('up to {h} h', { h: option.runTimeLimitHours })}</span> : null}
      </div>
      {model && <div className="small subtle">≈ {model}</div>}
      <div className="small">
        <b>{fmt.creditsPerHour(option.creditPerHour, true)}</b>
      </div>
      <div className="small" style={{ color: option.state === 'FULL' ? 'var(--warn)' : 'var(--text-muted)', fontWeight: disabled ? 600 : 400 }}>
        {option.state === 'AVAILABLE'
          ? t('Available now: {n}', { n: option.room ?? 0 })
          : option.state === 'FULL'
            ? t('All in use')
            : option.state === 'MAINTENANCE'
              ? t('Server maintenance')
              : t('Not available')}
      </div>
    </button>
  );
}

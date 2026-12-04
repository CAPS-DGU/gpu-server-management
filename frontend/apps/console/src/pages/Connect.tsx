import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { BookOpen, ExternalLink, KeyRound, LineChart, Play } from 'lucide-react';
import { Alert, Card, CopyBox, CopyValue, ErrorAlert, Loading, PageHeader, Summary, Tabs, errorMessage, fmt, isActive, useT, useToast } from '@caps/shared';
import { useImageOffered, useInstance, useSshKeys, useSshTarget } from '../queries';
import { useStartAsking } from '../lab';
import { InstanceStatusBadge } from './Instances';
import { savedSystemToRestore, useOpenNotebook } from './InstanceDetail';
import { CreateKeyDialog, ImportKeyDialog } from '../keys';
import { openHelp } from '../help';

type Tab = 'browser' | 'ssh' | 'vscode';

// Connect to instance: its own page with tabs, as the AWS console has it (web browser | SSH client),
// plus VS Code. The SSH tab is the one place with numbered steps.
export function ConnectPage() {
  const t = useT();
  const { id } = useParams();
  const instance = useInstance(Number(id));
  const target = useSshTarget(instance.data?.settings?.sshKeyIds);
  const keys = useSshKeys();
  const notebook = useOpenNotebook(Number(id));
  const start = useStartAsking();
  const offered = useImageOffered();
  const navigate = useNavigate();
  const toast = useToast();
  const [tab, setTab] = useState<Tab>('ssh');
  const [keyDialog, setKeyDialog] = useState<'create' | 'import' | null>(null);

  if (instance.isLoading) return <Loading />;
  const i = instance.data;
  const crumbs = [
    { to: '/instances', label: t('Instances') },
    { to: `/instances/${id}`, label: <span className="mono">{i?.sshUsername ?? id}</span> },
  ];
  if (instance.error || !i)
    return (
      <>
        <PageHeader crumbs={crumbs} current={t('Connect')} title={t('Connect to instance')} />
        <ErrorAlert error={instance.error} />
      </>
    );

  const host = target.host;
  const user = i.sshUsername ?? '';
  const registered = target.registered;
  // A key made in this browser was saved as a file: name it in the commands
  const mine = target.keyFile ? { file: target.keyFile } : undefined;
  const ssh = target.command(user);
  const alias = `dgu-gpu${i.name ? `-${i.name}` : ''}`;
  const entry = `Host ${alias}\n  HostName ${host}\n  User ${user}${mine ? `\n  IdentityFile ~/.ssh/${mine.file}` : ''}`;
  const browserTools = !!i.connection?.jupyterUrl;
  const starting = i.status === 'REQUESTED' || i.status === 'PROVISIONING';
  // Start is offered here only when it starts what the user sees: same name, same home (not after the home was deleted)
  const canStart = !isActive(i.status) && !!i.settings;
  // The same start as on the instance page; the user stays on the connect page, now of the new run
  const doStart = async () => {
    const imageId = i.settings?.imageId ?? i.image?.id;
    if (!offered(imageId)) return navigate(`/instances/new?tier=${i.tier?.id ?? ''}&name=${i.name ?? ''}&image=gone`);
    try {
      const created = await start.run({ name: i.name, tierId: i.tier?.id, imageId });
      if (created) navigate(`/instances/${created.id}/connect`);
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    }
  };

  return (
    <>
      <PageHeader crumbs={crumbs} current={t('Connect')} title={t('Connect to instance')} description={browserTools || i.status !== 'RUNNING' ? t('Use a web browser, or an SSH client on your computer.') : t('Use an SSH client or VS Code on your computer.')} />
      <div className="stack">
        <Card>
          <Summary
            items={[
              { label: t('Instance'), value: <CopyValue text={user} label={t('User name')} /> },
              { label: t('Status'), value: <InstanceStatusBadge status={i.status} /> },
            ]}
          />
        </Card>

        {starting ? (
          <Alert tone="info" title={t('The instance is starting')}>
            {t('The ways to connect appear here when it is running.')}
            {savedSystemToRestore(i) > 0 &&
              ' ' + t('The saved system disk ({size}) is restored first, so this takes longer than usual.', { size: fmt.gpuMem(savedSystemToRestore(i) / 1048576) })}
          </Alert>
        ) : i.status !== 'RUNNING' ? (
          <Alert
            tone="warn"
            title={t('The instance is not running')}
            action={
              <span className="row">
                <Link to={`/instances/${i.id}`} className="btn btn-sm">
                  {t('Open instance')}
                </Link>
                {canStart && (
                  <button type="button" className="btn btn-sm btn-primary" onClick={doStart} disabled={start.isPending}>
                    {start.isPending ? <span className="spinner" style={{ width: 13, height: 13 }} aria-hidden="true" /> : <Play size={13} aria-hidden="true" />}
                    {t('Start')}
                  </button>
                )}
              </span>
            }
          >
            {canStart ? t('Start it to connect.') : undefined}
          </Alert>
        ) : (
          <>
            <Tabs
              label={t('Ways to connect')}
              value={tab}
              onChange={setTab}
              tabs={[
                { id: 'ssh', label: t('SSH client') },
                { id: 'vscode', label: 'VS Code' },
                { id: 'browser', label: t('Web browser') },
              ]}
            />

            {tab === 'ssh' && (
              <div className="stack" role="tabpanel" id="panel-ssh" aria-labelledby="tab-ssh">
                <Card title={t('SSH details')}>
                  <Summary
                    items={[
                      { label: t('SSH keys'), value: registered.length ? registered.map((k) => k.name).join(', ') : t('None') },
                      { label: t('Address'), value: <CopyValue text={host} label={t('Address')} /> },
                      { label: t('User name'), value: <CopyValue text={user} label={t('User name')} /> },
                    ]}
                  />
                </Card>
                {!keys.isLoading && target.chosenGone && (
                  <Alert tone="warn" title={t('No SSH key can connect to this instance')} action={<Link to={`/instances/${i.id}`} className="btn btn-sm">{t('Open instance')}</Link>}>
                    {t('None of the chosen keys can be used any more. Choose again.')}
                  </Alert>
                )}
                {!keys.isLoading && !target.chosenGone && registered.length === 0 && (
                  <Alert
                    tone="warn"
                    title={target.expiredOnly ? t('All of your SSH keys have expired') : t('No SSH key is registered')}
                    action={
                      <span className="row">
                        <button type="button" className="btn btn-sm" onClick={() => setKeyDialog('import')}>
                          {t('Import public key')}
                        </button>
                        <button type="button" className="btn btn-sm btn-primary" onClick={() => setKeyDialog('create')}>
                          <KeyRound size={14} aria-hidden="true" />
                          {t('Create SSH key')}
                        </button>
                      </span>
                    }
                  >
                    {t('Add a key to connect with SSH.')}
                  </Alert>
                )}
                <Card title={t('How to connect')}>
                  <ol className="steps-plain">
                    <li>{mine ? t('Open a terminal in the folder where the private key file is.') : t('Open a terminal.')}</li>
                    <li>
                      {mine
                        ? t('Make the private key file readable only by you (macOS, Linux).')
                        : t('If you have not used the private key file before, make it readable only by you (macOS, Linux).')}
                      <CopyBox text={mine ? `chmod 400 "${mine.file}"` : `chmod 400 <${t('private key file')}>`} label={t('Command')} />
                    </li>
                    <li>
                      {t('Connect.')}
                      <CopyBox text={ssh} label={t('SSH command')} />
                    </li>
                  </ol>
                  <p className="small" style={{ marginTop: 14 }}>
                    <button type="button" className="link-btn" onClick={openHelp}>
                      {t('Trouble connecting?')}
                    </button>
                  </p>
                </Card>
              </div>
            )}

            {tab === 'vscode' && (
              <div role="tabpanel" id="panel-vscode" aria-labelledby="tab-vscode">
                <Card title={t('How to connect')}>
                  <ol className="steps-plain">
                    <li>
                      {t('Add this host to the file ~/.ssh/config on your computer.')}
                      <CopyBox text={entry} multiline label={t('SSH config entry')} />
                    </li>
                    <li>{t('In VS Code, open the Command Palette (F1), run “Remote-SSH: Connect to Host…” and choose the host ({alias}).', { alias })}</li>
                  </ol>
                </Card>
              </div>
            )}

            {tab === 'browser' && (
              <div role="tabpanel" id="panel-browser" aria-labelledby="tab-browser">
                <Card>
                  {browserTools ? (
                    <>
                      <div className="option-row">
                        <div>
                          <div className="title">JupyterLab</div>
                          <div className="small muted">{t('Notebooks, a terminal and a file browser, in a new tab.')}</div>
                        </div>
                        <button type="button" className="btn btn-primary" onClick={() => notebook.open('lab')} disabled={notebook.busy !== null}>
                          <BookOpen size={15} aria-hidden="true" />
                          {t('Open JupyterLab')}
                          <ExternalLink size={13} aria-hidden="true" />
                        </button>
                      </div>
                      <div className="option-row">
                        <div className="grow stack-sm">
                          <div>
                            <div className="title">TensorBoard</div>
                            <div className="small muted">{t('Start it in the instance, then open it.')}</div>
                          </div>
                          <CopyBox text="tensorboard --logdir runs" label={t('Command')} />
                        </div>
                        <button type="button" className="btn" onClick={() => notebook.open('tensorboard')} disabled={notebook.busy !== null}>
                          <LineChart size={15} aria-hidden="true" />
                          {t('Open TensorBoard')}
                          <ExternalLink size={13} aria-hidden="true" />
                        </button>
                      </div>
                    </>
                  ) : (
                    <p className="muted">
                      {i.image?.packages === false ? (
                        t('This instance’s software image has no JupyterLab. To work in a web browser, start an instance with the default packages.')
                      ) : i.settings?.jupyter === false ? (
                        <>
                          {t('JupyterLab is turned off in this instance’s settings. To work in a web browser, turn it on and start the instance again.')}{' '}
                          <Link to={`/instances/${i.id}`}>{t('Open instance')}</Link>
                        </>
                      ) : (
                        t('This instance has no tools for the web browser.')
                      )}
                    </p>
                  )}
                </Card>
              </div>
            )}
          </>
        )}
      </div>
      {start.dialog}
      {keyDialog === 'create' && <CreateKeyDialog onClose={() => setKeyDialog(null)} />}
      {keyDialog === 'import' && <ImportKeyDialog onClose={() => setKeyDialog(null)} />}
    </>
  );
}

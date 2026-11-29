// Step-by-step instructions written per operating system. Each instruction exists once and is used on the
// SSH keys page, the instance page and in the help panel. Commands are copyable; nothing is a screenshot.
import { Link } from 'react-router-dom';
import { CopyBox, OsTabs, type Os, useT } from '@caps/shared';

/** Where the user types commands, in their words. */
function terminalName(os: Os, t: (s: string) => string) {
  return os === 'windows'
    ? t('Open PowerShell: press the Windows key, type “PowerShell”, press Enter.')
    : os === 'macos'
      ? t('Open Terminal: press ⌘ Space, type “Terminal”, press Enter.')
      : t('Open a terminal (Ctrl+Alt+T on most desktops).');
}

/** Create an SSH key and copy its public half. */
export function KeyGuide() {
  const t = useT();
  return (
    <OsTabs>
      {(os) => (
        <ol className="steps">
          <li>
            <span>{terminalName(os, t)}</span>
          </li>
          <li>
            <div className="stack-sm">
              <span>{t('Create a key. Press Enter at every question to accept the defaults (a passphrase is optional).')}</span>
              <CopyBox text="ssh-keygen -t ed25519" />
              {os === 'windows' && (
                <p className="small muted">
                  {t('If PowerShell says “ssh-keygen is not recognized”, install the OpenSSH client: Settings → System → Optional features → Add a feature → OpenSSH Client. Then open a new PowerShell window.')}
                </p>
              )}
              <p className="small muted">{t('If it says the key already exists, you already have one: answer “n” and use it.')}</p>
            </div>
          </li>
          <li>
            <div className="stack-sm">
              <span>{os === 'linux' ? t('Show the public key and copy the whole line:') : t('Copy the public key to the clipboard:')}</span>
              <CopyBox
                text={
                  os === 'windows'
                    ? 'Get-Content $env:USERPROFILE\\.ssh\\id_ed25519.pub | Set-Clipboard'
                    : os === 'macos'
                      ? 'pbcopy < ~/.ssh/id_ed25519.pub'
                      : 'cat ~/.ssh/id_ed25519.pub'
                }
              />
            </div>
          </li>
          <li>
            <span>
              {t('Paste it into “Add SSH key”. It is one line starting with ssh-ed25519.')}{' '}
              <b>{t('Never share the file without .pub: that is your private key.')}</b>
            </span>
          </li>
        </ol>
      )}
    </OsTabs>
  );
}

/** Use the instance from VS Code and copy files, per OS. */
export function ToolsGuide({ user, host }: { user: string; host: string }) {
  const t = useT();
  const alias = `gpu-${user}`;
  const entry = `Host ${alias}\n  HostName ${host}\n  User ${user}\n  IdentityFile ~/.ssh/id_ed25519`;
  return (
    <OsTabs>
      {(os) => (
        <div className="grid-2">
          <div className="stack-sm">
            <div className="label" style={{ fontWeight: 600 }}>{t('VS Code (Remote-SSH)')}</div>
            <p className="small muted">{t('1. Open your SSH config file:')}</p>
            <CopyBox text={os === 'windows' ? 'notepad $env:USERPROFILE\\.ssh\\config' : os === 'macos' ? 'touch ~/.ssh/config && open -e ~/.ssh/config' : 'nano ~/.ssh/config'} />
            <p className="small muted">{t('2. Add these lines and save:')}</p>
            <CopyBox text={entry} multiline label={t('SSH config entry')} />
            <p className="small muted">{t('3. In VS Code install “Remote - SSH”, press F1, choose “Remote-SSH: Connect to Host…” and pick “{alias}”. The same name works in a terminal: ssh {alias}', { alias })}</p>
          </div>
          <div className="stack-sm">
            <div className="label" style={{ fontWeight: 600 }}>{t('Copy files')}</div>
            <p className="small muted">{t('From your computer to the instance (run on your computer):')}</p>
            <CopyBox text={os === 'windows' ? `scp -r .\\project ${user}@${host}:~/` : `rsync -av ./project/ ${user}@${host}:~/project/`} />
            <p className="small muted">{t('From the instance back to your computer:')}</p>
            <CopyBox text={os === 'windows' ? `scp ${user}@${host}:~/results.csv .` : `rsync -av ${user}@${host}:~/results/ ./results/`} />
            {os === 'windows' && <p className="small muted">{t('Windows has scp but not rsync. For many files, the JupyterLab file browser (upload and download) is easier.')}</p>}
          </div>
        </div>
      )}
    </OsTabs>
  );
}

/** The SSH errors people actually hit, and what to do. */
export function SshTroubleshooting({ host }: { host: string }) {
  const t = useT();
  return (
    <div>
      <details className="faq">
        <summary>Permission denied (publickey)</summary>
        <div>
          <p>{t('The server did not accept any of your keys. Check, in this order:')}</p>
          <ol style={{ margin: 0, paddingLeft: 18 }}>
            <li>
              {t('The public key of this computer is registered:')} <Link to="/ssh-keys">{t('SSH keys')}</Link>. {t('Changes apply within a few seconds.')}
            </li>
            <li>{t('The user name is exact: your student ID, plus “-name” for a named instance. Copy the command from the instance page.')}</li>
            <li>{t('Your key is in the default place (~/.ssh/id_ed25519). If it is elsewhere, add -i with its path:')}</li>
          </ol>
          <CopyBox text={`ssh -i ~/.ssh/my_key ${'<user>'}@${host}`} />
        </div>
      </details>
      <details className="faq">
        <summary>REMOTE HOST IDENTIFICATION HAS CHANGED / Host key verification failed</summary>
        <div>
          <p>{t('Your computer remembers an older key for {host}. Remove the old entry and connect again; you will be asked to trust the host once more:', { host })}</p>
          <CopyBox text={`ssh-keygen -R ${host}`} />
        </div>
      </details>
      <details className="faq">
        <summary>Connection timed out</summary>
        <div>
          <p>{t('Some networks block SSH (port 22), for example some public Wi-Fi. Try another network, or use JupyterLab in the browser, which works wherever the web works.')}</p>
        </div>
      </details>
      <details className="faq">
        <summary>{t('The connection closes right after I log in')}</summary>
        <div>
          <p>{t('The instance may have stopped. Check its status on the Instances page; a stopped instance has to be launched again (your files are kept).')}</p>
        </div>
      </details>
    </div>
  );
}

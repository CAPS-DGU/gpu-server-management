// Help content that carries commands: making a key on one's own computer, and the SSH errors people meet.
// Commands differ by operating system only where they really differ (copying the key, file permissions).
import { CopyBox, OsTabs, useT } from '@caps/shared';

/** Create an SSH key on your own computer and copy its public half. */
export function KeyGuide() {
  const t = useT();
  return (
    <OsTabs>
      {(os) => (
        <ol className="steps-plain">
          <li>
            {t('Create a key in a terminal.')}
            <CopyBox text="ssh-keygen -t ed25519" label={t('Command')} />
          </li>
          <li>
            {t('Copy the public key, then import it on the SSH keys page.')}
            <CopyBox
              label={t('Command')}
              text={os === 'windows' ? 'Get-Content $env:USERPROFILE\\.ssh\\id_ed25519.pub | Set-Clipboard' : os === 'macos' ? 'pbcopy < ~/.ssh/id_ed25519.pub' : 'cat ~/.ssh/id_ed25519.pub'}
            />
          </li>
        </ol>
      )}
    </OsTabs>
  );
}

/** Each entry is headed by the text the terminal prints, left in English so it can be matched. */
export function Troubleshooting({ user, host }: { user: string; host: string }) {
  const t = useT();
  return (
    <div>
      <details className="faq">
        <summary>Permission denied (publickey)</summary>
        <div>
          <p>{t('The server accepted none of your keys. Check that the key is on the SSH keys page and that the user name is exact, then name the private key file:')}</p>
          <CopyBox text={`ssh -i <private key file> ${user}@${host}`} label={t('Command')} />
        </div>
      </details>
      <details className="faq">
        <summary>WARNING: UNPROTECTED PRIVATE KEY FILE!</summary>
        <div>
          <p>{t('Other users of your computer can read the private key file. Restrict it:')}</p>
          <OsTabs>
            {(os) => <CopyBox label={t('Command')} text={os === 'windows' ? 'icacls <private key file> /inheritance:r /grant:r "$($env:USERNAME):(R)"' : 'chmod 400 <private key file>'} />}
          </OsTabs>
        </div>
      </details>
      <details className="faq">
        <summary>{`${user}@${host}'s password:`}</summary>
        <div>
          <p>{t('SSH found no key to use and asks for a password. There are no passwords here: name the private key file with ssh -i.')}</p>
        </div>
      </details>
      <details className="faq">
        <summary>REMOTE HOST IDENTIFICATION HAS CHANGED!</summary>
        <div>
          <p>{t('Your computer remembers an older key for this address. Remove it and connect again:')}</p>
          <CopyBox text={`ssh-keygen -R ${host}`} label={t('Command')} />
        </div>
      </details>
      <details className="faq">
        <summary>Connection timed out</summary>
        <div>
          <p>{t('Some networks block SSH (port 22). Try another network, or use JupyterLab in the web browser.')}</p>
        </div>
      </details>
      <details className="faq">
        <summary>CUDA out of memory</summary>
        <div>
          <p>{t('The program asked for more GPU memory than the instance has. Lower the batch size, or start the instance with more GPU memory.')}</p>
        </div>
      </details>
    </div>
  );
}

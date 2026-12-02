// The "?" help panel: what the current page is for, the usual tasks, and the usual problems.
// Written for someone who has never used a cloud console; links go to the page that does the task.
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { CircleHelp } from 'lucide-react';
import { Drawer, useT } from '@caps/shared';
import { useConfig } from './queries';
import { KeyGuide, SshTroubleshooting } from './guides';

type Topic = { title: string; body: ReactNode };

function useTopic(): Topic {
  const t = useT();
  const { pathname } = useLocation();
  const config = useConfig();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';

  if (pathname === '/instances/new') {
    return {
      title: t('Creating an instance'),
      body: (
        <>
          <section>
            <h3>{t('Which tier and how much memory?')}</h3>
            <p>{t('The tier says how fast the graphics card is (Mini is the oldest, Heavy the largest data-centre cards). The GPU memory is reserved for you: pick it by your model — the weights, the activations of one batch and the optimizer state must fit. If you get “CUDA out of memory”, lower the batch size or choose more memory next time. A shared card runs a few hours at a time; a whole card has no limit.')}</p>
            <p>{t('Choices marked “Course” are for classes. If a choice is in use, the page shows which ones can start now.')}</p>
          </section>
          <section>
            <h3>{t('Name and home')}</h3>
            <p>{t('Leave the name empty for your everyday instance. A name gives a second, separate instance with its own home, e.g. one per project.')}</p>
          </section>
          <section>
            <h3>{t('What happens next')}</h3>
            <p>{t('The instance usually starts in 10–20 seconds. Open it in the browser with JupyterLab, or connect with SSH.')}</p>
          </section>
        </>
      ),
    };
  }
  if (/^\/instances\/\d+(\/connect)?$/.test(pathname)) {
    return {
      title: t('Using your instance'),
      body: (
        <>
          <section>
            <h3>{t('Two ways in')}</h3>
            <p>{t('JupyterLab opens in the browser: notebooks, a terminal and a file browser, nothing to install. SSH and VS Code are for working from your own computer. Both reach the same instance and the same files.')}</p>
          </section>
          <section>
            <h3>{t('GPU memory “in use”')}</h3>
            <p>{t('Shows how much of your share your programs hold right now. Reaching the limit is not an error of the platform: the program that asks for more gets “CUDA out of memory” and you can retry with a smaller batch.')}</p>
          </section>
          <section>
            <h3>{t('When you are done')}</h3>
            <p>{t('Stop the instance. Charging stops and the GPU share goes to someone else. Files in your home stay; launch again with the same name to continue.')}</p>
          </section>
          <section>
            <h3>{t('SSH problems')}</h3>
            <SshTroubleshooting host={host} />
          </section>
        </>
      ),
    };
  }
  if (pathname.startsWith('/instances')) {
    return {
      title: t('Instances'),
      body: (
        <>
          <section>
            <h3>{t('What is an instance?')}</h3>
            <p>{t('Your own Linux environment on one of the department’s GPU servers, with a fixed share of a GPU’s memory and your own home folder. It runs until you stop it.')}</p>
          </section>
          <section>
            <h3>{t('Status')}</h3>
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              <li><b>{t('Requested / Starting')}</b> — {t('waiting for room on a GPU server, then starting; usually seconds.')}</li>
              <li><b>{t('Running')}</b> — {t('ready; open it or connect.')}</li>
              <li><b>{t('Stopped')}</b> — {t('the GPU is released; files in the home are kept.')}</li>
              <li><b>{t('Failed / Lost')}</b> — {t('it ended unexpectedly; the instance page says why. Files saved in the home are kept.')}</li>
            </ul>
          </section>
          <section>
            <h3>{t('First time?')}</h3>
            <p>
              <Link to="/getting-started">{t('Getting started')}</Link> {t('walks through it in five steps.')}
            </p>
          </section>
        </>
      ),
    };
  }
  if (pathname === '/ssh-keys') {
    return {
      title: t('SSH keys'),
      body: (
        <>
          <section>
            <h3>{t('Why a key?')}</h3>
            <p>{t('SSH logins use a key pair instead of a password: the private half stays on your computer, the public half (.pub) is registered here. You need it only for SSH and VS Code; JupyterLab in the browser works without it.')}</p>
          </section>
          <section>
            <h3>{t('Create a key')}</h3>
            <KeyGuide />
          </section>
          <section>
            <h3>{t('Several computers')}</h3>
            <p>{t('Register the public key of each computer you use. Remove a key when you stop using that computer; logins with it stop within seconds.')}</p>
          </section>
        </>
      ),
    };
  }
  if (pathname === '/homes') {
    return {
      title: t('Storage'),
      body: (
        <>
          <section>
            <h3>{t('Your homes')}</h3>
            <p>{t('Every instance name has a home folder on the department’s storage. It survives stopping and follows the name to any GPU server. Only the home is kept: /tmp and anything outside it are discarded when an instance stops.')}</p>
          </section>
          <section>
            <h3>{t('Keeping and deleting')}</h3>
            <p>{t('A home that has not been used for a long time is deleted (the page shows when). Copy what you need to your computer before that, or delete homes you no longer need.')}</p>
          </section>
          <section>
            <h3>{t('Shared datasets')}</h3>
            <p>{t('Datasets the department provides are at /datasets in every instance, read-only. No need to copy them into your home.')}</p>
          </section>
        </>
      ),
    };
  }
  if (pathname === '/credits') {
    return {
      title: t('Credits'),
      body: (
        <>
          <section>
            <h3>{t('How credits work')}</h3>
            <p>{t('A running instance uses credits every hour at the price of its choice. Stopped instances use nothing. Administrators grant credits, for example to everyone in a course or a lab.')}</p>
          </section>
          <section>
            <h3>{t('Below zero')}</h3>
            <p>{t('If the balance goes below zero, usage is still recorded. Depending on the settings, new instances may need a positive balance; ask your instructor or administrator for credits.')}</p>
          </section>
        </>
      ),
    };
  }
  return {
    title: t('Help'),
    body: (
      <section>
        <p>
          {t('New here?')} <Link to="/getting-started">{t('Getting started')}</Link> {t('walks through it in five steps.')}
        </p>
      </section>
    ),
  };
}

function HelpContent() {
  const t = useT();
  const topic = useTopic();
  return (
    <>
      <p className="small muted">{topic.title}</p>
      {topic.body}
      <section className="small muted" style={{ borderTop: '1px solid var(--border)', paddingTop: 12 }}>
        {t('Still stuck? Tell your instructor or an administrator the instance name and the time it happened; they can see what the GPU server recorded.')}
        <div style={{ marginTop: 6 }}>
          {t('Shortcut: press')} <kbd>?</kbd> {t('anywhere to open this help.')}
        </div>
      </section>
    </>
  );
}

/** Opens the help panel from anywhere on a page (e.g. a "Trouble connecting?" link). */
export function openHelp() {
  window.dispatchEvent(new Event('caps:help'));
}

/** The "?" button for the top bar; the ? key opens the same panel (not while typing). */
export function HelpButton() {
  const t = useT();
  const [open, setOpen] = useState(false);
  const close = useCallback(() => setOpen(false), []);
  const { pathname } = useLocation();
  useEffect(() => setOpen(false), [pathname]);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement | null;
      const typing = el && (el.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName));
      if (e.key === '?' && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) {
        e.preventDefault();
        setOpen(true);
      }
    };
    const onOpen = () => setOpen(true);
    document.addEventListener('keydown', onKey);
    window.addEventListener('caps:help', onOpen);
    return () => {
      document.removeEventListener('keydown', onKey);
      window.removeEventListener('caps:help', onOpen);
    };
  }, []);
  return (
    <>
      <button type="button" className="btn btn-ghost btn-icon" onClick={() => setOpen(true)} aria-label={t('Help for this page')} title={t('Help (?)')}>
        <CircleHelp size={18} aria-hidden="true" />
      </button>
      {open && (
        <Drawer title={t('Help')} onClose={close}>
          <HelpContent />
        </Drawer>
      )}
    </>
  );
}

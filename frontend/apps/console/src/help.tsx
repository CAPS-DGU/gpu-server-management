// The "?" help panel: short definitions for the page in front of the user, then troubleshooting headed by the
// exact text a terminal prints, then where to ask. Explanations live here, not on the pages (the pages' "Info"
// links open this panel), as the AWS console keeps them behind "Info".
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { CircleHelp } from 'lucide-react';
import { CopyBox, Drawer, useAuth, useT } from '@caps/shared';
import { useConfig } from './queries';
import { KeyGuide, Troubleshooting } from './guides';

type Topic = { title: string; body: ReactNode; troubleshooting?: boolean };

function Term({ name, children }: { name: string; children: ReactNode }) {
  return (
    <section>
      <h3>{name}</h3>
      <div className="stack-sm">{children}</div>
    </section>
  );
}

function useTopic(): Topic {
  const t = useT();
  const { pathname } = useLocation();
  const { me } = useAuth();
  const config = useConfig();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  const user = me?.studentNo ?? '';

  if (pathname === '/instances/new') {
    return {
      title: t('Create instance'),
      body: (
        <>
          <Term name={t('Instance tier')}>
            <p>{t('The class of graphics card. Mini is the lowest and Heavy the highest.')}</p>
          </Term>
          <Term name={t('Shared GPU')}>
            <p>{t('One GPU is shared with other instances. You can use GPU memory up to the size you chose, and the speed depends on what the other instances run.')}</p>
          </Term>
          <Term name={t('1 GPU, 2 GPUs')}>
            <p>{t('The GPUs are yours alone.')}</p>
          </Term>
          <Term name={t('Run-time limit')}>
            <p>{t('Some choices stop automatically after a set run time; the time is shown on the choice. You are notified before it stops, files in your home (~) are kept, and you can start the instance again.')}</p>
          </Term>
          <Term name={t('Name')}>
            <p>{t('Each name has its own home. A new name starts with an empty home; a name you used before continues with its files.')}</p>
          </Term>
          <Term name={t('SSH key (login)')}>
            <p>{t('SSH logins use a key. Create one here (the private key file is downloaded once), or import the public key of a key you already have. A key works on all of your instances.')}</p>
          </Term>
        </>
      ),
    };
  }
  if (/^\/instances\/\d+(\/connect)?$/.test(pathname)) {
    return {
      title: t('Instance'),
      troubleshooting: true,
      body: (
        <>
          <Term name={t('Files')}>
            <p>{t('Only your home (~) is kept when the instance stops. Install Python packages with pip install --user so that they stay.')}</p>
          </Term>
          <Term name={t('Copy files')}>
            <CopyBox text={`scp -r ./project ${user}@${host}:~/`} label={t('Command')} />
            <CopyBox text={`scp ${user}@${host}:~/results.csv .`} label={t('Command')} />
          </Term>
          <Term name={t('Port forwarding')}>
            <CopyBox text={`ssh -L 8080:localhost:8080 ${user}@${host}`} label={t('Command')} />
          </Term>
        </>
      ),
    };
  }
  if (pathname.startsWith('/instances')) {
    return {
      title: t('Instances'),
      troubleshooting: true,
      body: (
        <>
          <Term name={t('Status')}>
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              <li><b>{t('Pending')}</b>, <b>{t('Starting')}</b>: {t('waiting for a GPU, then starting.')}</li>
              <li><b>{t('Running')}</b>: {t('ready to connect.')}</li>
              <li><b>{t('Stopped')}</b>: {t('the GPU is released; the home is kept.')}</li>
              <li><b>{t('Failed')}</b>, <b>{t('Lost contact')}</b>: {t('it ended by itself; the instance page shows the reason.')}</li>
            </ul>
          </Term>
          <Term name={t('Start')}>
            <p>{t('Starts a stopped instance again with the same name, home and option.')}</p>
          </Term>
        </>
      ),
    };
  }
  if (pathname === '/ssh-keys') {
    return {
      title: t('SSH keys'),
      troubleshooting: true,
      body: (
        <>
          <Term name={t('Create SSH key')}>
            <p>{t('The key pair is made in your browser. The private key is saved as a file on your computer, once, and is not sent to the server.')}</p>
          </Term>
          <Term name={t('Import public key')}>
            <p>{t('For a key you already have: choose its .pub file or paste its contents.')}</p>
          </Term>
          <Term name={t('Create a key on your computer')}>
            <KeyGuide />
          </Term>
        </>
      ),
    };
  }
  if (pathname === '/homes') {
    return {
      title: t('Storage'),
      body: (
        <>
          <Term name={t('Home')}>
            <p>{t('Each instance name has a home at ~. It is kept when the instance stops, and deleted after 90 days without use.')}</p>
          </Term>
          <Term name={t('Datasets')}>
            <p>{t('Shared datasets are at /datasets in every instance, read-only.')}</p>
          </Term>
        </>
      ),
    };
  }
  if (pathname.startsWith('/lab')) {
    return {
      title: t('Lab'),
      body: (
        <>
          <Term name={t('Lab credits')}>
            <p>{t('Credits the members of a lab share. An administrator sets the amount; it refills every Monday, and unused credits are not carried over.')}</p>
            <p>{t('An instance uses either the lab credits or your own, as set for the instance. When the lab credits run out, instances running on them are stopped; files in homes (~) are kept.')}</p>
          </Term>
          <Term name={t('Lab head')}>
            <p>{t('Invites members by student ID, removes members, sets how much of the lab credits each member may use in a week, and can hand the role over to another member. An administrator appoints the head.')}</p>
          </Term>
          <Term name={t('Weekly limit')}>
            <p>{t('The most lab credits one member may use in a week. At the limit, the instances that member runs on the lab credits are stopped.')}</p>
          </Term>
        </>
      ),
    };
  }
  if (pathname.startsWith('/credits')) {
    return {
      title: t('Credits'),
      body: (
        <>
          <Term name={t('Credits')}>
            <p>{t('A running instance uses credits at the price of its option. A stopped instance uses none.')}</p>
          </Term>
          <Term name={t('Weekly credits')}>
            <p>{t('Credits granted for a class or project. They are used first and refill every Monday.')}</p>
          </Term>
          <Term name={t('GPU-hours')}>
            <p>{t('One GPU for one hour is one GPU-hour. A shared GPU counts by its share.')}</p>
          </Term>
        </>
      ),
    };
  }
  return {
    title: t('Help'),
    troubleshooting: true,
    body: (
      <section>
        <p>
          <Link to="/getting-started">{t('Getting started')}</Link>
        </p>
      </section>
    ),
  };
}

function HelpContent() {
  const t = useT();
  const topic = useTopic();
  const { me } = useAuth();
  const config = useConfig();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  return (
    <>
      <p className="small muted">{topic.title}</p>
      {topic.body}
      {topic.troubleshooting && (
        <section>
          <h3>{t('Troubleshooting')}</h3>
          <Troubleshooting user={me?.studentNo ?? ''} host={host} />
        </section>
      )}
      <section className="small muted" style={{ borderTop: '1px solid var(--border)', paddingTop: 12 }}>
        <p>{t('Not solved? Tell an administrator the instance name and the time.')}</p>
        <p>{t('Contact: {contact}', { contact: config.data?.supportContact || t('[to be announced]') })}</p>
        <p>
          <Link to="/status">{t('Service status')}</Link>
        </p>
      </section>
    </>
  );
}

/** Opens the help panel from anywhere on a page (an "Info" link, "Trouble connecting?"). */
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
      <button type="button" className="btn btn-ghost btn-icon" onClick={() => setOpen(true)} aria-label={t('Help')} title={t('Help')}>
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

import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { KeyRound, Plug, Server } from 'lucide-react';
import { PageHeader, useAuth, useT } from '@caps/shared';
import { NoCreditsNotice } from '../credits';
import { useInstances } from '../queries';

// The first page of an account with no instance yet, and the first item of the menu: a welcome line and
// three cards, each with a title, one or two sentences and one button (AWS Lightsail's "Getting started").
export function GettingStartedPage() {
  const t = useT();
  const { me } = useAuth();
  const instances = useInstances('latest');
  const running = (instances.data?.content ?? []).find((i) => i.status === 'RUNNING');
  const hasKey = (me?.sshKeyCount ?? 0) > 0;
  return (
    <>
      <PageHeader title={t('Getting started')} description={t('Run your code on the department’s GPU servers: create an instance, then connect with SSH or JupyterLab.')} />
      <div className="stack">
        <NoCreditsNotice />
        <StartCard
          icon={<Server size={22} />}
          title={t('Create an instance')}
          text={t('Choose an instance tier and the GPU memory you need. An instance usually starts within 20 seconds.')}
          action={
            <Link to="/instances/new" className="btn btn-primary">
              {t('Create instance')}
            </Link>
          }
        />
        <StartCard
          icon={<KeyRound size={22} />}
          title={t('Set up an SSH key')}
          text={hasKey ? t('SSH logins use a key. Your keys work on all of your instances.') : t('SSH logins use a key. Create one here, or import the public key of a key you already have.')}
          action={
            <Link to="/ssh-keys" className="btn">
              {t('SSH keys')}
            </Link>
          }
        />
        <StartCard
          icon={<Plug size={22} />}
          title={t('Connect to an instance')}
          text={t('Use an SSH client or VS Code on your computer, or open JupyterLab in the web browser.')}
          action={
            <Link to={running ? `/instances/${running.id}/connect` : '/instances'} className="btn">
              {running ? t('Connect') : t('Instances')}
            </Link>
          }
        />
      </div>
    </>
  );
}

function StartCard({ icon, title, text, action }: { icon: ReactNode; title: string; text: string; action: ReactNode }) {
  return (
    <section className="card start-card">
      <div className="start-icon" aria-hidden="true">{icon}</div>
      <div className="grow">
        <h2>{title}</h2>
        <p className="muted">{text}</p>
      </div>
      <div>{action}</div>
    </section>
  );
}

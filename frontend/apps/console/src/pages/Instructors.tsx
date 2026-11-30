// For instructors and teaching assistants: what the platform gives a class, what to send to the administrators,
// what students do, and what happens at the end of the semester. Capacity is shown from live numbers, honestly:
// a class of 40 cannot all run at once on today's servers.
import { Link } from 'react-router-dom';
import { Card, PageHeader, useServiceStatus, useT } from '@caps/shared';
import { useConfig, useTiers } from '../queries';

export function InstructorsPage() {
  const t = useT();
  const config = useConfig();
  const tiers = useTiers();
  const status = useServiceStatus();
  // Course instances that fit right now: per tier, the room of its smallest course choice (choices share the cards' memory)
  const seats = (tiers.data?.tiers ?? []).reduce(
    (n, g) => n + Math.max(0, ...(g.options ?? []).filter((o) => o.practice).map((o) => o.room ?? 0)),
    0,
  );
  const servers = status.data?.servers?.total ?? 0;
  const online = status.data?.servers?.online ?? 0;
  const contact = config.data?.supportContact;

  return (
    <>
      <PageHeader
        title={t('Using it in a course')}
        description={t('For instructors and teaching assistants: what the platform gives a class, what to send, and what happens during and after the semester.')}
      />
      <div className="stack">
        <Card title={t('What a class gets')}>
          <ul className="guide-list">
            <li>{t('Monthly credits for every student on your list (a “privilege” of the class), until the end date you choose. They refill on the 1st of each month; students use them before their own credits.')}</li>
            <li>{t('Course choices: small shares of a GPU meant for exercises (Mini and Entry tiers). Students see only course choices.')}</li>
            <li>{t('Freshmen already have accounts from the department; anyone else requests one on the sign-up page.')}</li>
            <li>{t('JupyterLab in the browser, so the first session needs no SSH setup. SSH and VS Code work too.')}</li>
            <li>{t('A usage report for the administrators by class — hours and credits per student — with a CSV for the department.')}</li>
          </ul>
        </Card>

        <Card title={t('Plan around the real capacity')}>
          <p style={{ marginTop: 0 }}>
            {servers === 0
              ? t('No GPU server is open for instances right now.')
              : online < servers
                ? t('Right now {online} of {servers} GPU servers are responding, with room for {seats} course instances between them. When all are running there is more; the Service status page shows the current state.', { online, servers, seats })
                : t('Right now there is room for {seats} course instances on {servers} GPU servers.', { seats, servers })}
          </p>
          <p className="muted" style={{ marginBottom: 0 }}>
            {t('A class larger than that cannot all run at the same time. Plan pairs or turns, keep exercises small, and remind students to stop instances at the end of a session. Ask the administrators early if your sessions need more room.')}
          </p>
        </Card>

        <Card title={t('What to send to the administrators')}>
          <ol className="guide-list">
            <li>{t('Course name and semester, e.g. “Deep Learning 2027-1”.')}</li>
            <li>{t('Number of students and the dates and times of lab sessions.')}</li>
            <li>{t('The class list: an Excel file with student ID and name (the administrators have a template). The file is read on the administrator’s computer; only student IDs and names are stored.')}</li>
            <li>{t('How much GPU memory one exercise needs, and roughly how many hours a month each student will run (to set the monthly credits).')}</li>
            <li>{t('The last day the class needs the credits, usually the end of the semester.')}</li>
          </ol>
          <p className="small muted" style={{ marginBottom: 0 }}>
            {t('Contact: {contact}', { contact: contact || t('[to be announced]') })}
          </p>
        </Card>

        <Card title={t('What students do')}>
          <ol className="guide-list">
            <li>{t('Sign in with their account (freshmen got one from the department; others request one). The class’s monthly credits appear on their Credits page.')}</li>
            <li>
              {t('Create an instance with the course choice and open JupyterLab.')} (<Link to="/getting-started">{t('Getting started')}</Link>)
            </li>
            <li>{t('Stop the instance at the end of the session. Files stay in the home for next time.')}</li>
          </ol>
        </Card>

        <Card title={t('At the end of the semester')}>
          <ul className="guide-list">
            <li>{t('The class’s monthly credits end on the date you gave. The accounts stay, with their files; students who graduate or take a leave become dormant from the department’s lists.')}</li>
            <li>{t('The administrators can give you the course’s usage report (GPU-hours, credits, per student) as a CSV.')}</li>
            <li>
              {t('Each student can print their own usage statement.')} (<Link to="/usage">{t('Usage statement')}</Link>)
            </li>
          </ul>
        </Card>
      </div>
    </>
  );
}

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
  const course = (tiers.data?.tiers ?? []).filter((x) => x.practice);
  const seats = course.reduce((n, x) => n + (x.totalSlots ?? 0), 0);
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
            <li>{t('Students sign up with their student ID and are approved at once from your roster (an Excel or CSV list of student IDs and names). Nobody waits for a manual approval.')}</li>
            <li>{t('Course sizes: small GPU slices meant for exercises. Students see only course sizes.')}</li>
            <li>{t('Starting credits for each student, and an end date for the accounts — usually the last day of the semester.')}</li>
            <li>{t('JupyterLab in the browser, so the first session needs no SSH setup. SSH and VS Code work too.')}</li>
            <li>{t('A class view for the administrators — who signed up, who is running something, hours and credits used — with a CSV for the department.')}</li>
          </ul>
        </Card>

        <Card title={t('Plan around the real capacity')}>
          <p style={{ marginTop: 0 }}>
            {servers === 0
              ? t('No GPU server is open for instances right now.')
              : online < servers
                ? t('Right now {online} of {servers} GPU servers are responding, with {seats} course-size seats between them. When all are running there are more; the Service status page shows the current state.', { online, servers, seats })
                : t('Right now there are {seats} course-size seats on {servers} GPU servers.', { seats, servers })}
          </p>
          <p className="muted" style={{ marginBottom: 0 }}>
            {t('A class larger than that cannot all run at the same time. Plan pairs or turns, keep exercises small, and remind students to stop instances at the end of a session. Ask the administrators early if your sessions need more seats.')}
          </p>
        </Card>

        <Card title={t('What to send to the administrators')}>
          <ol className="guide-list">
            <li>{t('Course name and semester, e.g. “Deep Learning 2027-1”.')}</li>
            <li>{t('Number of students and the dates and times of lab sessions.')}</li>
            <li>{t('The roster: an Excel or CSV file with student ID and name. The file is read on the administrator’s computer; only student IDs and names are stored.')}</li>
            <li>{t('How much GPU memory one exercise needs, and roughly how many hours each student will run in the semester (to set starting credits).')}</li>
            <li>{t('The last day students need access.')}</li>
          </ol>
          <p className="small muted" style={{ marginBottom: 0 }}>
            {contact ? t('Contact: {contact}', { contact }) : t('Send it to the platform administrators.')}
          </p>
        </Card>

        <Card title={t('What students do')}>
          <ol className="guide-list">
            <li>{t('Sign up with the same student ID and name as on the roster — the account is ready at once.')}</li>
            <li>
              {t('Create an instance of the course size and open JupyterLab.')} (<Link to="/getting-started">{t('Getting started')}</Link>)
            </li>
            <li>{t('Stop the instance at the end of the session. Files stay in the home for next time.')}</li>
          </ol>
        </Card>

        <Card title={t('At the end of the semester')}>
          <ul className="guide-list">
            <li>{t('Accounts end on the date you gave. Students are told 14 and 3 days before; afterwards they cannot sign in, and their home is kept for 90 days in case the access is extended.')}</li>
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

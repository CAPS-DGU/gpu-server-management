import { Link } from 'react-router-dom';
import { Card, CopyBox, PageHeader, useAuth, useT } from '@caps/shared';
import { useConfig } from '../queries';

export function GettingStartedPage() {
  const t = useT();
  const { me } = useAuth();
  const config = useConfig();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  const user = me?.studentNo ?? 'student-id';
  return (
    <>
      <PageHeader title={t('Getting started')} description={t('From nothing to a running training job in a few minutes.')} />
      <div className="stack">
        <Card title={t('1. Add your SSH key')}>
          <p>
            {t('Instances accept key logins only.')} <Link to="/ssh-keys">{t('Add the public key of your computer')}</Link>.
          </p>
          {config.data?.notebooksEnabled && (
            <p className="small muted" style={{ marginBottom: 0 }}>
              {t('Only using JupyterLab in the browser? You can skip this step and add a key later for a terminal or VS Code.')}
            </p>
          )}
        </Card>
        <Card title={t('2. Create an instance')}>
          <p>
            {t('Pick an instance tier and the GPU memory your model needs.')} <Link to="/instances/new">{t('Create instance')}</Link>.
          </p>
        </Card>
        <Card title={t('3. Connect')}>
          <div className="stack-sm">
            <p>
              <b>{t('In the browser:')}</b> {t('open the running instance and choose “Open JupyterLab”. Notebooks, a terminal and a file browser, in your home.')}
            </p>
            <p>{t('Or from a terminal, with your SSH key:')}</p>
            <CopyBox text={`ssh ${user}@${host}`} />
            <p className="small muted">{t('A named instance adds its name: ssh {user}-lab3@{host}', { user, host })}</p>
          </div>
        </Card>
        <Card title={t('4. Check the GPU and train')}>
          <div className="stack-sm">
            <CopyBox text={'nvidia-smi\npython3 -c "import torch; print(torch.cuda.get_device_name(0), torch.cuda.mem_get_info())"'} multiline />
            <p className="small muted">{t('PyTorch and CUDA are installed. Install other Python packages into your home with pip install --user.')}</p>
          </div>
        </Card>
        <Card title={t('5. Stop when you are done')}>
          <p>{t('Stopping ends charging and frees the GPU for others. Your home keeps your files for next time.')}</p>
        </Card>
        <p className="small muted" style={{ margin: 0 }}>
          {t('Teaching a course with it?')} <Link to="/instructors">{t('For instructors')}</Link>
        </p>
      </div>
    </>
  );
}

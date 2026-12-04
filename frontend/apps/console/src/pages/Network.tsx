import { Network } from 'lucide-react';
import { Card, EmptyState, PageHeader, useT } from '@caps/shared';

// Placeholder for a network feature (opening an instance's ports to outside access). It is built after the
// university's information office decides which ports may be opened; until then the menu entry says so.
export function NetworkPage() {
  const t = useT();
  return (
    <>
      <PageHeader title={t('Network')} />
      <Card>
        <EmptyState icon={<Network size={24} />} title={t('Coming soon')}>
          {t('Access to an instance\'s ports from outside is being prepared. Until it opens, use SSH port forwarding or JupyterLab.')}
        </EmptyState>
      </Card>
    </>
  );
}

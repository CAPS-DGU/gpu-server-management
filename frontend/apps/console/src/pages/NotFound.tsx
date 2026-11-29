import { Link } from 'react-router-dom';
import { Compass } from 'lucide-react';
import { EmptyState, useT } from '@caps/shared';

export function NotFoundPage() {
  const t = useT();
  return (
    <section className="card">
      <EmptyState
        icon={<Compass size={24} />}
        title={t('Page not found')}
        action={
          <Link to="/instances" className="btn btn-primary">
            {t('Go to instances')}
          </Link>
        }
      >
        {t('The address may be mistyped, or the page has moved.')}
      </EmptyState>
    </section>
  );
}

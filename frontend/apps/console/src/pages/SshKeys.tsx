import { useState } from 'react';
import { KeyRound, Plus, Upload } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Alert, Badge, ConfirmDialog, EmptyState, ErrorAlert, Loading, PageHeader, api, errorMessage, fmt, forgetDownloadedKey, type SshKey, useAuth, useT, useToast } from '@caps/shared';
import { keyDaysLeft, keyExpired, useSshKeyPolicy, useSshKeys } from '../queries';
import { CreateKeyDialog, ImportKeyDialog } from '../keys';

// SSH keys: a list with "create" and "import", as the AWS console's key pairs page.
// A key belongs to the user and works on all of their instances.
// A key can be used for a set number of days (GitLab's "Expires" column and its expiry notices): an expired key
// stays in the list, marked, until the user deletes it; the same key cannot be added again.
const SOON_DAYS = 7;
export function SshKeysPage() {
  const t = useT();
  const keys = useSshKeys();
  const qc = useQueryClient();
  const { reloadMe } = useAuth();
  const toast = useToast();
  const [dialog, setDialog] = useState<'create' | 'import' | null>(null);
  const [removing, setRemoving] = useState<SshKey | null>(null);
  const [busy, setBusy] = useState(false);

  const remove = async () => {
    if (!removing) return;
    setBusy(true);
    try {
      await api.del(`/api/v1/users/me/ssh-keys/${removing.id}`);
      if (removing.name) forgetDownloadedKey(removing.name);
      qc.invalidateQueries({ queryKey: ['ssh-keys'] });
      reloadMe();
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
      setRemoving(null);
    }
  };

  const rows = keys.data ?? [];
  const lifetime = useSshKeyPolicy().data?.lifetimeDays ?? 0;
  const dated = rows.some((k) => k.expiresAt);
  const usable = rows.filter((k) => !keyExpired(k));
  const soonest = usable.map((k) => keyDaysLeft(k)).filter((d): d is number => d !== null && d < SOON_DAYS).sort((a, b) => a - b)[0];
  const createButton = (
    <button type="button" className="btn btn-primary" onClick={() => setDialog('create')}>
      <Plus size={16} aria-hidden="true" />
      {t('Create SSH key')}
    </button>
  );
  return (
    <>
      <PageHeader
        title={t('SSH keys')}
        description={
          t('Keys for logging in to your instances with SSH. Each key works on all of your instances.') +
          (lifetime > 0 ? ' ' + t('A key can be used for {days} days after you add it. After that, add a new one.', { days: lifetime }) : '')
        }
        actions={
          <>
            <button type="button" className="btn" onClick={() => setDialog('import')}>
              <Upload size={15} aria-hidden="true" />
              {t('Import public key')}
            </button>
            {createButton}
          </>
        }
      />
      {rows.length > 0 && usable.length === 0 ? (
        <div style={{ marginBottom: 16 }}>
          <Alert tone="danger" title={t('All of your SSH keys have expired')}>
            {t('You cannot connect with SSH until you add a new key. Create a new key; an expired key cannot be added again.')}
          </Alert>
        </div>
      ) : soonest !== undefined ? (
        <div style={{ marginBottom: 16 }}>
          <Alert tone="warn" title={soonest === 0 ? t('An SSH key expires today') : t('An SSH key expires in {n} days', { n: soonest })}>
            {t('Add a new key before then. The old key stops working when it expires.')}
          </Alert>
        </div>
      ) : null}
      <section className="card">
        {keys.isLoading ? (
          <Loading />
        ) : keys.error ? (
          <div className="card-body">
            <ErrorAlert error={keys.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<KeyRound size={24} />} title={t('No SSH keys')} action={createButton} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Name')}</th>
                  <th>{t('Type')}</th>
                  <th>{t('Fingerprint')}</th>
                  <th>{t('Added')}</th>
                  {dated && <th>{t('Expires')}</th>}
                  <th className="actions">
                    <span className="sr-only">{t('Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((k) => (
                  <tr key={k.id}>
                    <td className="primary-cell" data-label={t('Name')}>
                      {k.name}
                    </td>
                    <td className="mono small" data-label={t('Type')}>
                      {k.keyType}
                    </td>
                    <td className="mono small" data-label={t('Fingerprint')} style={{ overflowWrap: 'anywhere' }}>
                      {k.fingerprint}
                    </td>
                    <td className="nowrap" data-label={t('Added')}>{fmt.date(k.createdAt)}</td>
                    {dated && (
                      <td className="nowrap" data-label={t('Expires')}>
                        <ExpiryCell k={k} />
                      </td>
                    )}
                    <td className="actions">
                      <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setRemoving(k)}>
                        {t('Delete')}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {dialog === 'create' && <CreateKeyDialog onClose={() => setDialog(null)} />}
      {dialog === 'import' && <ImportKeyDialog onClose={() => setDialog(null)} />}
      {removing && (
        <ConfirmDialog title={t('Delete the key “{name}”?', { name: removing.name })} confirmLabel={t('Delete')} danger busy={busy} onConfirm={remove} onClose={() => setRemoving(null)}>
          <p>{keyExpired(removing) ? t('This key has expired and is no longer used.') : t('You can no longer connect with this key.')}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

function ExpiryCell({ k }: { k: SshKey }) {
  const t = useT();
  const days = keyDaysLeft(k);
  if (days === null) return <span className="muted">—</span>;
  if (keyExpired(k)) {
    return (
      <span className="row" style={{ gap: 8 }}>
        <Badge tone="danger">{t('Expired')}</Badge>
        <span className="muted">{fmt.date(k.expiresAt)}</span>
      </span>
    );
  }
  return (
    <span className="row" style={{ gap: 8 }}>
      {fmt.date(k.expiresAt)}
      {days < SOON_DAYS && <Badge tone="warn">{days === 0 ? t('Today') : t('{n} days left', { n: days })}</Badge>}
    </span>
  );
}

import { useState } from 'react';
import { KeyRound, Plus, Upload } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { ConfirmDialog, EmptyState, ErrorAlert, Loading, PageHeader, api, errorMessage, fmt, forgetDownloadedKey, type SshKey, useAuth, useT, useToast } from '@caps/shared';
import { useSshKeys } from '../queries';
import { CreateKeyDialog, ImportKeyDialog } from '../keys';

// SSH keys: a list with "create" and "import", as the AWS console's key pairs page.
// A key belongs to the user and works on all of their instances.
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
        description={t('Keys for logging in to your instances with SSH. Each key works on all of your instances.')}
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
          <p>{t('You can no longer connect with this key.')}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

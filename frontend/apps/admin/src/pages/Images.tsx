import { useState } from 'react';
import { Package, Plus } from 'lucide-react';
import { Alert, Badge, EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, api, fmt, type ImageResponse, useT } from '@caps/shared';
import { useAction } from '../action';
import { useImages } from '../queries';

const DIGEST = /^[^@\s]+@sha256:[0-9a-f]{64}$/;

export function ImagesPage() {
  const t = useT();
  const images = useImages();
  const [editing, setEditing] = useState<ImageResponse | 'new' | null>(null);
  const rows = images.data ?? [];
  return (
    <>
      <PageHeader
        title={t('Images')}
        description={t('Software environments users can start instances from. Each image must be present and calibrated on the GPU servers that should run it.')}
        actions={<button type="button" className="btn btn-primary" onClick={() => setEditing('new')}><Plus size={16} aria-hidden="true" />{t('New image')}</button>}
      />
      <section className="card">
        {images.isLoading ? (
          <Loading />
        ) : images.error ? (
          <div className="card-body"><ErrorAlert error={images.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Package size={24} />} title={t('No images yet')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Image')}</th>
                  <th>{t('Reference')}</th>
                  <th>{t('Libraries')}</th>
                  <th>{t('Instances')}</th>
                  <th>{t('State')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((i) => (
                  <tr key={i.id}>
                    <td data-label={t('Image')}>
                      <b>{i.name}</b> {i.isDefault && <Badge tone="accent" dot={false}>{t('Default')}</Badge>}
                      <div className="small muted">{i.kind === 'DEV' ? t('Development') : t('Runtime')} · {t('built {d}', { d: fmt.date(i.builtAt) })}</div>
                    </td>
                    <td className="mono small" data-label={t('Reference')} style={{ maxWidth: 280, overflowWrap: 'anywhere' }}>{i.reference}</td>
                    <td className="small" data-label={t('Libraries')} style={{ maxWidth: 260 }}>{i.libraries ?? '—'}</td>
                    <td className="num" data-label={t('Instances')}>{i.activeInstances ?? 0}</td>
                    <td data-label={t('State')}>{i.enabled ? <Badge tone="ok">{t('Offered')}</Badge> : <Badge>{t('Hidden')}</Badge>}</td>
                    <td className="actions"><button type="button" className="btn btn-sm" onClick={() => setEditing(i)}>{t('Edit')}</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      {editing && <ImageDialog image={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </>
  );
}

function ImageDialog({ image, onClose }: { image: ImageResponse | null; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const [f, setF] = useState({
    name: image?.name ?? '',
    kind: image?.kind ?? 'RUNTIME',
    reference: image?.reference ?? '',
    libraries: image?.libraries ?? '',
    isDefault: image?.isDefault ?? false,
    enabled: image?.enabled ?? true,
  });
  const refOk = DIGEST.test(f.reference.trim());
  const save = async () => {
    const body = { ...f, name: f.name.trim(), reference: f.reference.trim(), libraries: f.libraries.trim() || null };
    const ok = image
      ? await run(() => api.patch(`/api/v1/admin/images/${image.id}`, body), t('Image saved.'), ['images'])
      : await run(() => api.post('/api/v1/admin/images', body), t('Image added.'), ['images']);
    if (ok !== undefined) onClose();
  };
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) =>
    setF({ ...f, [k]: e.target.type === 'checkbox' ? (e.target as HTMLInputElement).checked : e.target.value });
  return (
    <Modal
      title={image ? t('Edit {name}', { name: image.name }) : t('New image')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !f.name.trim() || !f.reference.trim()}>{t('Save')}</button>
        </>
      }
    >
      <div className="stack">
        <div className="grid-2">
          <Field label={t('Name')} htmlFor="im-name"><input id="im-name" className="input" maxLength={50} value={f.name} onChange={set('name')} /></Field>
          <Field label={t('Kind')} htmlFor="im-kind">
            <select id="im-kind" className="select" value={f.kind} onChange={set('kind')}>
              <option value="RUNTIME">{t('Runtime')}</option>
              <option value="DEV">{t('Development')}</option>
            </select>
          </Field>
        </div>
        <Field label={t('Reference')} htmlFor="im-ref" help={t('Pinned by digest: repository@sha256:… The runner runs digest references only.')} error={f.reference && !refOk ? t('Not a digest reference. Instances from it would fail to start.') : undefined}>
          <input id="im-ref" className="input mono" spellCheck={false} value={f.reference} onChange={set('reference')} />
        </Field>
        <Field label={t('Libraries')} htmlFor="im-libs" help={t('Shown to users when they choose an image.')}>
          <textarea id="im-libs" className="textarea" style={{ fontFamily: 'inherit', fontSize: 14 }} maxLength={2000} value={f.libraries} onChange={set('libraries')} />
        </Field>
        <label className="checkbox"><input type="checkbox" checked={f.isDefault} onChange={set('isDefault')} /> {t('Default image')}</label>
        <label className="checkbox"><input type="checkbox" checked={f.enabled} onChange={set('enabled')} /> {t('Offered to users')}</label>
        <Alert tone="info">{t('After adding an image, load it on every GPU server and run tfx-runner calibrate for it there; servers skip instances of images they have not calibrated.')}</Alert>
      </div>
    </Modal>
  );
}

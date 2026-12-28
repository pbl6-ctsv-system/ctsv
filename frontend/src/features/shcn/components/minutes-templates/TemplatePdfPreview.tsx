import { useEffect, useRef, useState } from 'react';
import type { MinutesTemplatesApi } from '../../api/minutes-templates';
import type { TemplateWrite, TemplateFormCode } from '../../types/minutes-templates';
import { createTemplatePdfSession } from '../../model/template-pdf-preview.mjs';
import { Banner, Button, Modal } from '../../ui';
import styles from './MinutesTemplate.module.css';
export function TemplatePdfPreview({
  api,
  dotId,
  version,
  request,
  generateOnMount = false,
  selectedForm,
  onFormChange,
  allowFaculty = true,
  allowExpand = true,
}: {
  api: MinutesTemplatesApi;
  dotId: string;
  version: string;
  request?: TemplateWrite;
  generateOnMount?: boolean;
  selectedForm?: TemplateFormCode;
  onFormChange?: (value: TemplateFormCode) => void;
  allowFaculty?: boolean;
  allowExpand?: boolean;
}) {
  const [state, setState] = useState({ url: '', key: '', reading: false, error: '' }),
    session = useRef<ReturnType<typeof createTemplatePdfSession> | null>(null);
  const [localForm, setLocalForm] = useState<TemplateFormCode>('BM_CNL_01'),
    [expanded, setExpanded] = useState(false),
    formCode = selectedForm ?? localForm,
    previousForm = useRef(formCode);
  function choose(value: TemplateFormCode) {
    setLocalForm(value);
    onFormChange?.(value);
  }
  const key = JSON.stringify([dotId, version, request ?? null, formCode]),
    latest = useRef({ request, key, formCode });
  latest.current = { request, key, formCode };
  useEffect(() => {
    const resource = createTemplatePdfSession({ api, dotId, onChange: setState });
    session.current = resource;
    return () => {
      resource.dispose();
      if (session.current === resource) session.current = null;
    };
  }, [api, dotId]);
  useEffect(() => {
    const switched = previousForm.current !== formCode;
    previousForm.current = formCode;
    session.current?.invalidate();
    if (!latest.current.request || generateOnMount || switched)
      void session.current?.load(latest.current.request, latest.current.key, formCode);
  }, [key, generateOnMount, api, dotId, formCode]);
  const url = state.key === key ? state.url : '';
  return (
    <div className={styles.pdfPreview} aria-label="PDF mẫu biên bản">
      <div className={styles.previewToolbar}>
        {allowFaculty && (
          <div className={styles.formModes} role="group" aria-label="Chọn biểu mẫu xem trước">
            {(['BM_CNL_01', 'BM_CNL_02'] as const).map(code => (
              <Button
                key={code}
                variant={formCode === code ? 'primary' : 'secondary'}
                aria-pressed={formCode === code}
                onClick={() => choose(code)}
              >
                {code === 'BM_CNL_01' ? 'Biên bản lớp (BM_CNL_01)' : 'Báo cáo Khoa (BM_CNL_02)'}
              </Button>
            ))}
          </div>
        )}
        {url && (
          <div className={styles.previewActions}>
            <a
              className={'ds-button ds-button--secondary ds-button--md ' + styles.downloadLink}
              href={url}
              download={`mau-${formCode.toLowerCase().replaceAll('_', '-')}-shcn-${dotId}.pdf`}
            >
              Tải PDF mẫu
            </a>
            {allowExpand && <Button onClick={() => setExpanded(true)}>Phóng to</Button>}
          </div>
        )}
      </div>
      {state.error && (
        <Banner
          tone="danger"
          title="Chưa tạo được PDF xem trước"
          action={
            <Button
              disabled={state.reading}
              onClick={() =>
                void session.current?.load(
                  latest.current.request,
                  latest.current.key,
                  latest.current.formCode
                )
              }
            >
              Thử lại
            </Button>
          }
        >
          {state.error}
        </Banner>
      )}
      {state.reading && <p role="status">Đang dựng PDF theo cấu hình mẫu…</p>}
      {url ? (
        <iframe title="Xem trước PDF mẫu biên bản" src={url} className={styles.pdfFrame} />
      ) : (
        !state.reading && !state.error && <p role="status">Chưa cập nhật bản xem trước.</p>
      )}
      {expanded && url && (
        <Modal open title={'PDF ' + formCode} size="lg" onClose={() => setExpanded(false)}>
          <iframe title={'PDF phóng to ' + formCode} src={url} className={styles.pdfExpanded} />
        </Modal>
      )}
    </div>
  );
}

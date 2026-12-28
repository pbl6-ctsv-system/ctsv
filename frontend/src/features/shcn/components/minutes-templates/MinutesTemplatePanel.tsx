import { useEffect, useRef, useState } from 'react';
import type { RoundsApi } from '../../api/rounds';
import type { MinutesTemplate, TemplateFormCode } from '../../types/minutes-templates';
import type { Round, RoundResult } from '../../types/rounds';
import { templateError } from '../../model/minutes-template.mjs';
import { MinutesTemplateEditor } from './MinutesTemplateEditor';
import { TemplatePdfPreview } from './TemplatePdfPreview';
import { Button, Badge, Banner, Card } from '../../ui';
import styles from './MinutesTemplate.module.css';
const facultyItems: [string, string, 'history' | 'neutral'][] = [
  ['Mục I. Bảng tổng hợp lớp (8 cột)', 'Tự động', 'history'],
  ['Mục II.1. Tình hình thực hiện theo thông báo', 'Bắt buộc', 'neutral'],
  ['Mục II.2. Ý kiến sinh viên đối với Khoa', 'Tùy chọn', 'neutral'],
  ['Mục II.3. Ý kiến sinh viên đối với Trường', 'Tùy chọn', 'neutral'],
  ['Mục II.4. Kiến nghị GVCN đối với Khoa/Trường', 'Tùy chọn', 'neutral'],
  ['Mục II.5. Kiến nghị Khoa đối với Trường', 'Tùy chọn', 'neutral'],
  ['Mục II.6. Kết luận chung', 'Bắt buộc', 'neutral'],
];
export function TemplateStructure({
  data,
  formCode = 'BM_CNL_01',
}: {
  data: MinutesTemplate;
  formCode?: TemplateFormCode;
}) {
  if (formCode === 'BM_CNL_02')
    return (
      <div className={styles.structure}>
        <h3>Báo cáo tổng hợp Khoa</h3>
        <p className={styles.structureMeta}>Cố định theo BM_CNL_02 · Người tổng hợp &amp; Trưởng khoa</p>
        <ol>
          {facultyItems.map(([label, tag, tone]) => (
            <li key={label}>
              <span>{label}</span>
              <Badge tone={tone}>{tag}</Badge>
            </li>
          ))}
        </ol>
      </div>
    );
  return (
    <div className={styles.structure}>
      <h3>{data.tenMau}</h3>
      <p className={styles.structureMeta}>{data.muc.length} mục · Lớp trưởng &amp; GVCN</p>
      <ol>
        {data.muc.map(item => (
          <li key={item.maMuc}>
            <span>{item.tieuDe}</span>
            <Badge tone={item.laMucHeThong ? 'history' : 'neutral'}>
              {item.laMucHeThong ? 'Cố định' : item.batBuoc ? 'Bắt buộc' : 'Tùy chọn'}
            </Badge>
          </li>
        ))}
      </ol>
    </div>
  );
}

export function MinutesTemplatePanel({
  api,
  round,
  updated,
  canPrepare,
  active = true,
  writeBlocked = false,
}: {
  api: RoundsApi;
  round: Round;
  canPrepare: boolean;
  active?: boolean;
  writeBlocked?: boolean;
  updated: (result: RoundResult<Round>) => void;
}) {
  const [data, setData] = useState<MinutesTemplate | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [retry, setRetry] = useState(0),
    [editing, setEditing] = useState(false),
    [refreshNeeded, setRefreshNeeded] = useState(false),
    [formCode, setFormCode] = useState<TemplateFormCode>('BM_CNL_01');
  const alive = useRef(true);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    const abort = new AbortController();
    setBusy(true);
    setError('');
    void api.templates
      .read(round.id, abort.signal)
      .then(value => {
        if (!abort.signal.aborted) setData(value);
      })
      .catch(failure => {
        if (!abort.signal.aborted) {
          setError(templateError(failure));
          setData(null);
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [api, round.id, round.version, retry]);
  async function refresh() {
    setBusy(true);
    try {
      const root = await api.detail(round.id);
      if (alive.current) {
        updated(root);
        setRefreshNeeded(false);
        setError('');
      }
    } catch {
      if (alive.current) {
        setRefreshNeeded(true);
        setError('Mẫu đã lưu. Đọc lại thông tin đợt trước khi sửa tiếp.');
      }
    } finally {
      if (alive.current) setBusy(false);
    }
  }
  async function stored(value: MinutesTemplate) {
    setData(value);
    setEditing(false);
    setNotice('Đã lưu các mục biên bản lớp.');
    await refresh();
  }
  const canEdit =
    canPrepare &&
    !writeBlocked &&
    !!data?.duocSua &&
    !busy &&
    !refreshNeeded &&
    data.dotVersion === round.version;
  const reason =
    round.trangThai === 'CHO_PHO_PHONG_DUYET_KY'
      ? 'Đang trình ký — chỉ xem'
      : round.trangThai === 'DA_DUYET_KY'
        ? 'Đợt đã duyệt ký — chỉ xem'
        : round.trangThai === 'DA_PHAT_HANH' || data?.trangThai === 'DA_KHOA'
          ? 'Mẫu đã khóa'
          : canPrepare && writeBlocked
            ? 'Đang xử lý đợt — chỉ xem'
            : 'Chỉ xem';
  return (
    <section className={styles.panel} aria-label="Mẫu biên bản">
      <Card
        title="Mẫu biên bản"
        action={
          canEdit ? (
            <Button icon="pencil" onClick={() => setEditing(true)}>
              Chỉnh sửa mẫu biên bản
            </Button>
          ) : data && !busy ? (
            <Badge tone="history">{reason}</Badge>
          ) : undefined
        }
      >
        <div className={styles.templateBody + ' ' + styles.readonlyLayout}>
          {busy && <p role="status">Đang tải mẫu biên bản…</p>}
          {error && (
            <Banner
              tone="danger"
              title="Chưa hoàn tất thao tác"
              action={
                <Button
                  disabled={busy}
                  onClick={() => {
                    if (refreshNeeded) void refresh();
                    else setRetry(value => value + 1);
                  }}
                >
                  Đọc lại thông tin
                </Button>
              }
            >
              {error}
            </Banner>
          )}
          {data?.daCoMau && <TemplateStructure data={data} formCode={formCode} />}
          {active && data?.daCoMau && !refreshNeeded && data.dotVersion === round.version && (
            <TemplatePdfPreview
              api={api.templates}
              dotId={round.id}
              version={data.dotVersion}
              selectedForm={formCode}
              onFormChange={setFormCode}
            />
          )}
          {data && !data.daCoMau && !busy && <p>Chưa có mẫu biên bản.</p>}
          {notice && <p role="status">{notice}</p>}
          {data && data.dotVersion !== round.version && !busy && (
            <Banner
              tone="warning"
              title="Mẫu vừa thay đổi"
              action={<Button onClick={() => void refresh()}>Đọc lại thông tin</Button>}
            >
              Đọc bản mới trước khi sửa tiếp.
            </Banner>
          )}
        </div>
      </Card>
      {data && editing && (
        <MinutesTemplateEditor
          key={round.id}
          api={api.templates}
          initial={data}
          roundName={round.tenDot}
          stored={stored}
          reconciled={async value => {
            setData(value);
            await refresh();
          }}
          close={() => setEditing(false)}
        />
      )}
    </section>
  );
}

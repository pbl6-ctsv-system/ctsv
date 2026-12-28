import { useEffect, useState } from 'react';
import type { Audience, RoundGroups } from '../../types/rounds';
import type { RoundsApi } from '../../api/rounds';
import { audienceConfigurationReady, copyAudienceConfiguration, roundError } from '../../model/round.mjs';
import { setDelayedGroup, sharedConfig, type MeetingConfig } from '../../model/round-audience';
import { Button, Banner, CheckboxRow, Input, Select } from '../../ui';
const Alert = ({ children }: { children: React.ReactNode }) => (
  <Banner title="Chưa thể hoàn tất" tone="danger">
    {children}
  </Banner>
);
import styles from '../../pages/Rounds.module.css';

type Props = {
  api: RoundsApi;
  semester: string;
  semesterName?: string;
  value: Audience[];
  disabled: boolean;
  onChange: (value: Audience[]) => void;
  onReady: (ready: boolean) => void;
  onCount?: (count: number | null) => void;
};
type CopyChoice = { key: string; name: string; members: Audience[] };
const keyOf = (v: Audience) => v.loaiDoiTuong + ':' + v.maDoiTuong;
export function RoundAudiences({ api, semester, value, disabled, onChange, onReady, onCount }: Props) {
  const [catalog, setCatalog] = useState<RoundGroups | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [retry, setRetry] = useState(0);
  const [copySource, setCopySource] = useState(''),
    [copyTargets, setCopyTargets] = useState<string[]>([]),
    [copyNotice, setCopyNotice] = useState('');
  useEffect(() => {
    const abort = new AbortController();
    setCatalog(null);
    setError('');
    onReady(false);
    setCopySource('');
    setCopyTargets([]);
    setCopyNotice('');
    if (!semester) {
      setBusy(false);
      return () => abort.abort();
    }
    setBusy(true);
    void api
      .groups(semester, abort.signal)
      .then(data => {
        if (!abort.signal.aborted) setCatalog(data);
      })
      .catch(e => {
        if (!abort.signal.aborted) setError(roundError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [api, semester, retry, onReady]);
  const receivers = catalog?.lopTreTienDo ?? [];
  const counts = new Map<string, number>();
  catalog?.khoaHoc.forEach(k => counts.set('KHOA_HOC:' + k.ma, k.soLop));
  receivers.forEach(l => counts.set('LOP:' + l.ma, 1));
  const unknown = catalog ? value.filter(v => !counts.has(keyOf(v))) : [];
  const count =
    catalog && !unknown.length ? value.reduce((sum, g) => sum + (counts.get(keyOf(g)) ?? 0), 0) : null;
  useEffect(() => {
    onCount?.(count);
    onReady(count !== null && !busy && !error);
  }, [count, busy, error, onCount, onReady]);
  const ren = value.filter(v => v.loaiDoiTuong === 'LOP' && counts.has(keyOf(v)));
  const delayedConfig = ren.length ? sharedConfig(ren) : undefined;
  const partial = ren.length > 0 && ren.length !== receivers.length;
  const mixed =
    !!delayedConfig &&
    ren.some(
      g =>
        g.tuNgay !== delayedConfig.tuNgay ||
        g.denNgay !== delayedConfig.denNgay ||
        g.hinhThuc !== delayedConfig.hinhThuc
    );
  const locked = disabled || busy || !!error;
  function changed(next: Audience[]) {
    setCopyNotice('');
    onChange(next);
  }
  function fresh(type: Audience['loaiDoiTuong'], code: string): Audience {
    return { loaiDoiTuong: type, maDoiTuong: code, hinhThuc: '', tuNgay: '', denNgay: '' };
  }
  function replace(type: Audience['loaiDoiTuong'], code: string, next: Audience | null) {
    changed([
      ...value.filter(v => !(v.loaiDoiTuong === type && v.maDoiTuong === code)),
      ...(next ? [next] : []),
    ]);
  }
  function row(
    name: string,
    current: MeetingConfig | undefined,
    toggle: (yes: boolean) => void,
    update: (change: Partial<MeetingConfig>) => void,
    key: string,
    legacy = false
  ) {
    return (
      <tr key={key} data-selected={!!current}>
        <td>
          <CheckboxRow label={'Chọn ' + name} checked={!!current} disabled={locked} onChange={toggle} />
        </td>
        <td>
          <Input
            label="Từ ngày"
            required={!!current && !legacy}
            aria-label={'Từ ngày – ' + name}
            type="date"
            max="9999-12-31"
            disabled={locked || !current}
            value={current?.tuNgay ?? ''}
            onChange={e => update({ tuNgay: e.target.value })}
          />
        </td>
        <td>
          <Input
            label="Đến ngày"
            required={!!current && !legacy}
            aria-label={'Đến ngày – ' + name}
            type="date"
            max="9999-12-31"
            disabled={locked || !current}
            value={current?.denNgay ?? ''}
            onChange={e => update({ denNgay: e.target.value })}
          />
        </td>
        <td>
          <Select
            label="Hình thức"
            aria-label={'Hình thức – ' + name}
            disabled={locked || !current}
            required={!!current && !legacy}
            value={current?.hinhThuc ?? ''}
            onChange={e => update({ hinhThuc: e.target.value as Audience['hinhThuc'] })}
          >
            <option value="">Chọn…</option>
            <option value="OFFLINE">Trực tiếp (Offline)</option>
            <option value="ONLINE">Trực tuyến (Online)</option>
          </Select>
        </td>
      </tr>
    );
  }
  const choices: CopyChoice[] = (catalog?.khoaHoc ?? []).flatMap(k => {
    const g = value.find(v => v.loaiDoiTuong === 'KHOA_HOC' && v.maDoiTuong === k.ma);
    return g ? [{ key: keyOf(g), name: k.ten, members: [g] }] : [];
  });
  if (ren.length) choices.push({ key: 'REN', name: 'Trễ tiến độ', members: ren });
  const sources = choices.filter(
    c =>
      c.members.every(audienceConfigurationReady) &&
      c.members.every(
        g =>
          g.tuNgay === c.members[0].tuNgay &&
          g.denNgay === c.members[0].denNgay &&
          g.hinhThuc === c.members[0].hinhThuc
      )
  );
  const source = sources.find(c => c.key === copySource);
  const targets = choices.filter(c => c.key !== copySource && copyTargets.includes(c.key));
  function applyCopy() {
    if (locked || !source || !targets.length) return;
    onChange(
      copyAudienceConfiguration(
        value,
        keyOf(source.members[0]),
        targets.flatMap(c => c.members.map(keyOf))
      )
    );
    setCopyNotice('Đã sao chép thời gian và hình thức.');
    setCopyTargets([]);
  }
  return (
    <section aria-label="Đối tượng, thời gian và hình thức áp dụng" className={styles.audienceSection}>
      {!semester ? (
        <p>Chọn học kỳ để tải các nhóm lớp.</p>
      ) : busy ? (
        <p role="status">Đang tải nhóm lớp…</p>
      ) : null}
      {error && (
        <>
          <Alert>{error}</Alert>
          <Button variant="secondary" disabled={disabled || busy} onClick={() => setRetry(x => x + 1)}>
            Tải lại nhóm lớp
          </Button>
        </>
      )}
      {catalog && (
        <>
          {choices.length > 1 && (
            <details className={styles.copyPanel}>
              <summary>Sao chép cấu hình</summary>
              <div className={styles.copyControls}>
                <label>
                  Sao chép từ
                  <select
                    aria-label="Sao chép từ"
                    disabled={locked}
                    value={source ? copySource : ''}
                    onChange={e => {
                      setCopySource(e.target.value);
                      setCopyTargets([]);
                      setCopyNotice('');
                    }}
                  >
                    <option value="">Chọn nhóm đã nhập đủ</option>
                    {sources.map(c => (
                      <option key={c.key} value={c.key}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </label>
                <fieldset disabled={locked || !source} className={styles.copyRecipients}>
                  <legend>Áp dụng cho</legend>
                  {choices
                    .filter(c => c.key !== copySource)
                    .map(c => (
                      <label key={c.key} className={styles.audienceCheck}>
                        <input
                          type="checkbox"
                          aria-label={'Sao chép đến ' + c.name}
                          checked={copyTargets.includes(c.key)}
                          onChange={e => {
                            setCopyTargets(prev =>
                              e.target.checked ? [...prev, c.key] : prev.filter(k => k !== c.key)
                            );
                            setCopyNotice('');
                          }}
                        />
                        <span>{c.name}</span>
                      </label>
                    ))}
                </fieldset>
                <Button
                  variant="secondary"
                  disabled={locked || !source || !targets.length}
                  onClick={applyCopy}
                >
                  Áp dụng cấu hình
                </Button>
              </div>
            </details>
          )}
          {copyNotice && <p role="status">{copyNotice}</p>}
          <div className={styles.table}>
            <table className={'ds-table ' + styles.audienceTable}>
              <thead>
                <tr>
                  <th scope="col">Đối tượng</th>
                  <th scope="col">Từ ngày</th>
                  <th scope="col">Đến ngày</th>
                  <th scope="col">Hình thức</th>
                </tr>
              </thead>
              <tbody>
                {catalog.khoaHoc.map(k => {
                  const current = value.find(v => v.loaiDoiTuong === 'KHOA_HOC' && v.maDoiTuong === k.ma);
                  return row(
                    k.ten,
                    current,
                    yes => replace('KHOA_HOC', k.ma, yes ? fresh('KHOA_HOC', k.ma) : null),
                    patch => current && replace('KHOA_HOC', k.ma, { ...current, ...patch }),
                    k.ma
                  );
                })}
                {receivers.length > 0 &&
                  row(
                    'Trễ tiến độ (' + (partial ? ren.length + '/' : '') + receivers.length + ' lớp)',
                    delayedConfig,
                    yes => changed(setDelayedGroup(value, receivers, yes ? sharedConfig([]) : null)),
                    patch =>
                      changed(
                        value.map(g =>
                          g.loaiDoiTuong === 'LOP' && counts.has(keyOf(g)) ? { ...g, ...patch } : g
                        )
                      ),
                    'REN',
                    mixed
                  )}
              </tbody>
            </table>
          </div>
          {!catalog.khoaHoc.length && <p>Chưa có dữ liệu khóa trong học kỳ này.</p>}
          {!catalog.lopTreTienDo.length && (
            <p className={styles.lookupHint}>Chưa có lớp trễ tiến độ trong học kỳ này.</p>
          )}
          {partial && (
            <p className={styles.lookupHint}>
              Đợt cũ chỉ chọn {ren.length}/{receivers.length} lớp trễ tiến độ. Bỏ chọn rồi chọn lại để áp dụng
              cho toàn bộ nhóm.
            </p>
          )}
          {mixed && (
            <p className={styles.lookupHint}>
              Các lớp trễ tiến độ có cấu hình khác nhau. Ô trống giữ giá trị từng lớp cho tới khi bạn nhập giá
              trị chung.
            </p>
          )}
          {catalog.soLopChuaCoKhoa > 0 && (
            <p className={styles.lookupHint}>{catalog.soLopChuaCoKhoa} lớp chưa xác định được khóa.</p>
          )}
          {unknown.length > 0 && (
            <section className={styles.warning}>
              <h3>Đối tượng không còn trong học kỳ này</h3>
              <p>Có {unknown.length} đối tượng cũ ngoài phạm vi. Bỏ các đối tượng này trước khi lưu.</p>
              <Button
                variant="secondary"
                disabled={locked}
                onClick={() => changed(value.filter(v => counts.has(keyOf(v))))}
              >
                Bỏ đối tượng ngoài kỳ
              </Button>
            </section>
          )}
        </>
      )}
    </section>
  );
}

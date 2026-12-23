import {useEffect, useRef, useState} from 'react';
import {useMghpCan} from '../../api/MghpPermissions';
import {Alert} from '../../../../shared/ui/Alert';
import {editable, percentInput, versionContent} from './model.mjs';
import {PAPER_CHOICES, createPaperGroup, editorIssues, newVersionForm, paperChoiceValue, paperGroupLabel, replacePaperGroup} from './editor-model.mjs';
import styles from './PolicyWorkspace.module.css';

type Item = Record<string, any>;
type Props = {
  root: Item;
  record: Item | null;
  initialContent: Item | null;
  onBack: () => void;
  onSave: (content: Item) => Promise<void>;
};

const modes = {
  mot_lan_cap_nhat_khi_thay_doi: 'Một lần, cập nhật khi thay đổi',
  moi_hoc_ky: 'Mỗi học kỳ',
  theo_don_vi_cong_tac: 'Theo đơn vị công tác',
};
const steps = ['Thông tin chung', 'Điều kiện áp dụng', 'Giấy tờ minh chứng', 'Quy tắc áp dụng', 'Kiểm tra & lưu'];

function nextCriterionCode(criteria: Item[]) {
  let number = 1;
  while (criteria.some(item => String(item.code).toLowerCase() === 'c' + number)) number++;
  return 'C' + number;
}

export function PolicyVersionEditor({root, record, initialContent, onBack, onSave}: Props) {
  const [form, setForm] = useState<Item>(() => {
    const content = record?.content ?? initialContent ?? newVersionForm(root);
    return {...content, ratePercent: percentInput(content.rate)};
  });
  const [editing, setEditing] = useState(!record);
  const [tab, setTab] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const errorArea = useRef<HTMLDivElement>(null);
  const saving = useRef(false);
  const canManage = useMghpCan('mghp.config.manage');
  const blocked = !canManage || !!record && !editable(record);
  const disabled = busy || !editing || blocked;

  useEffect(() => {
    if (error) {
      errorArea.current?.scrollIntoView({block: 'center'});
      errorArea.current?.focus();
    }
  }, [error]);

  function change(key: string, value: any) {
    setError('');
    setForm(previous => ({...previous, [key]: value}));
  }

  function changeCriterion(index: number, key: string, value: any) {
    change('criteria', form.criteria.map((criterion: Item, position: number) =>
      position === index ? {...criterion, [key]: value} : criterion));
  }

  function addCriterion() {
    change('criteria', [...form.criteria, {
      code: nextCriterionCode(form.criteria), name: '', required: true,
      assessmentGuidance: null, conditional: false, applicabilityGuidance: null,
      order: form.criteria.length + 1,
    }]);
  }

  async function save() {
    if (disabled || saving.current) return;
    const issues = editorIssues(form);
    if (issues.length) {
      setTab(issues[0].tab);
      setError(issues.map((issue: {message: string}) => issue.message).join(' '));
      return;
    }
    saving.current = true;
    setBusy(true);
    setError('');
    try {
      await onSave(versionContent(form));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Chưa lưu được phiên bản.');
    } finally {
      saving.current = false;
      setBusy(false);
    }
  }

  const summary = [
    ['Tên phiên bản', form.name],
    ['Mức miễn giảm', form.ratePercent ? form.ratePercent + '%' : 'Chưa nhập'],
    ['Hiệu lực', (form.effectiveFrom ?? 'Chưa nhập') + ' → ' + (form.effectiveUntil ?? 'Không đặt ngày kết thúc')],
    ['Điều kiện áp dụng', form.criteria.map((criterion: Item) => criterion.name).join('\n')],
    ['Giấy tờ cần nộp', form.documentGroups.map((group: Item, index: number) => (index + 1) + '. ' + paperGroupLabel(group)).join('\n')],
    ['Chu kỳ cập nhật', modes[form.evidenceUpdateMode as keyof typeof modes] ?? 'Chưa chọn'],
    ['Căn cứ', form.legalBasis],
  ];

  return <section>
    <div className={styles.toolbar}>
      <button onClick={onBack} disabled={busy}>Về danh sách phiên bản</button>
      {record && !editing && <button className={styles.primary} disabled={blocked || busy} onClick={() => setEditing(true)}>Chỉnh sửa phiên bản</button>}
    </div>
    <h1>{record ? (editing ? 'Chỉnh sửa Bản ' : 'Chi tiết Bản ') + record.version : 'Thêm phiên bản'}</h1>
    <p className={styles.muted}>{root.code} · {root.name}</p>
    {blocked && <p className={styles.note} data-tone="warning">
      Phiên bản chỉ được xem vì thiếu quyền sửa hoặc đang áp dụng trong đợt chưa hoàn tất.
      {' ' + (record?.unfinishedRounds ?? []).map((round: Item) => round.name || round.code).join('; ')}
    </p>}
    {error && <div ref={errorArea} tabIndex={-1}><Alert>{error}</Alert></div>}
    <div className={styles.panel}>
      <nav className={styles.tabs} aria-label="Nội dung phiên bản">
        {steps.map((name, index) => <button key={name} aria-current={tab === index ? 'page' : undefined} disabled={busy} onClick={() => setTab(index)}>
          <span className={styles.stepNumber}>{index + 1}</span>{name}
        </button>)}
      </nav>

      {tab === 0 && <fieldset disabled={disabled}>
        <div className={styles.sectionTitle}><h2>Thông tin chung</h2></div>
        <div className={styles.grid}>
          <label className={styles.full}>Tên phiên bản<input value={form.name ?? ''} maxLength={512} onChange={event => change('name', event.target.value)}/></label>
          <label>Mức miễn giảm (%)<input type="number" min="0" max="100" step="0.0000001" value={form.ratePercent} onChange={event => change('ratePercent', event.target.value)}/></label>
          <label>Phạm vi áp dụng<select aria-label="Phạm vi áp dụng" value={form.scopeCode} onChange={event => change('scopeCode', event.target.value)}><option value="hoc_phi_chuong_trinh_chinh">Học phí chương trình chính</option></select></label>
          <label>Hiệu lực từ ngày<input type="date" value={form.effectiveFrom ?? ''} onChange={event => change('effectiveFrom', event.target.value || null)}/></label>
          <label>Hiệu lực đến ngày · không bắt buộc<input type="date" value={form.effectiveUntil ?? ''} onChange={event => change('effectiveUntil', event.target.value || null)}/></label>
          <label className={styles.full}>Căn cứ và nội dung áp dụng<textarea rows={4} value={form.legalBasis ?? ''} onChange={event => change('legalBasis', event.target.value || null)}/></label>
        </div>
      </fieldset>}

      {tab === 1 && <fieldset disabled={disabled}>
        <div className={styles.sectionHead}><h2>Điều kiện áp dụng</h2>{editing && !blocked && <button onClick={addCriterion}>Thêm điều kiện</button>}</div>
        {!form.criteria.length && <p className={styles.muted}>Chưa có điều kiện áp dụng.</p>}
        {form.criteria.map((criterion: Item, index: number) => <div className={styles.criterionRow} key={criterion.code}>
          <label>Nội dung điều kiện {index + 1}<input value={criterion.name ?? ''} onChange={event => changeCriterion(index, 'name', event.target.value)}/></label>
          <label className={styles.inline}><input type="checkbox" checked={criterion.required === true} onChange={event => changeCriterion(index, 'required', event.target.checked)}/>Bắt buộc</label>
          {editing && !blocked && <button className={styles.danger} aria-label={'Bỏ điều kiện ' + (index + 1)} onClick={() => change('criteria', form.criteria.filter((_: Item, position: number) => position !== index))}>Bỏ</button>}
        </div>)}
      </fieldset>}

      {tab === 2 && <fieldset disabled={disabled}>
        <div className={styles.sectionHead}><h2>Giấy tờ cần nộp</h2>{editing && !blocked && <button onClick={() => change('documentGroups', [...form.documentGroups, createPaperGroup('', form.documentGroups, form)])}>Thêm giấy tờ</button>}</div>
        {!form.documentGroups.length && <p className={styles.muted}>Chưa có giấy tờ cần nộp.</p>}
        {form.documentGroups.map((group: Item, index: number) => {
          const selected = paperChoiceValue(group);
          return <div className={styles.paperRow} key={group.code}>
            <span className={styles.paperNumber}>{index + 1}</span>
            <label>Giấy tờ {index + 1}<select aria-label={'Giấy tờ ' + (index + 1)} value={selected} onChange={event => change('documentGroups', form.documentGroups.map((old: Item, position: number) => position === index ? replacePaperGroup(old, event.target.value, form) : old))}>
              <option value="">Chọn loại giấy</option>
              {selected === 'retained' && <option value="retained">{paperGroupLabel(group)}</option>}
              {PAPER_CHOICES.map(choice => <option key={choice.key} value={choice.key}>{choice.label}</option>)}
            </select></label>
            {editing && !blocked && <button className={styles.danger} aria-label={'Bỏ giấy tờ ' + (index + 1)} onClick={() => change('documentGroups', form.documentGroups.filter((_: Item, position: number) => position !== index))}>Bỏ</button>}
          </div>;
        })}
      </fieldset>}

      {tab === 3 && <fieldset disabled={disabled}>
        <div className={styles.sectionTitle}><h2>Quy tắc áp dụng</h2></div>
        <div className={styles.grid}>
          <label className={styles.full}>Chu kỳ cập nhật minh chứng<select aria-label="Chu kỳ cập nhật minh chứng" value={form.evidenceUpdateMode ?? ''} onChange={event => change('evidenceUpdateMode', event.target.value || null)}>
            <option value="">Chọn chu kỳ</option>{Object.entries(modes).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
          </select></label>
          <label>Số văn bản áp dụng<input value={form.documentNumber ?? ''} onChange={event => change('documentNumber', event.target.value || null)}/></label>
          <label>Điều khoản<input value={form.article ?? ''} onChange={event => change('article', event.target.value || null)}/></label>
          <label className={styles.inline + ' ' + styles.full}><input type="checkbox" checked={form.firstDegreeRequired === true} onChange={event => change('firstDegreeRequired', event.target.checked)}/>Yêu cầu đại học văn bằng thứ nhất</label>
        </div>
      </fieldset>}

      {tab === 4 && <>
        <div className={styles.sectionTitle}><h2>Kiểm tra trước khi lưu</h2></div>
        <dl className={styles.summary}>{summary.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || 'Chưa có thông tin'}</dd></div>)}</dl>
      </>}
      <div className={styles.footer}>
        <button onClick={onBack} disabled={busy}>Quay lại</button>
        <div className={styles.actions}>
          {tab > 0 && <button disabled={busy} onClick={() => setTab(previous => previous - 1)}>← Phần trước</button>}
          {tab < 4 && <button disabled={busy} onClick={() => setTab(previous => previous + 1)}>Tiếp theo →</button>}
          {editing && !blocked && <button className={styles.primary} disabled={busy} onClick={() => void save()}>{busy ? 'Đang lưu…' : record ? 'Lưu thay đổi' : 'Lưu phiên bản'}</button>}
        </div>
      </div>
    </div>
  </section>;
}

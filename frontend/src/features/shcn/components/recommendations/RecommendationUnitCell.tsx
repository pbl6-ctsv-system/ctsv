import { useEffect, useId, useRef, useState } from 'react';
import type { ProcessingUnit, Recommendation, RecommendationAccess } from '../../types/recommendations';
import { canAssign, recommendationError, recommendationSnapshot } from '../../model/recommendations.mjs';
import { Button } from '../../ui';
import { UnitMultiSelect } from './UnitMultiSelect';
import { UnitPopover } from './UnitPopover';
import styles from '../../pages/Recommendations.module.css';

export function UnitAssignmentEditor({
  units,
  codes,
  onChange,
  onApply,
  onCancel,
  onRead,
  busy,
  changed,
  stale,
  error,
  blocked,
}: {
  units: ProcessingUnit[];
  codes: string[];
  onChange: (codes: string[]) => void;
  onApply: () => void;
  onCancel: () => void;
  onRead: () => void;
  busy: boolean;
  changed: boolean;
  stale: boolean;
  error: string;
  blocked: boolean;
}) {
  return (
    <div className={styles.inlineEditor}>
      <strong>Đơn vị xử lý</strong>
      {(error || stale) && (
        <div className={styles.inlineError} role="alert">
          <p>{error || 'Kiến nghị đã thay đổi. Tải lại để đối chiếu trước khi áp dụng.'}</p>
          {(blocked || stale) && (
            <Button size="sm" disabled={busy} onClick={onRead}>
              Tải lại để đối chiếu
            </Button>
          )}
        </div>
      )}
      <UnitMultiSelect units={units} value={codes} onChange={onChange} disabled={busy} label="Đơn vị xử lý" />
      <div className={styles.inlineFooter}>
        <Button size="sm" disabled={busy} onClick={onCancel}>
          Hủy
        </Button>
        <Button
          size="sm"
          variant="primary"
          loading={busy}
          disabled={busy || blocked || stale || !changed}
          onClick={onApply}
        >
          Áp dụng
        </Button>
      </div>
    </div>
  );
}

export type UnitCellActions = {
  units: ProcessingUnit[];
  activeAssignmentId: string | null;
  onOpenAssignment: (row: Recommendation) => void;
  onCloseAssignment: () => void;
  onAssign: (row: Recommendation, codes: string[], snapshot: string) => Promise<void>;
  onReadAssignment: (id: string) => Promise<Recommendation | null>;
};
export function RecommendationUnitCell({
  row,
  access,
  busy,
  disabled = false,
  units,
  activeAssignmentId,
  onOpenAssignment,
  onCloseAssignment,
  onAssign,
  onReadAssignment,
}: {
  row: Recommendation;
  access: RecommendationAccess;
  busy: boolean;
  disabled?: boolean;
} & UnitCellActions) {
  const anchor = useRef<HTMLButtonElement>(null),
    id = useId(),
    alive = useRef(true),
    pending = useRef(false);
  const open = activeAssignmentId === row.id,
    editable = canAssign([row], access);
  const [codes, setCodes] = useState<string[]>([]),
    [snapshot, setSnapshot] = useState(''),
    [error, setError] = useState(''),
    [blocked, setBlocked] = useState(false),
    [saving, setSaving] = useState(false);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    if (open) {
      setCodes([...row.dsMaDonVi]);
      setSnapshot(recommendationSnapshot([row]));
      setError('');
      setBlocked(false);
    }
  }, [open]);
  const stale = !!snapshot && snapshot !== recommendationSnapshot([row]),
    changed = JSON.stringify([...codes].sort()) !== JSON.stringify([...row.dsMaDonVi].sort());
  async function apply() {
    if (pending.current || busy || blocked || stale || !changed) return;
    pending.current = true;
    setSaving(true);
    setError('');
    try {
      await onAssign(row, codes, snapshot);
      if (alive.current) onCloseAssignment();
    } catch (failure) {
      if (alive.current) {
        const e = failure as { status?: number; code?: string; accepted?: boolean };
        setError(
          e.accepted
            ? 'Yêu cầu đã được tiếp nhận nhưng chưa đọc lại được kết quả. Tải lại để đối chiếu; không gửi lại lệnh.'
            : e.status === 409
              ? 'Kiến nghị đã thay đổi hoặc được gộp ở phiên khác. Tải lại để đối chiếu trước khi áp dụng.'
              : recommendationError(e)
        );
        setBlocked(
          !!e.accepted ||
            !e.status ||
            e.status >= 500 ||
            e.code === 'SHCN_DON_VI_XU_LY_KHONG_HOP_LE' ||
            [401, 403, 404, 409].includes(e.status)
        );
      }
    } finally {
      pending.current = false;
      if (alive.current) setSaving(false);
    }
  }
  async function read() {
    if (pending.current) return;
    pending.current = true;
    setSaving(true);
    try {
      const fresh = await onReadAssignment(row.id);
      if (!fresh || !canAssign([fresh], access)) {
        if (alive.current) {
          setBlocked(true);
          setError('Kiến nghị không còn cho phép gán riêng. Đóng bộ chọn và kiểm tra bản tổng hợp.');
        }
        return;
      }
      if (alive.current) {
        setSnapshot(recommendationSnapshot([fresh]));
        setBlocked(false);
        setError('');
      }
    } catch (failure) {
      if (alive.current) {
        setError(recommendationError(failure));
        setBlocked(true);
      }
    } finally {
      pending.current = false;
      if (alive.current) setSaving(false);
    }
  }
  return (
    <div className={styles.unitCell}>
      {editable ? (
        <button
          ref={anchor}
          type="button"
          className={styles.unitCellTrigger}
          aria-label={
            (row.dsDonViLienQuan.length ? 'Chỉnh đơn vị cho kiến nghị ' : 'Chọn đơn vị cho kiến nghị ') +
            row.id
          }
          aria-haspopup="dialog"
          aria-expanded={open}
          aria-controls={open ? id : undefined}
          disabled={busy || disabled}
          onClick={() => (open ? onCloseAssignment() : onOpenAssignment(row))}
        >
          {row.dsDonViLienQuan.length ? (
            <span className={styles.tags}>
              {row.dsDonViLienQuan.map(unit => (
                <span className={styles.tag} key={unit.ma}>
                  {unit.ten}
                </span>
              ))}
            </span>
          ) : (
            <span>Chọn đơn vị…</span>
          )}
        </button>
      ) : (
        <>
          <div className={styles.tags}>
            {row.dsDonViLienQuan.map(unit => (
              <span className={styles.tag} key={unit.ma}>
                {unit.ten}
              </span>
            ))}
          </div>
          {!row.dsDonViLienQuan.length && '—'}
        </>
      )}
      {open && access.canManage && (
        <UnitPopover
          id={id}
          label={'Đơn vị xử lý kiến nghị ' + row.id}
          anchor={anchor}
          busy={busy || saving}
          onClose={onCloseAssignment}
        >
          <UnitAssignmentEditor
            units={units}
            codes={codes}
            onChange={setCodes}
            onApply={() => void apply()}
            onCancel={onCloseAssignment}
            onRead={() => void read()}
            busy={busy || saving}
            changed={changed}
            stale={stale || !editable}
            error={error}
            blocked={blocked}
          />
        </UnitPopover>
      )}
    </div>
  );
}

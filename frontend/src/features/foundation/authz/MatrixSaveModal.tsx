import { useId, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { kitStyles } from '../../../shared/ui/kit';
import { getRoleTemplate, updateRoleTemplate } from './authzAdminApi';
import { AdminDialog, InlineBanner, ReasonField } from './AuthzAdminComponents';
import {
  extractConflictDetail,
  extractFieldErrorMap,
  moduleShortLabel,
  permissionDisplayLabel,
  samePermissionSnapshot,
  validateReason,
  type MatrixDirtyPair,
  type MatrixPairSnapshot,
} from './authzAdminModel';
import styles from './AuthzAdmin.module.css';
import matrixStyles from './MatrixTable.module.css';

export function MatrixSaveModal({
  client,
  dirtyPairs,
  bumpedRoleCodes,
  onPairSaved,
  onAllSaved,
  onReloadAll,
  onClose,
}: {
  client: AuthClient;
  dirtyPairs: MatrixDirtyPair[];
  bumpedRoleCodes: readonly string[];
  onPairSaved: (updated: MatrixPairSnapshot) => void;
  onAllSaved: (savedCount: number) => void;
  onReloadAll: () => void;
  onClose: () => void;
}) {
  const formId = useId();

  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState('');
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [savedLabels, setSavedLabels] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const confirmDiscard = useDirtyGuard(reason.length > 0);
  const formRef = useRef<HTMLFormElement>(null);

  function dismiss() {
    if (!inFlightRef.current && confirmDiscard()) onClose();
  }

  useLayoutEffect(() => {
    if (reasonError && !busy) formRef.current?.querySelector('textarea')?.focus();
  }, [reasonError, busy]);

  // Track roleCodes whose dbo.vai_tro.rowversion was bumped earlier (including prior partial modal saves!)
  const savedRolesRef = useRef<Set<string>>(new Set(bumpedRoleCodes));
  const inFlightRef = useRef(false);
  useLayoutEffect(() => () => {
    inFlightRef.current = false;
  }, []);

  const isEtagConflict =
    submitError instanceof ApiError &&
    (submitError.status === 412 || submitError.code === 'ETAG_MISMATCH');
  const submitErrorText =
    (isEtagConflict && submitError instanceof ApiError && submitError.detail?.trim()) ||
    extractConflictDetail(submitError) ||
    errorMessage(submitError);

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current || isEtagConflict || dirtyPairs.length === 0) {
      return;
    }
    const validation = validateReason(reason);
    if (validation) {
      setReasonError(validation);
      formRef.current?.querySelector('textarea')?.focus();
      return;
    }

    inFlightRef.current = true;
    const generation = client.sessionGeneration();
    const isCurrent = () => inFlightRef.current && generation === client.sessionGeneration();
    setReasonError('');
    setSubmitError(null);
    setBusy(true);

    for (const code of bumpedRoleCodes) {
      savedRolesRef.current.add(code);
    }

    const trimmedReason = reason.trim();
    const itemsToSave = [...dirtyPairs];
    let savedInThisRun = 0;

    try {
      for (const item of itemsToSave) {
        if (!isCurrent()) {
          return;
        }
        let ifMatch = item.etag;

        // If another module of the SAME roleCode was saved earlier (in this batch or a prior
        // partial save before closing), dbo.vai_tro.rowversion bumped and invalidated the old ETag.
        // Re-fetch this pair and verify its baseline permissions are STILL identical before PUT;
        // if another admin edited it concurrently, stop with 412 naming the conflicted pair!
        if (savedRolesRef.current.has(item.role.roleCode)) {
          const fresh = await getRoleTemplate(client, item.role.roleCode, item.moduleCode, undefined, true);
          if (!isCurrent()) {
            return;
          }
          if (!samePermissionSnapshot(item.baselinePermissions, fresh.data.permissions)) {
            throw new ApiError(412, 'ETAG_MISMATCH', [], {
              detail: `Mẫu quyền ${item.role.name} (${moduleShortLabel(item.moduleCode)}) đã thay đổi từ phiên khác. Vui lòng tải lại bản mới nhất.`,
            });
          }
          ifMatch = fresh.etag;
        }

        const updated = await updateRoleTemplate(
          client,
          item.role.roleCode,
          item.moduleCode,
          ifMatch,
          item.nextAllowed,
          trimmedReason,
        );

        if (!isCurrent()) {
          return;
        }
        savedRolesRef.current.add(item.role.roleCode);
        savedInThisRun += 1;
        setSavedLabels((prev) => [
          ...prev,
          `${item.role.name} · ${moduleShortLabel(item.moduleCode)}`,
        ]);
        onPairSaved({
          roleCode: updated.data.roleCode,
          moduleCode: updated.data.moduleCode,
          etag: updated.etag,
          permissions: updated.data.permissions,
        });
      }

      onAllSaved(savedLabels.length + savedInThisRun);
    } catch (err) {
      if (!isCurrent()) {
        return;
      }
      const fields = extractFieldErrorMap(err);
      if (fields.reason) {
        setReasonError(fields.reason);
      }
      setSubmitError(err);
    } finally {
      if (isCurrent()) {
        setBusy(false);
      }
      inFlightRef.current = false;
    }
  }

  return (
    <AdminDialog
      title="Xác nhận lưu ma trận quyền vai trò"
      size="lg"
      busy={busy}
      onClose={dismiss}
      footer={
        <>
          <button type="button" className={`${kitStyles.btn} ${kitStyles.btnSecondary}`} disabled={busy} onClick={dismiss}>
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={busy || isEtagConflict || dirtyPairs.length === 0}
          >
            {busy ? 'Đang lưu ma trận…' : `Xác nhận lưu (${dirtyPairs.length} cặp)`}
          </button>
        </>
      }
    >
      <form ref={formRef} id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        <InlineBanner tone="info">
          <span>
            Thay đổi áp dụng cho mọi tài khoản có vai trò dưới đây. Các quyền bị từ chối riêng
            cho từng người và mẫu quyền của những phân hệ khác vẫn được giữ nguyên.
          </span>
        </InlineBanner>

        {savedLabels.length > 0 && dirtyPairs.length > 0 && (
          <InlineBanner tone="success" title={`Đã lưu thành công ${savedLabels.length} cặp trước đó`}>
            <span>{savedLabels.join(', ')}</span>
          </InlineBanner>
        )}

        {submitError != null && (
          <InlineBanner
            tone="danger"
            title={isEtagConflict ? 'Xung đột phiên bản dữ liệu (412)' : 'Không thể lưu ma trận quyền'}
            action={
              isEtagConflict ? (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => {
                    onReloadAll();
                    onClose();
                  }}
                >
                  Tải lại bản mới nhất
                </button>
              ) : undefined
            }
          >
            <span>{submitErrorText}</span>
            {isEtagConflict && <span> Tải lại sẽ bỏ các thay đổi chưa lưu.</span>}
          </InlineBanner>
        )}

        <div>
          <strong className={styles.cellPrimary}>
            Các cặp vai trò – phân hệ sẽ cập nhật ({dirtyPairs.length})
          </strong>
          <ul className={matrixStyles.matrixDiffList}>
            {dirtyPairs.map((item) => (
              <li key={item.key}>
                <strong>{item.role.name} · {moduleShortLabel(item.moduleCode)}</strong>
                <div className={matrixStyles.matrixDiffTags}>
                  {item.added.map((code) => (
                    <span key={`add-${code}`} className={matrixStyles.matrixAdded}>
                      + {permissionDisplayLabel(code)} <span translate="no">({code})</span>
                    </span>
                  ))}
                  {item.removed.map((code) => (
                    <span key={`rem-${code}`} className={matrixStyles.matrixRemoved}>
                      − {permissionDisplayLabel(code)} <span translate="no">({code})</span>
                    </span>
                  ))}
                </div>
              </li>
            ))}
          </ul>
        </div>

        <ReasonField
          label="Lý do thực hiện"
          value={reason}
          disabled={busy}
          error={reasonError}
          placeholder="Nhập lý do nghiệp vụ để ghi nhật ký phân quyền…"
          hintSuffix=" (sau khi bỏ khoảng trắng đầu/cuối)."
          onChange={(nextValue) => {
            setReason(nextValue);
            if (reasonError) {
              setReasonError('');
            }
          }}
        />
      </form>
    </AdminDialog>
  );
}

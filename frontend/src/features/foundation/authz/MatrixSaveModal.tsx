import { useId, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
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
    if (inFlightRef.current || dirtyPairs.length === 0) {
      return;
    }
    const validation = validateReason(reason);
    if (validation) {
      setReasonError(validation);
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
          const fresh = await getRoleTemplate(client, item.role.roleCode, item.moduleCode);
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
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="primary"
            disabled={busy || dirtyPairs.length === 0}
          >
            {busy ? 'Đang lưu ma trận…' : `Xác nhận lưu (${dirtyPairs.length} cặp)`}
          </Button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        <InlineBanner tone="info">
          <span>
            Thay đổi áp dụng tức thì cho mọi tài khoản giữ các vai trò bên dưới. Mẫu quyền của các
            phân hệ khác và các mục bỏ tích cá nhân (DENY) vẫn được giữ nguyên.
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
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => {
                    onReloadAll();
                    onClose();
                  }}
                >
                  Tải lại bản mới nhất
                </Button>
              ) : undefined
            }
          >
            <span>{submitErrorText}</span>
          </InlineBanner>
        )}

        <div>
          <strong className={styles.cellPrimary}>
            Các cặp vai trò – phân hệ sẽ cập nhật ({dirtyPairs.length})
          </strong>
          <ul className={matrixStyles.matrixDiffList}>
            {dirtyPairs.map((item) => (
              <li key={item.key}>
                <strong>{item.role.name}</strong> ({item.role.roleCode}) ·{' '}
                <span>{moduleShortLabel(item.moduleCode)}</span>
                <div className={matrixStyles.matrixDiffTags}>
                  {item.added.map((code) => (
                    <span key={`add-${code}`} className={`${styles.badgeInline} ${styles.badgeCreate}`}>
                      + {permissionDisplayLabel(code)} ({code})
                    </span>
                  ))}
                  {item.removed.map((code) => (
                    <span key={`rem-${code}`} className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                      − {permissionDisplayLabel(code)} ({code})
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

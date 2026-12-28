import { useEffect, useState } from 'react';
import { ApiError } from '../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../shared/types/api';
import type { AuthSelfProfile } from '../../shared/authz/authzTypes';
import { Button } from '../../shared/ui/Button';
import { resolveRoute } from '../navigation/modules.mjs';
import { featurePages } from '../navigation/featureRegistry';
import {
  ConsolidatedAccessState,
  createShcnInitialAccess,
  ShcnInitialAccess,
  probeConsolidatedAccess,
  probeFacultyScope,
  probeRoundAccess,
  mySchedulesApi,
  probeClassMinutesAccess,
  probeFacultyReportAccess,
  probeRecommendationsAccess,
} from '../../features/shcn';
import { readScholarshipGroups } from '../../features/hocbong';
import styles from '../App.module.css';

/**
 * Isolated Strangler-Fig adapter for legacy modules (MGHP, SHCN, Học bổng, Foundation legacy).
 * Mounted LAZILY only when the user navigates directly to a legacy URL (0 probes on login/Home/DRL).
 * Delete this single folder once all legacy modules migrate to SubsystemModuleDefinition in areaRegistry.tsx.
 */
interface LegacyProbeResult {
  readonly path: string;
  readonly access: Record<string, boolean> | null;
  readonly scholarship: { student: boolean; specialist: boolean } | null;
  readonly failed: boolean;
  readonly shcnInitial?: ReturnType<typeof createShcnInitialAccess>['take'];
  readonly consolidatedError: boolean;
}

export function isLegacySkinFeature(path: string): boolean {
  return path.startsWith('/shcn') || path.startsWith('/hoc-bong');
}

function LegacyNotice({
  ariaLabel,
  title,
  message,
  onBackHome,
  onRetry,
}: {
  ariaLabel: string;
  title: string;
  message: string;
  onBackHome: () => void;
  onRetry?: () => void;
}) {
  return (
    <section aria-label={ariaLabel}>
      <h1>{title}</h1>
      <p>{message}</p>
      <div className={styles.actionRow}>
        {onRetry && (
          <Button variant="secondary" onClick={onRetry}>
            Thử tải lại quyền
          </Button>
        )}
        <Button variant="secondary" onClick={onBackHome}>
          Về không gian làm việc
        </Button>
      </div>
    </section>
  );
}

export function LegacyAdapter({
  client,
  authProfile,
  path,
  onBackHome,
}: {
  client: AuthClient;
  authProfile: AuthSelfProfile;
  path: string;
  onBackHome: () => void;
}) {
  const [probe, setProbe] = useState<LegacyProbeResult | null>(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    let cancelled = false;
    setProbe(null);

    async function loadLegacyAccess() {
      const functions = [...authProfile.functions];
      const signal = AbortSignal.any([abort.signal, AbortSignal.timeout(20000)]);

      const isShcn = path.startsWith('/shcn');
      const shcnInitial = isShcn ? createShcnInitialAccess(client, signal) : undefined;
      const isMySchedules = path === '/shcn/lich-hop';
      const isClassMinutes = path === '/shcn/bien-ban-lop';
      const isFacultyReports = path === '/shcn/bao-cao-khoa';
      const isRecommendations = path === '/shcn/kien-nghi';
      const isParticipantPage = isMySchedules || isClassMinutes || isFacultyReports || isRecommendations;
      const isScholarship = path.startsWith('/hoc-bong');

      const [menuRes, shcnFacultyRes, shcnRoundRes, shcnConsRes, scholarshipRes, shcnScheduleRes, shcnMinutesRes, shcnReportRes, shcnRecommendationsRes] = await Promise.allSettled([
        !isShcn && !isScholarship
          ? client.request('/api/ctsv/nen-tang/toi/quyen-giao-dien', { signal }).then((r) => r.json())
          : Promise.resolve(null),
        path === '/shcn/phan-cong-gvcn' ? probeFacultyScope(client, functions, signal) : Promise.resolve(null),
        path === '/shcn/dot-sinh-hoat' ? probeRoundAccess(client, functions, signal) : Promise.resolve({ read: false, error: false, sessionEnded: false }),
        path === '/shcn/phan-cong-tong-hop'
          ? probeConsolidatedAccess(client, signal, shcnInitial?.data)
          : Promise.resolve({ read: false, error: false, sessionEnded: false }),
        isScholarship ? readScholarshipGroups(client, abort.signal) : Promise.resolve(null),
        isMySchedules ? mySchedulesApi(client).permissions(signal) : Promise.resolve(null),
        isClassMinutes ? probeClassMinutesAccess(client, signal) : Promise.resolve({ read: false, error: false, sessionEnded: false }),
        isFacultyReports ? probeFacultyReportAccess(client, signal, shcnInitial?.data) : Promise.resolve({ read: false, error: false, sessionEnded: false }),
        isRecommendations ? probeRecommendationsAccess(client, signal, shcnInitial?.data) : Promise.resolve({ read: false, error: false, sessionEnded: false }),
      ]);

      if (cancelled || abort.signal.aborted) {
        return;
      }

      const menuVal = menuRes.status === 'fulfilled' ? menuRes.value : null;
      const validMenu =
        menuVal &&
        typeof menuVal.student === 'boolean' &&
        typeof menuVal.mghpSpecialist === 'boolean' &&
        typeof menuVal.ctsvRoleAdmin === 'boolean';

      const shcnFacultyAllowed =
        shcnFacultyRes.status === 'fulfilled' &&
        Array.isArray(shcnFacultyRes.value?.khoa) &&
        shcnFacultyRes.value.khoa.some((k: { duocDoc: boolean; duocLapNhap: boolean }) => k.duocDoc || k.duocLapNhap);
      const shcnRoundAllowed = shcnRoundRes.status === 'fulfilled' && shcnRoundRes.value.read;
      const shcnConsAllowed = shcnConsRes.status === 'fulfilled' && shcnConsRes.value.read;
      const shcnScheduleAllowed = shcnScheduleRes.status === 'fulfilled' && shcnScheduleRes.value?.xemLich === true;
      const shcnMinutesAllowed = shcnMinutesRes.status === 'fulfilled' && shcnMinutesRes.value.read;
      const shcnReportAllowed = shcnReportRes.status === 'fulfilled' && shcnReportRes.value.read;
      const shcnRecommendationsAllowed = shcnRecommendationsRes.status === 'fulfilled' && shcnRecommendationsRes.value.read;

      const scholarshipVal =
        scholarshipRes.status === 'fulfilled' ? scholarshipRes.value : null;

      const menuForbidden =
        menuRes.status === 'rejected' && menuRes.reason instanceof ApiError && menuRes.reason.status === 403;
      const scholarshipForbidden =
        scholarshipRes.status === 'rejected' &&
        scholarshipRes.reason instanceof ApiError &&
        scholarshipRes.reason.status === 403;

      const failed =
        (isRecommendations && (shcnRecommendationsRes.status === 'rejected' || shcnRecommendationsRes.value.error)) ||
        (isFacultyReports && (shcnReportRes.status === 'rejected' || shcnReportRes.value.error)) ||
        (isClassMinutes && (shcnMinutesRes.status === 'rejected' || shcnMinutesRes.value.error)) ||
        (isMySchedules && ((shcnScheduleRes.status === 'rejected' && shcnScheduleRes.reason?.status !== 403) ||
          (shcnScheduleRes.status === 'fulfilled' && shcnScheduleRes.value?.vaiTroDongSanSang === false && !shcnScheduleAllowed))) ||
        (!isShcn && !isScholarship && !validMenu && !menuForbidden) ||
        (isScholarship && scholarshipRes.status === 'rejected' && !scholarshipForbidden) ||
        (isShcn &&
          ((shcnRoundRes.status === 'fulfilled' && shcnRoundRes.value.error) ||
            (shcnFacultyRes.status === 'rejected' &&
              !(shcnFacultyRes.reason instanceof ApiError && shcnFacultyRes.reason.status === 403))));

      if (shcnInitial) {
        if (shcnFacultyAllowed && shcnFacultyRes.status === 'fulfilled') shcnInitial.data.faculty = shcnFacultyRes.value;
        if (shcnScheduleAllowed && shcnScheduleRes.status === 'fulfilled' && shcnScheduleRes.value)
          shcnInitial.data.schedules = shcnScheduleRes.value;
      }
      setProbe({
        path,
        shcnInitial: shcnInitial?.take,
        access:
          validMenu || shcnFacultyAllowed || shcnRoundAllowed || shcnConsAllowed || shcnScheduleAllowed || shcnMinutesAllowed || shcnReportAllowed || shcnRecommendationsAllowed
            ? {
                ...(validMenu ? menuVal : { student: false, mghpSpecialist: false, ctsvRoleAdmin: false }),
                shcnFacultyRead: shcnFacultyAllowed,
                shcnRoundRead: shcnRoundAllowed,
                shcnConsolidatedRead: shcnConsAllowed,
                shcnMyScheduleRead: shcnScheduleAllowed,
                shcnClassMinutesRead: shcnMinutesAllowed,
                shcnFacultyReportRead: shcnReportAllowed,
                shcnRecommendationsRead: shcnRecommendationsAllowed,
              }
            : null,
        scholarship: scholarshipVal,
        failed,
        consolidatedError:
          shcnConsRes.status === 'rejected' ||
          (shcnConsRes.status === 'fulfilled' && shcnConsRes.value.error),
      });
    }

    void loadLegacyAccess();
    return () => {
      cancelled = true;
      abort.abort();
    };
  }, [client, authProfile, path, revision]);

  if (!probe || probe.path !== path) {
    return (
      <p role="status" aria-busy="true">
        Đang tải quyền phân hệ…
      </p>
    );
  }

  const resolved = resolveRoute(
    path,
    [...authProfile.functions],
    probe.access,
    probe.scholarship,
  );

  if (path === '/shcn/phan-cong-tong-hop' && resolved.kind === 'denied') {
    return (
      <ConsolidatedAccessState
        state={probe.consolidatedError || probe.failed ? 'error' : 'forbidden'}
        onRetry={() => setRevision((v) => v + 1)}
      />
    );
  }

  if (probe.failed && resolved.kind !== 'page') {
    return (
      <LegacyNotice
        ariaLabel="Khôi phục tải nội dung"
        title="Chưa tải được nội dung"
        message="Máy chủ chưa xác minh được quyền truy cập của phân hệ này."
        onRetry={() => setRevision((v) => v + 1)}
        onBackHome={onBackHome}
      />
    );
  }

  if (resolved.kind === 'denied') {
    return (
      <LegacyNotice
        ariaLabel="Thiếu quyền truy cập"
        title="Không có quyền truy cập"
        message="Bạn không có quyền truy cập trang này."
        onBackHome={onBackHome}
      />
    );
  }

  if (resolved.kind !== 'page') {
    return (
      <LegacyNotice
        ariaLabel="Không tìm thấy trang"
        title="Không tìm thấy trang"
        message="Trang này không có trong Cổng công tác sinh viên."
        onBackHome={onBackHome}
      />
    );
  }

  const ActiveFeature = featurePages[resolved.entry.feature];
  if (!ActiveFeature) {
    return (
      <LegacyNotice
        ariaLabel="Phân hệ chưa đăng ký"
        title="Phân hệ chưa sẵn sàng"
        message="Phân hệ này chưa được đăng ký giao diện."
        onBackHome={onBackHome}
      />
    );
  }

  const page = (
    <div data-workspace={resolved.entry.feature}>
      <ActiveFeature key={resolved.entry.id + ':' + resolved.entry.view} client={client} view={resolved.entry.view} />
    </div>
  );
  return probe.shcnInitial
    ? <ShcnInitialAccess.Provider value={probe.shcnInitial}>{page}</ShcnInitialAccess.Provider>
    : page;
}

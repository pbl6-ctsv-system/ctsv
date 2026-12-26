import { collection, problem } from './drl-browser.mjs';

export const classEndpoint = '/api/ctsv/drl/lop/lop-dot';
export function classFixture(options = {}) {
  const now = Date.now();
  let context = {
    classRoundId: '801', roundId: '601', semesterId: '2510', classId: '21', facultyId: '9',
    classCode: '25T1', className: '25T1', facultyName: 'Khoa Công nghệ thông tin', semesterName: 'Học kỳ I năm học 2025–2026',
    roundCode: 'DRL-2510-01', roundName: 'Đợt đánh giá học kỳ I', roundStatus: 'OPEN', classLeaderName: 'Nguyễn Minh An', advisorName: 'Trần Ngọc Bảo',
    selfStartAt: new Date(now - 172800000).toISOString(), commonSelfDeadline: new Date(now - 86400000).toISOString(),
    classStartAt: new Date(now - 3600000).toISOString(), classDeadline: new Date(now + 86400000).toISOString(), classLockedAt: null,
    advisorConfirmed: false, advisorConfirmedAt: null,
    studentCount: 2, selfConfirmedCount: 1, classScoredCount: 0, expiredUnconfirmedCount: 1, completedCount: 0, blockerCount: 1,
    scoreVisible: true, lockOverviewAvailable: true, serverTime: new Date(now).toISOString(), allowedActions: [], ...options.context,
  };
  const form = options.form ?? {
    formVersionId: '901', formCode: 'SYNTHETIC', formVersion: 1, baseFormVersionId: null, baseFormVersion: null,
    title: 'Phiếu đánh giá thử nghiệm', maxScore: '10.0', generalInstructions: 'Đối chiếu từng tiêu chí và kết quả lớp thống nhất.',
    groups: [{ groupId: '11', name: 'Ý thức học tập', displayOrder: 1, maxScore: '5.0', criteria: [
      { criterionId: '101', criterionCode: 'A', kind: 'SCORING', displayOrder: 1, outlineLabel: '1', content: 'Chuyên cần và thái độ học tập', maxScore: '5.0', parentCriterionId: null },
      { criterionId: '103', criterionCode: 'G', kind: 'GUIDANCE', displayOrder: 2, outlineLabel: null, content: 'Đối chiếu việc tham gia học tập.', maxScore: null, parentCriterionId: '101' },
    ] }, { groupId: '12', name: 'Tham gia hoạt động', displayOrder: 2, maxScore: '5.0', criteria: [
      { criterionId: '102', criterionCode: 'B', kind: 'SCORING', displayOrder: 1, outlineLabel: '2', content: 'Tham gia hoạt động tập thể', maxScore: '5.0', parentCriterionId: null },
    ] }], ratingThresholds: [{ minScore: '0.0', label: 'Chưa đạt' }],
  };
  const initialResult = { officeTotal: null, finalScore: null, classRating: null, finalRating: null, published: context.roundStatus === 'PUBLISHED' };
  let rows = [{
    ...initialResult,
    ballotId: '701', classRoundId: '801', studentId: '501', studentName: 'Nguyễn Minh An', studentCode: '00010001', selfConfirmed: true,
    selfConfirmedAt: new Date(now - 86400000).toISOString(), effectiveSelfDeadline: context.commonSelfDeadline, extendedDeadline: false,
    selfTotal: '4.0', classScored: false, classScoredAt: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null,
    blockingReasons: ['CLASS_SCORE_MISSING'], allowedActions: options.readOnly ? [] : ['update'],
  }, {
    ...initialResult,
    ballotId: '702', classRoundId: '801', studentId: '502', studentName: 'Trần Minh Bình', studentCode: '00010002', selfConfirmed: false,
    selfConfirmedAt: null, effectiveSelfDeadline: context.commonSelfDeadline, extendedDeadline: false, selfTotal: '0.0', classScored: false,
    classScoredAt: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null, blockingReasons: [], allowedActions: [],
  }];
  let scores = form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING')
    .map(row => ({ criterionId: row.criterionId, selfScore: ['101', '102'].includes(row.criterionId) ? '2.0' : '0.0', classScore: null })));
  if (options.ready) {
    context = { ...context, classScoredCount: 1, blockerCount: 0, allowedActions: ['lockClassScore'] };
    scores = scores.map(row => ({ ...row, classScore: '0.0' }));
    rows[0] = { ...rows[0], classScored: true, classScoredAt: new Date(now - 60000).toISOString(), classTotal: '0.0', finalScore: '0.0', blockingReasons: [] };
  }
  if (options.rows) rows = options.rows;
  context.readRoles = [options.readOnly ? 'gvcn' : 'lop_truong'];
  if (options.readOnly) context.lockOverviewAvailable = false;
  if (!context.scoreVisible) {
    context = { ...context, classScoredCount: null, expiredUnconfirmedCount: null, completedCount: null, blockerCount: null, lockOverviewAvailable: false };
    rows = rows.map(row => ({ ...row, ...initialResult, selfTotal: null, classScored: null, classScoredAt: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null, blockingReasons: [], allowedActions: [] }));
  }
  const calls = [], writes = [];
  let failReads = false;
  return { calls, writes, get context() { return context; }, set context(value) { context = value; }, get rows() { return rows; }, set rows(value) { rows = value; },
    get scores() { return scores; }, set scores(value) { scores = value; },
    async respond(route, url) {
      const method = route.request().method();
      if (!url.pathname.startsWith(classEndpoint)) return false;
      calls.push({ method, path: url.pathname, query: url.search });
      if (options.denied) return problem(route, 403, 'PERMISSION_DENIED');
      if (options.readDenied && method === 'GET') return problem(route, 403, 'PERMISSION_DENIED');
      if (failReads && method === 'GET') return problem(route, 500, 'INTERNAL_ERROR');
      if (url.pathname === classEndpoint && method === 'GET') {
        if (options.historyFailure && url.searchParams.get('roundLifecycle') === 'HISTORY') {
          return problem(route, 500, 'INTERNAL_ERROR');
        }
        const item = url.searchParams.get('roundLifecycle') === 'HISTORY' ? { ...context, roundName: 'Đợt đã công bố', roundStatus: 'PUBLISHED', lockOverviewAvailable: false, allowedActions: [] } : context;
        const items = options.pagedClasses ? [...Array.from({ length: 20 }, (_, index) => ({ ...item, classRoundId: String(900 + index), roundId: String(700 - index), className: 'Lớp thử nghiệm ' + (index + 1) })), item] : [item];
        return route.fulfill({ json: collection(url, options.empty ? [] : items, [], { scope: 'LOP' }) });
      }
      if (url.pathname === classEndpoint + '/801' && method === 'GET') return route.fulfill({ json: { ...context, serverTime: new Date().toISOString() } });
      if (url.pathname === classEndpoint + '/801/phieu' && method === 'GET') {
        let selected = rows;
        const status = url.searchParams.get('status') ?? 'ALL';
        if (options.deniedStatus === status) return status === 'BLOCKING'
          ? problem(route, 404, 'RESOURCE_NOT_FOUND') : problem(route, 403, 'PERMISSION_DENIED');
        if (status === 'BLOCKING') selected = selected.filter(row => row.blockingReasons.length);
        if (status === 'WAITING_SELF') selected = selected.filter(row => !row.selfConfirmed);
        if (status === 'WAITING_CLASS') selected = selected.filter(row => row.selfConfirmed && !row.classScored);
        if (status === 'CLASS_SAVED') selected = selected.filter(row => row.classScored);
        const keyword = url.searchParams.get('keyword');
        if (keyword) selected = selected.filter(row => (row.studentName + row.studentCode).includes(keyword));
        return route.fulfill({ json: collection(url, selected, [], { scope: 'LOP' }) });
      }
      if (url.pathname.match(/\/801\/phieu\/[0-9]+$/) && method === 'GET') {
        if (!context.scoreVisible) return problem(route, 403, 'ACTION_FORBIDDEN_IN_STATE');
        const row = rows.find(row => url.pathname.endsWith('/' + row.ballotId));
        if (!row) return problem(route, 404, 'RESOURCE_NOT_FOUND');
        if (options.delayedBallot === row.ballotId && options.detailReadDelay) await options.detailReadDelay;
        return route.fulfill({ json: { ...row, classContext: context, form, scores: row.selfConfirmed ? scores : scores.map(score => ({ ...score, selfScore: null, classScore: null })), serverTime: new Date().toISOString() } });
      }
      if (url.pathname === classEndpoint + '/801/phieu/701/diem' && method === 'PUT') {
        const body = route.request().postDataJSON(); writes.push({ method, body, headers: route.request().headers() });
        if (options.holdWrite) await options.holdWrite;
        if (context.classLockedAt) return problem(route, 409, 'DRL_CLASS_RESULT_LOCKED');
        if (options.uncertainStatus && !options.commitBeforeError) return problem(route, options.uncertainStatus, 'INTERNAL_ERROR');
        if (options.writeError) return problem(route, 400, 'DRL_SCORE_DETAIL_INVALID', 'Điểm lớp không hợp lệ.', { errors: [{ scope: 'CELL', criterionId: '101', groupId: '11', column: 'CLASS', ballotId: '701', message: 'Điểm cần điều chỉnh.' }] });
        if (options.issueScope) return problem(route, 400, 'DRL_SCORE_TOTAL_EXCEEDED', 'Tổng điểm vượt trần.', { errors: [{ scope: options.issueScope, ...(options.issueScope === 'GROUP' ? { groupId: '11' } : {}), column: 'CLASS', ballotId: '701', message: 'Tổng điểm cần điều chỉnh.' }] });
        scores = body.scores.map(input => ({ criterionId: input.criterionId, selfScore: scores.find(row => row.criterionId === input.criterionId).selfScore, classScore: input.classScore === null ? '0.0' : (Math.round(Number(input.classScore) * 10) / 10).toFixed(1) }));
        const total = scores.reduce((sum, score) => sum + Number(score.classScore), 0).toFixed(1);
        rows = rows.map(row => row.ballotId === '701' ? { ...row, classScored: true, classScoredAt: new Date().toISOString(), classTotal: total, finalScore: total, blockingReasons: [] } : row);
        context = { ...context, classScoredCount: 1, blockerCount: 0, allowedActions: options.readOnly ? [] : ['lockClassScore'] };
        failReads = !!options.failReadAfterWrite;
        if (options.uncertainWrite || options.uncertainStatus) return problem(route, options.uncertainStatus ?? 504, 'UPSTREAM_TIMEOUT');
        return route.fulfill({ status: 204 });
      }
      if (url.pathname === classEndpoint + '/801/chot-diem' && method === 'POST') {
        writes.push({ method, body: null, headers: route.request().headers() });
        if (options.holdLock) await options.holdLock;
        if (options.lockConflict) {
          context = { ...context, classScoredCount: 0, blockerCount: 1, allowedActions: [] };
          rows[0] = { ...rows[0], classScored: false, classScoredAt: null, classTotal: null, finalScore: null, blockingReasons: ['CLASS_SCORE_MISSING'] };
          return problem(route, 409, 'DRL_CLASS_LOCK_NOT_READY');
        }
        if (options.uncertainLockStatus && !options.commitLockBeforeError) {
          failReads = !!options.failReadAfterLock;
          return problem(route, options.uncertainLockStatus, 'INTERNAL_ERROR');
        }
        if (context.blockerCount) return problem(route, 409, 'DRL_CLASS_LOCK_NOT_READY');
        context = { ...context, classLockedAt: new Date().toISOString(), lockOverviewAvailable: false, completedCount: 2, allowedActions: [] };
        rows = rows.map(row => ({ ...row, finalScore: row.selfConfirmed ? row.classTotal : '0.0', lockedClassTotal: row.selfConfirmed ? row.classTotal : '0.0', classTotal: row.selfConfirmed ? row.classTotal : '0.0', lockedClassScoreSource: row.selfConfirmed ? 'LT_CHAM' : 'KHONG_TU_DANH_GIA', allowedActions: [] }));
        failReads = !!options.failReadAfterLock;
        if (options.uncertainLockStatus) return problem(route, options.uncertainLockStatus, 'UPSTREAM_TIMEOUT');
        return route.fulfill({ status: 204 });
      }
      return problem(route, 404, 'RESOURCE_NOT_FOUND');
    }, recover() { failReads = false; },
  };
}

import { collection, problem } from './drl-browser.mjs';
import { DRAFT_ROUND_ID, OPEN_ROUND_ID, PUBLISHED_ROUND_ID, makeOverview, makeRoundDetail } from './round-fixtures.mjs';

const faculties = ['Công nghệ thông tin', 'Điện tử Viễn thông', 'Cơ khí', 'Điện', 'Công nghệ nhiệt điện lạnh',
  'Hóa', 'Kiến trúc', 'Môi trường', 'Xây dựng dân dụng và công nghiệp'];

function group(index, curriculumType, cohortCode = '22') {
  const f = index % 9;
  return {
    evaluationClassId: String(801 + index),
    evaluationClassName: ['22T_DT1', '22T_GHEP1', '22CK1'][index] ?? `Lớp ${index + 1}`,
    facultyId: String((f + 1) * 10), facultyName: faculties[f],
    classType: index === 1 ? 'COMBINED' : 'REGULAR', cohortId: cohortCode, cohortCode,
    curriculumType, studentIds: [], ballotIds: [],
  };
}

// 9 faculties × 44 classes. 140 classes have 36 students and the others have 35.
function school() {
  let next = 10001;
  return Array.from({ length: 396 }, (_, i) => ({
    ...group(i, i % 2 ? 'CN' : 'KS', String(21 + i % 4)),
    studentIds: Array.from({ length: i < 140 ? 36 : 35 }, () => String(next++)),
  }));
}

const small = [
  { ...group(0, 'CN'), studentIds: ['10001'] },
  { ...group(0, 'KS'), studentIds: ['10002'] },
  { ...group(0, 'UNSPECIFIED', '23'), studentIds: ['10003'] },
  { ...group(1, 'KS'), studentIds: ['10004'] },
];

function rosterIndex(groups, attached, saved) {
  return groups.flatMap(g => {
    const studentIds = g.studentIds.filter(id => attached.has(id) === saved);
    return studentIds.length ? [{ ...g, studentIds, ballotIds: saved ? studentIds.map(id => '9' + id) : [] }] : [];
  });
}

function scope(groups) {
  return {
    studentCount: groups.reduce((count, g) => count + g.studentIds.length, 0),
    classCount: new Set(groups.map(g => g.evaluationClassId)).size,
    facultyCount: new Set(groups.map(g => g.facultyId)).size,
  };
}

function fold(s) {
  return s.normalize('NFD').replace(/\p{Diacritic}/gu, '').replace(/đ/gi, 'd').toLowerCase();
}

function studentDetails(groups, attached, url, saved, status) {
  const classId = url.searchParams.get('evaluationClassId');
  const keyword = fold(url.searchParams.get('keyword') ?? '');
  return groups.filter(g => !classId || g.evaluationClassId === classId).flatMap(g => {
    const { studentIds, ballotIds, ...fields } = g;
    return studentIds.filter(id => !saved || attached.has(id)).map(id => {
      const name = ['Nguyễn Văn An', 'Trần Thị Bình', 'Phạm Quốc Cường', 'Hoàng Gia Dũng', 'Võ Thành Đạt'][Number(id) - 10001];
      const merged = g.classType === 'COMBINED';
      return {
        ...fields, studentId: id, studentName: name ?? 'Sinh viên ' + id, studentCode: String(102210000 + Number(id)),
        trainingClassId: merged ? '855' : g.evaluationClassId,
        trainingClassName: merged ? '22T_DT2' : g.evaluationClassName, allowedActions: [],
        ...saved ? { ballotId: '9' + id, classRoundId: '7' + g.evaluationClassId,
          ...(status === 'OPEN' ? { confirmed: id === '10001' } : {}) }
          : { reason: attached.has(id) ? 'ALREADY_IN_ROUND' : 'ELIGIBLE' },
      };
    }).filter(c => fold(c.studentName).includes(keyword) || c.studentCode.includes(keyword));
  });
}

const advisor = { id: '802', code: 'CB802', name: 'Nguyễn Hải Nam', allowedActions: [], sourceAssigned: true };
const leader = { id: '10004', code: '102220004', name: 'Hoàng Gia Dũng', allowedActions: [] };
const representative = { id: '902', code: 'TK20', name: 'PGS.TS Lê Thành Long', allowedActions: [] };

function removedScopes(before, after, id, name) {
  const names = new Map(before.map(g => [g[id], g[name]]));
  for (const g of after) names.delete(g[id]);
  return Array.from(names, ([id, name]) => ({ id, name }));
}

export function rosterScenario({
  status = 'DRAFT', initial = [], fullSchool = false, expired = false, suggestions = false,
  previewDrift = false, splitClass = false, openingAt,
} = {}) {
  const roundId = { DRAFT: DRAFT_ROUND_ID, OPEN: OPEN_ROUND_ID, PUBLISHED: PUBLISHED_ROUND_ID }[status];
  const rounds = '/api/ctsv/drl/quan-ly/dot';
  const root = rounds + '/' + roundId;
  let groups = fullSchool ? school() : [...small];
  if (splitClass) groups.push({ ...group(1, 'KS'), studentIds: ['10005'] });
  const attached = new Set(initial);
  let changeToken = 'a'.repeat(64);
  let deleted = false;
  let extraClass = false;
  let schedule;
  const receipts = new Map();
  const requests = [];
  const writes = [];
  const failures = [];

  function details() {
    const data = makeRoundDetail({ roundId, status,
      scope: { ...scope(rosterIndex(groups, attached, true)), missingCount: 0 } });
    if (status === 'DRAFT' && attached.size === 0) data.allowedActions.push('delete');
    if (schedule) {
      data.schedule = schedule;
      data.scheduleTag = '"extended-schedule"';
    }
    if (expired) data.schedule = {
      selfStartAt: '2024-01-01T00:00:00Z', commonSelfDeadline: '2024-02-01T00:00:00Z',
      classStartAt: '2024-02-01T00:00:00Z', classDeadline: '2024-03-01T00:00:00Z',
    };
    return data;
  }

  async function handleApi(route, url) {
    const req = route.request();
    const method = req.method();
    const headers = req.headers();
    const key = headers['idempotency-key'];
    const etag = headers['if-match'];
    if (deleted && url.pathname === rounds && method === 'GET') {
      return route.fulfill({ json: collection(url, [], ['create'], { academicYears: [] }) });
    }
    if (url.pathname === root && method === 'GET' && !deleted) {
      if (failures[0] === 'DETAIL_UNAVAILABLE') {
        failures.shift();
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      }
      const tag = attached.size ? '"round"' : '"round-empty"';
      return route.fulfill({ headers: status === 'PUBLISHED' ? {} : { ETag: tag }, json: details() });
    }
    if (url.pathname === root && method === 'DELETE' && !deleted && status === 'DRAFT' && !attached.size) {
      writes.push({ method, etag, body: req.postDataJSON() });
      if (etag !== '"round-empty"') return problem(route, 412, 'ETAG_MISMATCH');
      deleted = true;
      return route.fulfill({ status: 204 });
    }
    if (url.pathname === root + '/lich' && method === 'PATCH' && status === 'OPEN') {
      if (etag !== details().scheduleTag) return problem(route, 412, 'ETAG_MISMATCH');
      schedule = req.postDataJSON().schedule;
      return route.fulfill({ headers: { ETag: '"extended"' }, json: details() });
    }
    if (url.pathname === root + '/phan-cong' && method === 'GET') {
      requests.push({ path: '/phan-cong', method });
      return route.fulfill({ json: makeOverview(details()), headers: status === 'DRAFT' ? { ETag: '"overview"' } : {} });
    }
    const base = root + '/danh-sach-xet';
    if (!url.pathname.startsWith(base)) return false;
    const path = url.pathname.slice(base.length);
    const body = method === 'GET' ? null : req.postDataJSON();
    const request = { path, method, query: Object.fromEntries(url.searchParams), key, etag, body };
    requests.push(request);
    if (method === 'GET') {
      if (path === '/bien-nhan') {
        const receipt = receipts.get(key);
        return receipt ? route.fulfill({ json: receipt }) : problem(route, 404, 'RESOURCE_NOT_FOUND');
      }
      if (path === '/tong-hop') {
        return route.fulfill({ json: { roundId, groups: rosterIndex(groups, attached, true) } });
      }
      if (path === '/tong-hop-lop' && request.query.compact === 'true' && status !== 'PUBLISHED') {
        if (expired) return problem(route, 409, 'DRL_ROSTER_WINDOW_CLOSED');
        return route.fulfill({ json: { roundId, groups: rosterIndex(groups, attached, false) } });
      }
      if (!path || path === '/ung-vien') {
        const rows = studentDetails(groups, attached, url, !path, status);
        return route.fulfill({ json: collection(url, rows, path ? ['create'] : [], { roundId }) });
      }
      if (path === '/lua-chon-phan-cong') {
        const options = { LEADER: [request.query.scopeId === '803'
          ? { id: '10005', code: '102220005', name: 'Võ Thành Đạt', allowedActions: [] } : leader],
        REPRESENTATIVE: [representative], ADVISOR: [advisor] }[request.query.role];
        if (request.query.advisorScope === 'ALL_FACULTIES') {
          options.push({ id: '809', code: 'CB809', name: 'Trần Quang Huy', allowedActions: [] });
        }
        return route.fulfill({ json: collection(url, options, [], { roundId }) });
      }
      return false;
    }

    const add = body.addStudentIds ?? body.selection.studentIds;
    const remove = (body.removeBallotIds ?? []).map(id => id.slice(1));
    if (path === '/kiem-tra') {
      if (body.removeBallotIds) {
        if (openingAt === 'preview' && status === 'DRAFT') {
          status = 'OPEN';
          return problem(route, 409, 'DRL_ROUND_CHANGE_FORBIDDEN');
        }
        if (previewDrift && add.includes('10003')) {
          groups = groups.filter(g => !g.studentIds.includes('10003'));
          return problem(route, 409, 'DRL_ROSTER_SCOPE_CHANGED');
        }
        const before = rosterIndex(groups, attached, true);
        const next = new Set([...attached, ...add]);
        for (const id of remove) next.delete(id);
        const after = rosterIndex(groups, next, true);
        const removedClasses = removedScopes(before, after, 'evaluationClassId', 'evaluationClassName');
        // A legacy class with no ballots can be removed with its faculty.
        if (!next.size) removedClasses.push({ id: '998', name: 'Lớp cũ trống' });
        return route.fulfill({ json: {
          changeToken,
          addedCount: add.length, removedCount: remove.length, ...scope(after),
          removedClasses,
          removedFaculties: removedScopes(before, after, 'facultyId', 'facultyName'),
        } });
      }
      const facultyScopes = [], classScopes = [];
      if (status === 'DRAFT') {
        const selected = rosterIndex(groups, new Set(add), true);
        const faculties = new Map(selected.map(g => [g.facultyId, g]));
        const classes = new Map(selected.map(g => [g.evaluationClassId, g]));
        for (const g of faculties.values()) {
          facultyScopes.push({ facultyId: g.facultyId, name: g.facultyName, facultyRoundId: null,
            representativeStaffId: null });
        }
        for (const g of classes.values()) {
          classScopes.push({ evaluationClassId: g.evaluationClassId, name: g.evaluationClassName,
            facultyId: g.facultyId, classRoundId: null, leaderStudentId: null, advisorStaffId: null });
        }
      } else if (add.includes('10004')) {
        facultyScopes.push({ facultyId: '20', name: faculties[1], facultyRoundId: null,
          representativeStaffId: null, suggestedRepresentative: suggestions ? representative : null });
        classScopes.push({ evaluationClassId: '802', name: '22T_GHEP1', facultyId: '20', classRoundId: null,
          leaderStudentId: null, advisorStaffId: null,
          suggestedLeader: suggestions ? leader : null, suggestedAdvisor: suggestions ? advisor : null });
      }
      if (extraClass) classScopes.push({ evaluationClassId: '803', name: '22T_DT2', facultyId: '20',
        classRoundId: null, leaderStudentId: null, advisorStaffId: null });
      return route.fulfill({ json: { consideredCount: add.length, eligibleCount: add.length,
        skippedCount: 0, skippedByReason: {}, facultyScopes, classScopes } });
    }
    if (path || !['POST', 'PATCH'].includes(method)) return false;
    writes.push(request);
    if (openingAt === 'commit' && status === 'DRAFT') {
      status = 'OPEN';
      return problem(route, 409, 'DRL_ROUND_CHANGE_FORBIDDEN');
    }
    const failure = failures[0] === 'DETAIL_UNAVAILABLE' ? undefined : failures.shift();
    if (failure === 503) return problem(route, 503, 'SYNC_IN_PROGRESS');
    if (failure === 'KEY_REUSED') return problem(route, 409, 'IDEMPOTENCY_KEY_REUSED');
    if (failure === 'WINDOW_CLOSED') return problem(route, 409, 'DRL_ROSTER_WINDOW_CLOSED');
    if (failure === 408) return problem(route, 408, 'REQUEST_FAILED');
    if (failure === 409) {
      changeToken = 'b'.repeat(64);
      return problem(route, 409, 'DRL_ROSTER_SCOPE_CHANGED');
    }
    if (failure === 422) {
      extraClass = true;
      groups = groups.map(g => g.studentIds.includes('10005')
        ? { ...g, evaluationClassId: '803', evaluationClassName: '22T_DT2', classType: 'REGULAR' } : g);
      return problem(route, 422, 'DRL_ROSTER_ASSIGNMENT_REQUIRED', 'Phát sinh lớp mới.', [
        { scope: 'FIELD', field: 'classAssignments.803.leaderStudentId', code: 'REQUIRED', message: 'Thiếu Lớp trưởng cho lớp 22T_DT2.' },
        { scope: 'FIELD', field: 'classAssignments.803.advisorStaffId', code: 'REQUIRED', message: 'Thiếu GVCN cho lớp 22T_DT2.' },
      ]);
    }
    const receipt = { roundId, committedAt: '2026-12-19T03:00:00Z', firstSave: attached.size === 0 && add.length > 0,
      consideredCount: add.length + remove.length, addedCount: add.length, skippedCount: 0, skippedByReason: {},
      removedCount: remove.length };
    for (const id of add) attached.add(id);
    for (const id of remove) attached.delete(id);
    receipts.set(key, receipt);
    if (failure === 500) return problem(route, 500, 'INTERNAL_ERROR', 'Mất phản hồi sau khi lưu.');
    return route.fulfill({ headers: { 'Idempotency-Replayed': 'false' }, json: receipt });
  }

  return { handleApi, roundId, requests, writes, failures };
}

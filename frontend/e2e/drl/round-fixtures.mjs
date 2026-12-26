// Shared sample round fixtures for DRL rounds & roster E2E suites.
export const OPEN_ROUND_ID = '9007199254740993';
export const DRAFT_ROUND_ID = '9007199254740994';
export const PUBLISHED_ROUND_ID = '9007199254740995';

export function makeRoundDetail(overrides = {}) {
  const semesterId = overrides.semesterId ?? '2520';
  const status = overrides.status ?? 'OPEN';
  return {
    roundId: OPEN_ROUND_ID,
    roundCode: 'DRL-2520-01',
    title: 'Đánh giá ĐRL học kỳ II năm học 2025–2026',
    semesterId,
    semesterCode: semesterId,
    semesterName: semesterId === '2510' ? 'Học kỳ I năm học 2025–2026' : 'Học kỳ II năm học 2025–2026',
    formVersionId: '41',
    formCode: 'RL2120',
    formVersion: 1,
    formTitle: 'Biểu mẫu ĐRL chuẩn RL2120',
    status,
    publishedAt: status === 'PUBLISHED' ? '2026-01-19T17:30:00.0000000Z' : null,
    scheduleTag: status === 'PUBLISHED' ? undefined : `"schedule-${overrides.roundId ?? OPEN_ROUND_ID}"`,
    allowedActions: status === 'PUBLISHED' ? [] : ['update'],
    schedule: {
      selfStartAt: '2099-03-01T17:00:00.1234567Z',
      commonSelfDeadline: '2099-03-10T16:59:00.0000000Z',
      classStartAt: '2099-03-11T00:00:00.0000000Z',
      classDeadline: '2099-03-20T16:59:00.0000000Z',
    },
    ...overrides,
  };
}

export function createSampleRounds({
  nextTag = (_kind, id) => `"drl-round-${id}-v1-0001"`,
  draftOverrides = {},
  extraRounds = [],
} = {}) {
  const details = [
    makeRoundDetail({ roundId: OPEN_ROUND_ID }),
    makeRoundDetail({
      roundId: DRAFT_ROUND_ID,
      roundCode: 'DRL-2510-02',
      title: 'Đánh giá ĐRL bổ sung học kỳ I',
      semesterId: '2510',
      status: 'DRAFT',
      schedule: {
        selfStartAt: '2020-01-01T00:00:00.0000000Z',
        commonSelfDeadline: '2020-01-05T16:59:00.0000000Z',
        classStartAt: '2020-01-06T00:00:00.0000000Z',
        classDeadline: '2099-05-01T16:59:00.0000000Z',
      },
      ...draftOverrides,
    }),
    makeRoundDetail({
      roundId: PUBLISHED_ROUND_ID,
      roundCode: 'DRL-2510-01',
      title: 'Đánh giá ĐRL học kỳ I năm học 2025–2026',
      semesterId: '2510',
      status: 'PUBLISHED',
      schedule: {
        selfStartAt: '2025-12-01T00:00:00.0000000Z',
        commonSelfDeadline: '2025-12-10T16:59:00.0000000Z',
        classStartAt: '2025-12-11T00:00:00.0000000Z',
        classDeadline: '2025-12-20T16:59:00.0000000Z',
      },
    }),
    ...extraRounds,
  ];
  return new Map(
    details.map(detail => [
      detail.roundId,
      { detail, etag: detail.status === 'PUBLISHED' ? null : nextTag('round', detail.roundId) },
    ]),
  );
}

// A one-class round with the same public shape as GET /phan-cong. Only DRAFT has an opening snapshot.
export function makeOverview(round, { missing = false } = {}) {
  const { roundId, status, title, semesterCode, semesterName, formCode, formVersion, schedule } = round;
  const ballotCount = round.scope?.studentCount ?? 35;
  const expired = Date.parse(schedule.commonSelfDeadline) <= Date.now();
  const started = Date.parse(schedule.selfStartAt) <= Date.now();
  const allowedActions = status === 'DRAFT' ? ['update'] : status === 'OPEN' ? ['reassign'] : [];
  const common = { roundId, status, facultyRoundId: '5001', allowedActions };
  function position(id, name) {
    return {
      assigned: id ? { id, name, code: id, allowedActions: [] } : null,
      issue: id ? null : 'MISSING', blockedBy: null, allowedActions,
    };
  }
  return {
    roundId, status, ballotCount,
    allowedActions: status === 'DRAFT' && ballotCount > 0 && !missing && !expired ? ['open'] : [],
    opening: status === 'DRAFT'
      ? { title, semesterCode, semesterName, formCode, formVersion, schedule, expired, started }
      : undefined,
    facultyScopes: ballotCount === 0 ? [] : [{
      ...common, facultyId: '101', name: 'Công nghệ thông tin', representative: position('201', 'Lê Nguyễn Nam'),
    }],
    classScopes: ballotCount === 0 ? [] : [{
      ...common, classRoundId: '6001', evaluationClassId: '301', name: '22T_DT1', ballotCount,
      advisorConfirmed: false, advisorConfirmedAt: null,
      leader: missing ? position() : position('203', 'Nguyễn An'),
      advisor: position('202', 'Trần Văn Linh'),
    }],
  };
}

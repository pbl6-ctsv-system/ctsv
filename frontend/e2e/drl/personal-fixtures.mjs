import { collection, problem } from './drl-browser.mjs';

export const endpoint = '/api/ctsv/drl/ca-nhan/phieu';
export function personalFixture(options = {}) {
  const now = Date.now();
  const form = {
    formVersionId: '901', formCode: 'SYNTHETIC', formVersion: 1, baseFormVersionId: null,
    baseFormVersion: null, title: 'Phiếu đánh giá thử nghiệm', maxScore: '10.0',
    generalInstructions: 'Tự đối chiếu điểm và hướng dẫn trước khi xác nhận.', allowedActions: [],
    groups: [{ groupId: '11', name: 'Ý thức học tập', displayOrder: 1, maxScore: '5.0', criteria: [
      { criterionId: '101', criterionCode: 'A', kind: 'SCORING', displayOrder: 1, outlineLabel: '1', content: 'Chuyên cần và thái độ học tập', maxScore: '5.0', parentCriterionId: null },
      { criterionId: '103', criterionCode: 'G', kind: 'GUIDANCE', displayOrder: 2, outlineLabel: null, content: 'Đối chiếu việc tham gia học tập.', maxScore: null, parentCriterionId: '101' },
    ] }, { groupId: '12', name: 'Tham gia hoạt động', displayOrder: 2, maxScore: '5.0', criteria: [
      { criterionId: '102', criterionCode: 'B', kind: 'SCORING', displayOrder: 1, outlineLabel: '2', content: 'Tham gia hoạt động tập thể', maxScore: '5.0', parentCriterionId: null },
    ] }], ratingThresholds: [{ minScore: '0.0', label: 'Chưa đạt' }],
  };
  if (options.fullForm) {
    form.title = 'Phiếu tự đánh giá kết quả rèn luyện của sinh viên học kỳ I năm học 2025–2026';
    form.maxScore = '100.0';
    form.generalInstructions = 'Đối chiếu mức độ tham gia thực tế với từng tiêu chí và hướng dẫn. Bốn nhóm đầu có tổng trần 90 điểm. Nhóm V dành tối đa 10 điểm cho chức trách đủ điều kiện, do sinh viên và lớp đối chiếu bên ngoài hệ thống.';
    form.groups[0].maxScore = '20.0';
    form.groups[1].maxScore = '25.0';
    let guidance = 1;
    for (let g = 3; g <= 5; g++) {
      const group = { groupId: String(10 + g), name: ['Ý thức chấp hành nội quy và quy chế của nhà trường', 'Ý thức tham gia hoạt động chính trị, xã hội và phục vụ cộng đồng', 'Trách nhiệm công dân và chức trách được giao'][g - 3], displayOrder: g, maxScore: g === 5 ? '10.0' : g === 4 ? '25.0' : '20.0', criteria: [] };
      for (let n = 1; n <= (g === 5 ? 4 : 5); n++) {
        const criterionId = String(g * 100 + n);
        group.criteria.push({ criterionId, criterionCode: `S${g}${n}`, kind: 'SCORING', displayOrder: n * 10, outlineLabel: String(n), content: `Tham gia đầy đủ các hoạt động theo kế hoạch của lớp, khoa và nhà trường, thực hiện trách nhiệm được giao trong học kỳ (tiêu chí ${n})`, maxScore: g === 5 ? '2.5' : '5.0', parentCriterionId: null });
        for (let note = 1; note <= 3 && guidance < 36; note++) {
          group.criteria.push({ criterionId: `${criterionId}${note}`, criterionCode: `G${g}${n}${note}`, kind: 'GUIDANCE', displayOrder: n * 10 + note, outlineLabel: null, content: 'Sinh viên tự đối chiếu mức độ thực hiện, kết quả tham gia và trách nhiệm cá nhân, căn cứ theo hướng dẫn được thông báo trong học kỳ. Lớp xem xét điều kiện và minh chứng bên ngoài hệ thống.', maxScore: null, parentCriterionId: criterionId });
          guidance++;
        }
      }
      form.groups.push(group);
    }
  }
  let detail = {
    ballotId: '701', roundId: '601', semesterId: '2510', semesterCode: '2510', roundCode: 'DRL-2510-01', roundName: 'Đợt đánh giá học kỳ I', semesterName: 'Học kỳ I năm học 2025–2026',
    roundStatus: 'OPEN', selfStartAt: new Date(now - 86400000).toISOString(), effectiveSelfDeadline: new Date(now + 86400000).toISOString(),
    selfConfirmed: false, selfConfirmedAt: null, classLockedAt: null, extendedDeadline: false,
    officeTotal: null, finalScore: null, classRating: null, finalRating: null, published: false, adjustmentReason: null, adjustedAt: null,
    draftState: 'NOT_SAVED', selfTotal: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null, allowedActions: ['update', 'submit'], form,
    scores: form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING').map(row => ({ criterionId: row.criterionId, selfScore: null }))), draftTotal: null,
    studentName: 'Nguyễn Minh An', studentCode: '00010001', className: '25T_Nhóm thử nghiệm', serverTime: new Date(now).toISOString(),
    ...options.detail,
  };
  const writes = [];
  let failReads = false;
  const item = () => { const { form, scores, draftTotal, studentName, studentCode, className, serverTime, ...result } = detail; return result; };
  return {
    writes, get detail() { return detail; }, set detail(value) { detail = value; },
    async respond(route, url) {
      const method = route.request().method();
      if (method === 'GET' && url.pathname === endpoint) {
        const items = [item()];
        if (options.second) items.push({ ...item(), ballotId: '702', roundName: 'Đợt bổ sung' });
        if (options.paged) for (let i = 1; i <= 20; i++) items.push({ ...item(), ballotId: String(701 + i), roundName: 'Đợt thử nghiệm ' + i });
        const selected = url.searchParams.get('roundLifecycle') === 'HISTORY'
          ? [{ ...item(), ballotId: '799', roundStatus: 'PUBLISHED', published: true, roundName: 'Đợt đã công bố', allowedActions: [], selfTotal: '8.0', selfConfirmed: true, draftState: 'CONFIRMED' }]
          : items;
        return route.fulfill({ json: collection(url, options.empty ? [] : selected, [], { scope: 'CA_NHAN' }) });
      }
      if (method === 'GET' && url.pathname === endpoint + '/702' && options.second) return route.fulfill({ json: { ...detail, ballotId: '702', roundName: 'Đợt bổ sung', studentName: 'Trần Ngọc Bảo', scores: [{ criterionId: '101', selfScore: '4.0' }, { criterionId: '102', selfScore: null }], draftState: 'SAVED', draftTotal: '4.0' } });
      if (method === 'GET' && url.pathname === endpoint + '/701') {
        if (options.readDelay) await options.readDelay;
        if (options.readDenied) return problem(route, 403, 'PERMISSION_DENIED');
        if (failReads) return problem(route, 500, 'INTERNAL_ERROR');
        return route.fulfill({ json: { ...detail, serverTime: new Date().toISOString() } });
      }
      if (method === 'GET' && url.pathname === endpoint + '/799') return route.fulfill({ json: { ...detail, ballotId: '799', roundStatus: 'PUBLISHED', published: true, roundName: 'Đợt đã công bố', selfTotal: '8.0', selfConfirmed: true, draftState: 'CONFIRMED', allowedActions: [] } });
      if (method === 'GET' && url.pathname.startsWith(endpoint + '/')) return problem(route, 404, 'RESOURCE_NOT_FOUND');
      if ((method === 'PUT' || method === 'POST') && url.pathname.startsWith(endpoint + '/701/')) {
        writes.push({ method, body: route.request().postDataJSON(), headers: route.request().headers() });
        if (options.holdWrite) await options.holdWrite;
        if (detail.selfConfirmed) return problem(route, 409, 'DRL_INDIVIDUAL_SCORE_CONFIRMED');
        if (options.dropBeforeCommit) return route.abort('connectionreset');
        if (options.uncertainStatus && !options.commitBeforeError) return problem(route, options.uncertainStatus, 'INTERNAL_ERROR');
        if (options.writeError) return problem(route, 400, 'DRL_SCORE_DETAIL_INVALID', 'Điểm không hợp lệ.', { errors: [{ scope: 'CELL', criterionId: '101', groupId: '11', column: 'SELF', ballotId: '701', message: 'Điểm cần điều chỉnh.' }] });
        if (options.issueScope) return problem(route, 400, 'DRL_SCORE_TOTAL_EXCEEDED', 'Tổng điểm vượt trần.', { errors: [{ scope: options.issueScope, ...(options.issueScope === 'GROUP' ? { groupId: '11' } : {}), column: 'SELF', ballotId: '701', message: 'Tổng điểm cần điều chỉnh.' }] });
        const confirm = method === 'POST';
        const scores = writes.at(-1).body.scores.map(row => ({ ...row, selfScore: row.selfScore === null ? confirm ? '0.0' : null : (Math.round(Number(row.selfScore) * 10) / 10).toFixed(1) }));
        const total = scores.reduce((sum, row) => sum + Number(row.selfScore ?? 0), 0).toFixed(1);
        detail = { ...detail, scores, draftTotal: total, draftState: confirm ? 'CONFIRMED' : 'SAVED', selfConfirmed: confirm,
          selfConfirmedAt: confirm ? new Date().toISOString() : null, selfTotal: confirm ? total : null, allowedActions: confirm ? [] : ['update', 'submit'] };
        failReads = !!options.failReadAfterWrite;
        if (options.uncertainStatus) return problem(route, options.uncertainStatus, 'UPSTREAM_TIMEOUT');
        if (options.dropWrite) return route.abort('connectionreset');
        return route.fulfill({ status: 204 });
      }
      return false;
    },
    recover() { failReads = false; },
  };
}

import { createHash } from 'node:crypto';
import { collection, openDrlSession, problem, drlSuite, screenChecks } from '../drl-browser.mjs';
import { OPEN_ROUND_ID, createSampleRounds, makeRoundDetail } from '../round-fixtures.mjs';
import { pdfBytes } from '../pdf-fixture.mjs';

const bytes = pdfBytes('DRL REVIEW');
const summaryBytes = pdfBytes('DRL REVIEW SUMMARY', true, true);
const reviewPdf = { documentId: '11', fileId: '21', fileName: 'signed.pdf', size: String(bytes.length),
  sha256: createHash('sha256').update(bytes).digest('hex'), pageCount: 1,
  contentType: 'application/pdf', allowedActions: ['viewAttachment', 'downloadPdf'] };
const summaryPdf = { ...reviewPdf, documentId: '12', fileId: '22', pageCount: 2,
  size: String(summaryBytes.length), sha256: createHash('sha256').update(summaryBytes).digest('hex') };
const path = '/quan-ly/drl/dot';
const base = '/api/ctsv/drl/quan-ly/dot';
const output = '../target/drl-103-ui';
const harness = drlSuite(output);

function scenario() {
  let progressRows;
  const rounds = createSampleRounds();
  const empty = { studentCount: 0, classCount: 0, facultyCount: 0, missingCount: 0 };
  for (const entry of rounds.values()) {
    const draft = entry.detail.status === 'DRAFT';
    entry.detail.scope = draft ? empty : { studentCount: 14000, classCount: 396, facultyCount: 9, missingCount: 0 };
    if (draft) entry.detail.allowedActions = ['update', 'delete'];
  }
  const terms = [
    { semesterId: '2610', semesterCode: '2610', semesterName: 'Học kỳ I năm học 2026–2027', allowedActions: [] },
    { semesterId: '2520', semesterCode: '2520', semesterName: 'Học kỳ II năm học 2025–2026', allowedActions: [] },
    { semesterId: '2510', semesterCode: '2510', semesterName: 'Học kỳ I năm học 2025–2026', allowedActions: [] },
  ];
  const form = {
    formVersionId: '41', formCode: 'RL2120', formVersion: 1, baseFormVersionId: null, baseFormVersion: null,
    title: 'Biểu mẫu ĐRL chuẩn RL2120', maxScore: '100.0', allowedActions: ['adjust'],
  };
  const writes = [];
  const reads = [];
  const state = { rounds, writes, reads, forms: [form], terms, failCreate: false, stale: false, permission: 'drl.round.manage' };
  const publishedOrOccupied = semesterId => [...rounds.values()].some(entry =>
    entry.detail.semesterId === semesterId && entry.detail.status !== 'PUBLISHED');
  const view = detail => {
    const result = { ...detail };
    if (state.permission !== 'drl.round.manage') {
      result.allowedActions = [];
      delete result.scope;
      delete result.scheduleTag;
      if (state.permission !== 'drl.round.read') delete result.schedule;
    }
    return result;
  };
  state.handleApi = async (route, url) => {
    const { pathname, searchParams } = url;
    const request = route.request();
    const method = request.method();
    const { 'idempotency-key': key, 'if-match': tag } = request.headers();
    const body = method !== 'GET' ? request.postDataJSON() : null;
    if (method !== 'GET') writes.push({ method, pathname, body, key, tag });
    if (pathname === '/api/ctsv/drl/quan-ly/bieu-mau' && method === 'GET') {
      return route.fulfill({ json: collection(url, state.forms, ['create']) });
    }
    if (pathname === base + '/hoc-ky' && method === 'GET') {
      const entries = state.terms.map(term => ({ ...term, occupied: publishedOrOccupied(term.semesterId) }));
      return route.fulfill({ json: collection(url, entries) });
    }
    if (pathname === base && method === 'GET') {
      if (state.failNextList && searchParams.get('status') === 'OPEN') {
        state.failNextList = false;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Tạm thời chưa đọc được danh sách đợt.');
      }
      const status = searchParams.get('status');
      const half = searchParams.get('semesterHalf');
      const year = searchParams.get('academicYear');
      const items = [...rounds.values()].map(({ detail: { scheduleTag, ...item } }) => view(item))
        .filter(row => (!status || row.status === status) && (!half || row.semesterCode[2] === half)
          && (!year || String(2000 + Number(row.semesterCode.slice(0, 2))) === year));
      const years = [...new Set([...rounds.values()].map(({ detail }) => 2000 + Number(detail.semesterCode.slice(0, 2))))];
      return route.fulfill({ json: collection(url, items, state.permission === 'drl.round.manage' ? ['create'] : [],
        { academicYears: years.sort((a, b) => b - a) }) });
    }
    if (pathname === base && method === 'POST') {
      if (state.failCreate) {
        state.failCreate = false;
        return problem(route, 500, 'INTERNAL_ERROR');
      }
      const roundId = '9007199254740999';
      rounds.set(roundId, {
        etag: '"created-tag"',
        detail: makeRoundDetail({ ...body, roundId, roundCode: 'AUTO-2610', status: 'DRAFT',
          allowedActions: ['update', 'delete'], scope: empty }),
      });
      return route.fulfill({
        status: 201, headers: { Location: base + '/' + roundId, 'Idempotency-Replayed': 'false' },
        json: { roundId },
      });
    }
    if (pathname === base + '/' + OPEN_ROUND_ID + '/tien-do') {
      if (state.failProgress) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      const names = ['Công nghệ thông tin', 'Điện', 'Cơ khí', 'Xây dựng', 'Hóa', 'Điện tử và Viễn thông',
        'Quản lý dự án và Công nghiệp', 'Kiến trúc', 'Cầu đường'];
      const at = '2026-05-15T07:00:00Z';
      progressRows ??= Array.from({ length: 396 }, (_,i) => {
        const k = Math.floor(i/44);
        const studentCount = i < 140 ? 36 : 35;
        const selfConfirmedCount = studentCount - (i >= 380 ? 5 : i >= 350 ? 4 : 0);
        const classCode = i ? '23T' + i : '23A';
        return { roundId: OPEN_ROUND_ID, roundCode: 'DRL-2520-01', facultyRoundId: String(k+1), facultyName: names[k],
          classRoundId: String(i+7), classCode: i ? classCode : '1022102', className: i ? 'Lớp ' + classCode : classCode, studentCount, selfConfirmedCount,
          classScoredCount: selfConfirmedCount - (i >= 374 ? 6 : i >= 350 ? 7 : 0),
          signedCount: i < 250 ? 5 : i < 300 ? 4 : 0, locked: i < 350, submittedAt: i < 300 ? at : null,
          facultySignedAt: i < 250 ? at : null, confirmedAt: i < 200 ? at : null,
          advisorConfirmed: i < 300, advisorConfirmedAt: i < 300 ? at : null, allowedActions: [] };
      });
      const data = collection(url, progressRows, [], {
        studentCount: 14000, selfConfirmedCount: 13800, classScoredCount: 13500,
        lockedClassCount: 350, signedCount: 1450, confirmedClassCount: 200,
      });
      return route.fulfill({ json: data });
    }
    if (pathname === base + '/' + OPEN_ROUND_ID + '/cong-bo' && method === 'GET') {
      return route.fulfill({ json: {
        roundId: OPEN_ROUND_ID, published: false, classCount: 396, sentCount: 300, signedCount: 250,
        confirmedCount: 200, facultyCount: 9, completedFacultyCount: 5, ballotCount: 14000,
        validResultCount: 12000, allowedActions: [],
      } });
    }
    if (!pathname.startsWith(base + '/')) return false;
    const [id, subpath, group] = pathname.slice(base.length + 1).split('/');
    const entry = rounds.get(id);
    if (!entry) return problem(route, 404, 'RESOURCE_NOT_FOUND');
    if (method === 'GET' && subpath === 'danh-sach-xet' && ['tong-hop', 'tong-hop-lop'].includes(group)) {
      return route.fulfill({ json: { roundId: id, groups: [] } });
    }
    if (method === 'GET' && !subpath) {
      if (state.failNextDetail) {
        state.failNextDetail = false;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      }
      const headers = state.permission === 'drl.round.manage' && entry.etag ? { ETag: entry.etag } : {};
      return route.fulfill({ headers, json: view(entry.detail) });
    }
    if (method === 'DELETE' && !subpath && tag === entry.etag && entry.detail.allowedActions.includes('delete')) {
      rounds.delete(id);
      if (state.loseDelete) return route.abort('connectionreset');
      return route.fulfill({ status: 204 });
    }
    if (method === 'PATCH' && (entry.detail.status === 'DRAFT' ? !subpath : subpath === 'lich')) {
      if (state.revokeOnWrite) {
        state.permission = 'drl.record.review';
        return problem(route, 403, 'PERMISSION_REVOKED_OR_CHANGED',
          'Bạn không còn quyền chỉnh lịch đợt này.', { authzAction: 'RELOAD_CAPABILITIES' });
      }
      if (state.stale || tag !== entry.detail.scheduleTag) {
        state.stale = false;
        entry.etag = '"newer-version"';
        entry.detail.scheduleTag = '"newer-schedule"';
        return problem(route, 412, 'ETAG_MISMATCH');
      }
      if (body.title !== undefined) entry.detail.title = body.title;
      entry.detail.schedule = body.schedule;
      entry.detail.scheduleTag = '"updated-schedule-' + writes.length + '"';
      if (state.loseUpdate) return route.abort('connectionreset');
      entry.etag = '"updated-' + writes.length + '"';
      return route.fulfill({ headers: { ETag: entry.etag }, json: entry.detail });
    }
    return false;
  };
  return state;
}

async function session(t, state, query = '', viewport) {
  const { page } = await openDrlSession(t, { ...harness, output, viewport, login: true,
    permissions: state.permissions ?? [state.permission], handleApi: (route,url) =>
      ['/api/ctsv/tep/21/noi-dung','/api/ctsv/tep/22/noi-dung'].includes(url.pathname)
        ? route.fulfill({ contentType:'application/pdf', headers:{'Content-Disposition':'inline','Cache-Control':'no-store, private'}, body:url.pathname.includes('/22/') ? summaryBytes : bytes })
        : state.handleApi(route,url) });
  // Count completed reads. StrictMode may abort the first mount while Vite is running.
  page.on('requestfinished', request => {
    const url = new URL(request.url());
    if (request.method() === 'GET' && url.pathname.startsWith('/api/ctsv/drl/')) state.reads.push(url);
  });
  await page.goto(harness.origin + path + query);
  return page;
}

const snapshot = screenChecks(output);

const specialist = ['drl.round.manage', 'drl.round.read', 'drl.record.review', 'drl.record.adjust'];

function lookupMeta(group,score) {
  return {roundId:OPEN_ROUND_ID,published:score.published,eligibleCount:1,adjustedCount:score.officeTotal === null ? 0 : 1,maxScore:'100.00',
    classes:[{...group,facultyRoundId:'3',facultyName:'Công nghệ thông tin'}]};
}

const entry = (target, key) => target.locator('[name="schedule.' + key + '"]');

const fields = ['selfStartAt', 'commonSelfDeadline', 'classStartAt', 'classDeadline'];
const dates = ['01/04/2099 08:00', '10/04/2099 23:59', '11/04/2099 08:00', '20/04/2099 23:59'];

async function setSchedule(target) {
  for (const [i, key] of fields.entries()) await entry(target, key).fill(dates[i]);
}

function createDialog(page) {
  return page.getByRole('dialog', { name: 'Tạo đợt đánh giá' });
}

export { dates, summaryPdf, scenario, session, specialist, harness, base, path, snapshot, bytes, reviewPdf, lookupMeta, entry, setSchedule, createDialog };

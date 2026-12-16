import assert from "node:assert/strict";
import { createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";


export const screenshots = process.env.AUTHZ_SCREENSHOT_DIR;

export const path = '/quan-tri/nguoi-dung';

export const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';

export const authAccounts = '/api/xac-thuc/tai-khoan/';

export const password = '/api/xac-thuc/toi/mat-khau';

export const tag = '"' + 'a'.repeat(43) + '"';

export const exact = { exact: true };

export const inspect = (page) => page.locator('aside[aria-label="Chi tiết tài khoản"]');

export const provision = (page) => page.getByRole('tab', { name: 'Cấp từ hồ sơ' }).click();

export const btn = (element, name) => element.getByRole('button', { name, exact: typeof name === 'string' });

export const staffFilter = (page) => btn(page, 'Cán bộ').click();

export const show = (el) => el.waitFor({ state: 'visible' });

export const reason = 'Kiểm thử chức năng tài khoản';

export async function openFilters(page) {
  const trigger = btn(page, 'Bộ lọc khác');
  if (await trigger.getAttribute('aria-expanded') === 'false') await trigger.click();
  assert.equal(await trigger.getAttribute('aria-expanded'), 'true');
}

export async function accessTools(panel, branch) {
  const menu = panel.getByLabel('Thao tác ' + branch, exact);
  await show(menu);
  if (!await menu.evaluate((summary) => summary.parentElement.open)) await menu.click();
}

export function createUserRunner(browser, origin, t) {
  return async function run(name, fn, {
    width = 1920, height = 1080, admin = true, authAdmin = admin, extraAccounts = 0, incomplete = false,
  } = {}) {
    return t.test(name, async () => {
      const context = await browser.newContext({ viewport: { width, height } });
      const page = await context.newPage();
      page.setDefaultTimeout(8000);
      const errors = [];
      page.on('pageerror', (e) => errors.push(e.name));
      const state = { operator: admin, lookups: [], received: [], attempts: [], checks: 0, modes: [], reads: 0, writes: 0, self: 0 };
      const fixtures = createAdminFixtures(null);
      const user = fixtures.identities.find((u) => u.userId === '10');
      const accountId = user.accountIds[0];
      const row = {
        accountId,
        username: 'canbo.01',
        fullName: user.fullName,
        userId: user.userId,
        tab: 'accounts',
        profileTypes: [],
        status: 'ACTIVE',
        authActive: true,
        ctsvAccess: true,
        identityActive: true,
        linkedAccountCount: 2,
        rootAdmin: false,
        profiles: [],
        allowedActions: ['update', 'resetPassword', 'lockAccount', 'lockIdentity'],
      };
      if (incomplete) Object.assign(row, {
        status: 'INCOMPLETE',
        identityActive: null,
        ctsvAccess: false,
        allowedActions: ['completeAccount'],
      });
      const root = {
        accountId: '00000000-0000-4000-8000-000000000099',
        username: 'auth.root',
        authActive: false,
        tab: 'accounts',
        status: 'LOCKED',
        rootAdmin: true,
        allowedActions: [],
      };
      const students = Array.from({ length: 102 }, (_, index) => ({
        tab: 'student',
        profileId: String(index + 1),
        code: String(index + 1).padStart(9, '0'),
        fullName: ['Nguyễn Minh Anh', 'Trần Khánh Linh', 'Lê Quốc Bảo', 'Võ Thanh Hà'][index % 4],
        suggestedEmail: 'synthetic@example.invalid',
        className: '22T2',
        facultyName: 'Công nghệ thông tin',
        cohortName: '2022',
        studyStatus: 'STUDYING',
        status: 'NO_ACCOUNT',
        allowedActions: ['create'],
        issues: [],
        eligibleForBatch: true,
      }));
      Object.assign(students[101], { eligibleForBatch: false, issues: ['EMAIL_CONFLICT'] });
      const directoryRows = [
        ...students.slice(0, extraAccounts).map((student, index) => ({
          ...row,
          accountId: '00000000-0000-4000-8010-' + String(index).padStart(12, '0'),
          username: student.code,
          fullName: student.fullName,
          profileTypes: ['student'],
          status: ['ACTIVE', 'ACTIVE', 'INCOMPLETE', 'LOCKED'][index % 4],
          allowedActions: index % 4 === 2 ? ['completeAccount'] : [],
        })),
        root,
        row,
      ];
      const staff = [
        {
          tab: 'staff',
          profileId: '81',
          code: '00081',
          fullName: 'Phạm Bảo Châu',
          employmentStatus: 'UNKNOWN',
          unitName: 'Phòng Công tác sinh viên',
          status: 'NO_ACCOUNT',
          allowedActions: ['create'],
          issues: ['STATUS_UNKNOWN'],
          eligibleForBatch: false,
        },
      ];
      const hooks = {
        onRequest({ pathname, method, body, url, headers }) {
          if (pathname.endsWith('/toi/quyen-han') && admin && !state.operator) {
            return {
              json: {
                authzRevision: 'c6-u4',
                identity: { userId: '1' },
                platformPermissions: ['ctsv.roles.manage'],
                authFunctions: ['ctsv.access'],
                managementPermissions: {},
                contextualAreas: {},
                degradedModules: [],
              },
            };
          }
          if (pathname === password) {
            state.self++;
            assert.equal(method, 'PUT');
            assert.equal(headers['x-csrf-protection'], '1');
            assert.ok(headers.authorization?.startsWith('Bearer '));
            assert.deepEqual(Object.keys(body).sort(), ['currentPassword', 'newPassword']);
            assert.ok(body.currentPassword === ' '.repeat(12) && body.newPassword === ' x ');
            return state.self === 1 ? { status: 400, json: { code: 'CURRENT_PASSWORD_INVALID' } } : { status: 204 };
          }
          if (pathname === users + '/bo-loc') {
            state.lookups.push(url.searchParams.get('kind'));
            if (url.searchParams.get('id') === '999') {
              return { json: { items: [], page: { number: 0, size: 20, hasNext: false } } };
            }
            if (state.lookupFailed) {
              return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
            }
            return { json: { items: [{ id: '9', code: '22T2', name: 'Lớp thử' }], page: { number: 0, size: 20, hasNext: false } } };
          }
          if (!pathname.startsWith(users)) {
            return null;
          }
          state.received.push({ pathname, method });
          if (!state.operator) {
            return {
              status: 403,
              json: { errorCode: 'PERMISSION_REVOKED_OR_CHANGED', authzAction: 'RELOAD_CAPABILITIES' },
            };
          }
          if (pathname === users) {
            state.reads++;
            if (state.failList || (state.syncBusy && url.searchParams.get('profileType') !== 'system')) {
              return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
            }
            const tab = url.searchParams.get('tab');
            state.lastTab = tab;
            const keyword = url.searchParams.get('keyword')?.toLowerCase() || '';
            const profileType = url.searchParams.get('profileType');
            const all =
              tab === 'accounts' || tab === 'system'
                ? directoryRows.filter(
                  (item) =>
                    [item.username, item.fullName].some((v) => v?.toLowerCase().startsWith(keyword)) &&
                    (!profileType ||
                      (!item.rootAdmin &&
                        (profileType === 'system'
                          ? !item.profileTypes?.length
                          : item.profileTypes?.includes(profileType)))),
                )
                : tab === 'staff'
                  ? staff
                  : students;
            const counts = { NO_ACCOUNT: 0, INCOMPLETE: 0, ACTIVE: 0, LOCKED: 0 };
            for (const item of all) {
              counts[item.status]++;
            }
            const filter = url.searchParams.get('status');
            const rows = all.filter((item) => !filter || item.status === filter);
            const number = Number(url.searchParams.get('page'));
            const size = Number(url.searchParams.get('size'));
            return {
              json: {
                counts,
                items: rows.slice(number * size, (number + 1) * size),
                page: { number, size, hasNext: (number + 1) * size < rows.length },
              },
            };
          }
          if (pathname === users + '/tai-khoan/' + accountId) {
            return { headers: { ETag: tag }, json: row };
          }
          if (pathname === users + '/tai-khoan/' + root.accountId) {
            return { json: root };
          }
          if (pathname === users + '/tai-khoan/' + accountId + '/hoan-tat') {
            assert.equal(headers['if-match'], tag);
            if (row.profiles.length) {
              assert.deepEqual(body.profiles, [{ profileType: 'staff', profileId: '81' }]);
              assert.ok(!('fullName' in body));
            } else assert.deepEqual(body.profiles, []);
            state.writes++;
            if (!row.profiles.length && state.writes === 1) {
              return { status: 409, json: { errorCode: 'BUSINESS_STATE_CONFLICT' } };
            }
            Object.assign(row, { status: 'ACTIVE', ctsvAccess: true, identityActive: true, allowedActions: ['update'] });
            return { status: 200, headers: { ETag: tag }, json: row };
          }
          if (pathname === users + '/tai-khoan') {
            assert.ok(headers['idempotency-key']);
            if (body.tab === 'system') {
              state.writes++;
              if (state.writes === 1) {
                state.firstKey = headers['idempotency-key'];
                return { status: 409, json: { errorCode: 'BUSINESS_STATE_CONFLICT' } };
              }
              assert.notEqual(headers['idempotency-key'], state.firstKey);
              assert.equal(body.username, 'cb.test.02');
              return { status: 201, headers: { ETag: tag }, json: { ...row, username: body.username } };
            }
            assert.equal(body.tab, 'student');
            assert.equal(body.profileId, '1');
            assert.ok(body.initialPassword.length === 1 && body.email === null);
            assert.ok(!('username' in body || 'fullName' in body));
            state.writes++;
            if (state.replay) {
              state.firstKey ??= headers['idempotency-key'];
              assert.equal(headers['idempotency-key'], state.firstKey);
              if (state.writes === 1) {
                return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
              }
              return { status: 201, headers: { ETag: tag, 'Idempotency-Replayed': 'true' }, json: row };
            }
            state.failList = true;
            const student = students[0];
            Object.assign(row, { username: student.code, fullName: student.fullName, profileTypes: ['student'] });
            Object.assign(student, {
              accountId,
              username: student.code,
              status: 'ACTIVE',
              eligibleForBatch: false,
              allowedActions: ['update'],
            });
            return {
              status: 201,
              headers: { ETag: tag },
              json: { ...row, username: student.code, fullName: student.fullName },
            };
          }
          if (pathname.endsWith('/mat-khau') || pathname.endsWith('/trang-thai')) {
            assert.equal(headers['if-match'], tag);
            state.writes++;
            if (pathname.endsWith('/mat-khau')) {
              assert.ok(body.newPassword.length === 5);
              return { status: 204 };
            }
            assert.equal(body.active, false);
            return { status: 412, json: { errorCode: 'ETAG_MISMATCH' } };
          }
          if (pathname.endsWith('/xem-truoc')) {
            assert.ok(!('sharedPassword' in body));
            state.modes.push(body.passwordMode);
            state.scope = body.selection;
            const ids = body.selection.profileIds ?? students.map((s) => s.profileId);
            const excluded = ids.includes('102') ? 1 : 0;
            assert.equal(body.format, 'compact');
            assert.ok(!('page' in body) && !('size' in body));
            return {
              json: {
                total: ids.length,
                selectionVersion: tag,
                counts: {
                  ELIGIBLE: ids.length - excluded,
                  CONFLICT: excluded,
                  OUT_OF_SCOPE: 0,
                  EXISTING: 0,
                  MISSING_DATA: 0,
                },
                eligible: ids
                  .filter((id) => id !== '102' && !(state.stale && id === '101'))
                  .map((profileId) => ({ profileId, etag: tag })),
                excluded: excluded ? [{ profileId: '102', group: 'CONFLICT', issues: ['EMAIL_CONFLICT'] }] : [],
              },
            };
          }
          if (pathname.endsWith('/hang-loat')) {
            assert.equal(body.reason, reason);
            if (body.passwordMode === 'SHARED') {
              assert.ok(body.sharedPassword === ' x ');
            } else {
              assert.ok(!('sharedPassword' in body));
            }
            assert.ok(body.items.length <= 100 && body.items.every((i) => i.etag === tag && i.profileId !== '102'));
            const pairs = body.items.map(({ requestId, profileId }) => ({ requestId, profileId }));
            state.attempts.push(pairs);
            if (state.interrupt && state.attempts.length === 2) {
              return { status: 503, json: { errorCode: 'SYNC_IN_PROGRESS' } };
            }
            return {
              json: {
                created: pairs.length,
                skipped: 0,
                failed: 0,
                results: pairs.map((item) => ({ ...item, outcome: 'CREATED', replayed: false })),
              },
            };
          }
          if (pathname.endsWith('/doi-chieu')) {
            state.checks++;
            assert.deepEqual(Object.keys(body).sort(), ['items', 'tab']);
            assert.deepEqual(body.items, state.attempts.at(-1));
            return {
              json: {
                results: body.items.map((i) =>
                  state.checks === 1 ? { ...i, state: 'UNKNOWN' } : { ...i, state: 'RECORDED', outcome: 'CREATED' },
                ),
              },
            };
          }
          throw new Error('Unexpected endpoint ' + pathname);
        },
      };
      const requests = [];
      try {
        await registerAdminStubRoutes({
          page,
          fixtures,
          hooks,
          isAdmin: admin,
          authAdmin,
          loginFixtures: [row, root],
          recordedRequests: requests,
        });
        await page.goto(origin + path);
        await fn({ page, state, requests, dialog: page.locator('dialog[open]').last(), user, accountId, root, row });
        assert.deepEqual(errors, []);
        console.log('PASS ' + name);
      } finally {
        await context.close();
      }
    });
  };
}

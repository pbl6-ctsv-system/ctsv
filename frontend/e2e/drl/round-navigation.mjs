// Run from ctsv/frontend with node --test e2e/drl/round-navigation.mjs.
import assert from 'node:assert/strict';
import test from 'node:test';
import { chromium } from 'playwright-core';
import { createServer } from 'vite';

const path = '/quan-ly/drl/dot';
const api = '/api/ctsv/drl/quan-ly/dot';
const round = {
  roundId: '9007199254740997', semesterId: '2520', formVersionId: '31',
  roundCode: 'RL-2520', title: 'Đánh giá kỳ II', status: 'DRAFT', allowedActions: ['update'],
};
const schedule = {
  selfStartAt: '2099-01-30T17:00:00Z', commonSelfDeadline: '2099-02-01T01:00:00Z',
  classStartAt: '2099-02-01T01:00:00Z', classDeadline: '2099-02-02T17:00:00Z',
};

test('Chuyên viên có thể xem nhanh hoặc mở trang đợt, giữ đúng ID, trạng thái và trang danh sách', async t => {
  const server = await createServer({
    configFile: false, cacheDir: '../target/drl-navigation/vite',
    server: { host: '127.0.0.1', port: 0, hmr: false },
  });
  t.after(() => server.close());
  await server.listen();
  const origin = 'http://127.0.0.1:' + server.httpServer.address().port;
  const browser = await chromium.launch({ channel: 'chrome' });
  t.after(() => browser.close());
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.setDefaultTimeout(5500);
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    const reply = json => route.fulfill({ json });
    switch (url.pathname) {
      case '/api/xac-thuc/lam-moi-token':
        return reply({ accessToken: 'synthetic', expiresIn: 900, accountId: '42' });
      case '/api/xac-thuc/toi':
        return reply({ username: 'cv.demo', accountId: '42', displayName: 'Chuyên viên', functions: [] });
      case '/api/ctsv/nen-tang/toi/quyen-han':
        return reply({
          authzRevision: 'c3-u1', identity: { userId: '42', studentId: null, staffId: '8' },
          authFunctions: ['ctsv.access'], platformPermissions: [], contextualAreas: {}, degradedModules: [],
          managementPermissions: { DRL: ['drl.round.manage', 'drl.round.read'] },
        });
      case api:
        return reply({
          items: [round], allowedActions: ['create'], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
          page: { number: 1, size: 20, totalElements: 21, totalPages: 2 },
        });
      case api + '/' + round.roundId:
        return route.fulfill({ headers: { ETag: '"round-1"' }, json: { ...round, schedule } });
      default:
        errors.push(url.pathname);
        return route.fulfill({ status: 404 });
    }
  });
  const list = path + '?status=DRAFT&page=1';
  const detail = list + '&roundId=9007199254740997';
  await page.goto(origin + list);
  const title = page.getByRole('link', { name: round.title, exact: true });
  await title.click();
  const panel = page.getByLabel('Chi tiết đợt đánh giá', { exact: true });
  await panel.getByRole('button', { name: 'Chỉnh lịch' }).waitFor();
  assert.equal(await page.getByRole('table', { name: 'Danh sách đợt đánh giá' }).count(), 0);
  const nav = panel.getByRole('navigation', { name: 'Công việc của đợt' });
  for (const [name, suffix] of [['Cấu hình', ''], ['Danh sách xét', '&view=danh-sach-xet'],
    ['Phân công', '&view=phan-cong'], ['Hạn tự đánh giá', '&view=han']]) {
    const link = nav.getByRole('link', { name, exact: true });
    assert.equal(await link.getAttribute('href'), detail + suffix);
    assert.equal(await link.getAttribute('aria-current'), suffix ? null : 'page');
  }
  await panel.getByRole('link', { name: 'Danh sách đợt' }).click();
  await title.waitFor();
  assert.equal(page.url(), origin + list);
  await page.getByRole('button', { name: /Xem nhanh/ }).click();
  await page.getByLabel('Xem nhanh đợt đánh giá', { exact: true }).getByText(round.title, { exact: true }).waitFor();
  assert.equal(page.url(), origin + list);
  assert.deepEqual(errors, []);
});

import assert from 'node:assert/strict';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import { chromium } from 'playwright-core';
import AxeBuilder from '@axe-core/playwright';

const origin = process.env.DRL_UI_DEMO_URL ?? 'http://127.0.0.1:5193';
const out = fileURLToPath(new URL('./evidence/', import.meta.url));
const uiVersion = JSON.parse(await readFile(new URL('./reference.json', import.meta.url), 'utf8')).version;
await mkdir(out, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const results = [];
const unexpected = [];
const knownPreexisting = [];
const viewports = [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }];
const button = (page, name) => page.getByRole('button', { name, exact: true });
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const selectedCases = process.env.DRL_UI_CASE ? new RegExp(process.env.DRL_UI_CASE) : null;

async function test(name, fn, viewport = viewports[0]) {
  if (selectedCases && !selectedCases.test(name)) return;
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce' });
  const page = await context.newPage();
  const issues = [];
  page.on('pageerror', error => issues.push(error.message));
  page.on('request', request => { if (new URL(request.url()).pathname.startsWith('/api/')) issues.push('Unexpected API call'); });
  try {
    await fn(page);
    assert.deepEqual(issues, []);
    results.push({ name, status: 'PASS', viewport });
    console.log('PASS', name);
  } catch (error) {
    results.push({ name, status: 'FAIL', viewport, error: error.message });
    console.error('FAIL', name, error.message);
    await page.screenshot({ path: `${out}/failure-${results.length}.png`, fullPage: true });
  } finally { unexpected.push(...issues); await context.close(); }
}

async function open(page, screen = 'self-ballot', scenario = 'ready', extra = {}) {
  await page.goto(`${origin}/?${new URLSearchParams({ screen, scenario, actor: 'lt', ...extra })}`);
  await page.locator('h1').waitFor();
  await delay(180);
}

async function shot(page, name) {
  // Native dialog backdrops cover the viewport, not an expanded full-page capture.
  // Capture dialogs at the actual viewport to keep reference images faithful.
  const modalOpen = await page.locator('dialog[open]').count() > 0;
  await page.screenshot({ path: `${out}/${name}.png`, fullPage: !modalOpen });
}

async function noOverflow(page) {
  const sizes = await page.evaluate(() => ({ width: innerWidth, document: document.documentElement.scrollWidth }));
  assert.ok(sizes.document <= sizes.width, JSON.stringify(sizes));
}

try {
  await test('Approved score columns: personal list and LT overview use saved totals without rating', async page => {
    await open(page, 'self-list', 'class-scored');
    const headers = await page.getByRole('columnheader').allTextContents();
    assert.equal(headers.indexOf('Điểm cá nhân') + 1, headers.indexOf('Điểm lớp'));
    const row = page.getByRole('row').filter({ hasText: 'Đánh giá' }).last();
    assert.ok((await row.innerText()).includes('60,0'));
    assert.ok((await row.innerText()).includes('71,0'));
    assert.ok((await row.innerText()).includes('Chưa chính thức'));
    assert.equal(await page.getByRole('columnheader', { name: /Xếp loại/ }).count(), 0);
    await shot(page, 'approved-personal-score-columns');
    await open(page, 'self-list', 'ready');
    const unsavedRow = page.locator('table tbody tr').first();
    const selfIndex = (await page.getByRole('columnheader').allTextContents()).indexOf('Điểm cá nhân');
    assert.equal((await unsavedRow.locator('td').nth(selfIndex).innerText()).trim(), '—');
    await open(page, 'class-overview');
    const classHeaders = await page.getByRole('columnheader').allTextContents();
    assert.equal(classHeaders.indexOf('Điểm cá nhân') + 1, classHeaders.indexOf('Điểm lớp'));
    const zeroRow = page.getByRole('row').filter({ hasText: 'Phạm Quốc Huy' });
    assert.equal((await zeroRow.innerText()).match(/0,0/g).length, 2);
    const ownRow = page.getByRole('row').filter({ hasText: 'Nguyễn Minh An' });
    assert.equal((await ownRow.locator('td').nth(classHeaders.indexOf('Điểm cá nhân')).innerText()).trim(), '—');
    await shot(page, 'approved-lt-score-columns');
  });

  for (const screen of ['self-ballot', 'class-ballot']) await test(`Live deadline preserves unsaved ${screen}, locks writes, and restores after grant`, async page => {
    await open(page, screen, 'deadline-change');
    await page.locator('#score-1').fill('2,35');
    await button(page, 'Mô phỏng hết hạn').click();
    assert.ok((await page.locator('main').innerText()).includes('Các thay đổi chưa lưu chưa được ghi nhận'));
    assert.equal(await button(page, screen === 'self-ballot' ? 'Lưu nháp' : 'Lưu điểm lớp').count(), 0);
    assert.ok((await page.locator('#criterion-row-1').innerText()).includes('2,4'));
    assert.ok(!(await page.locator('main').innerText()).includes('NaN'));
    await shot(page, `live-deadline-${screen}`);
    await button(page, 'Mô phỏng gia hạn').click();
    assert.equal(await page.locator('#score-1').inputValue(), '2,4');
    assert.equal(await button(page, screen === 'self-ballot' ? 'Lưu nháp' : 'Lưu điểm lớp').isEnabled(), true);
    await button(page, 'Mô phỏng thu hồi quyền đọc').click();
    assert.equal(await page.locator('table').count(), 0);
    assert.equal(await page.getByRole('textbox').count(), 0);
    assert.ok((await page.locator('main').innerText()).includes('Quyền truy cập đã thay đổi'));
  });

  await test('Frozen form snapshot: 5 groups, 16 criteria, 36 guidance; source hashes unchanged', async () => {
    const form = JSON.parse(await readFile(new URL('./form.json', import.meta.url), 'utf8'));
    assert.equal(form.groups.length, 5);
    assert.equal(form.groups.flatMap(g => g.criteria).length, 16);
    assert.equal(form.groups.flatMap(g => g.criteria.flatMap(c => c.guidance)).length, 36);
    for (const [name, hash] of Object.entries(form.sourceHashes)) {
      const bytes = await readFile(new URL(`../../../../docs/database/DuLieuFull_DUT/DRL/${name}`, import.meta.url));
      assert.equal(createHash('sha256').update(bytes).digest('hex'), hash);
    }
  });

  for (const viewport of viewports) {
    for (const screen of ['self-list', 'self-ballot', 'class-list', 'class-overview', 'class-ballot']) {
      await test(`${screen}: layout ${viewport.width}x${viewport.height}`, async page => {
        await open(page, screen);
        assert.equal(await page.locator('h1').count(), 1);
        await noOverflow(page);
        if (screen.endsWith('ballot')) {
          assert.equal(await page.locator('table').count(), 1);
          assert.equal(await page.getByRole('textbox').count(), 16);
          assert.equal(await page.getByRole('button', { name: /I\. Ý thức tham gia học tập/ }).getAttribute('aria-expanded'), 'true');
          if (viewport.width === 390) {
            const box = await page.getByRole('region', { name: 'Bảng tiêu chí, có thể cuộn ngang' }).evaluate(el => ({ width: el.clientWidth, scroll: el.scrollWidth }));
            assert.ok(box.scroll > box.width);
            await page.getByRole('region', { name: 'Bảng tiêu chí, có thể cuộn ngang' }).evaluate(el => { el.scrollLeft = el.scrollWidth; });
            await button(page, screen === 'self-ballot' ? 'Xác nhận' : 'Lưu điểm lớp').scrollIntoViewIfNeeded();
            assert.ok(await button(page, screen === 'self-ballot' ? 'Xác nhận' : 'Lưu điểm lớp').isVisible());
            await page.getByRole('region', { name: 'Bảng tiêu chí, có thể cuộn ngang' }).evaluate(el => { el.scrollLeft = 0; });
            await page.locator('h1').scrollIntoViewIfNeeded();
          }
        }
        await shot(page, `${screen}-${viewport.width}`);
      }, viewport);
    }
  }

  await test('Collapse preserves raw input; blur HALF_UP; invalid raw precision rejected', async page => {
    await open(page);
    const input = page.locator('#score-1');
    await input.fill('2,35'); await input.press('Tab'); assert.equal(await input.inputValue(), '2,4');
    await input.focus(); assert.equal(await input.inputValue(), '2,4');
    const group = page.getByRole('button', { name: /I\. Ý thức tham gia học tập/ });
    await group.click(); assert.equal(await input.isVisible(), false);
    await group.click(); assert.equal(await input.inputValue(), '2,4');
    await input.fill('2,300'); await input.press('Tab');
    assert.equal(await input.getAttribute('aria-invalid'), 'true');
    await group.click(); await button(page, 'Lưu nháp').click();
    assert.equal(await group.getAttribute('aria-expanded'), 'true');
    assert.equal(await input.inputValue(), '2,300');
    assert.equal(await input.evaluate(el => document.activeElement === el), true);
    await shot(page, 'self-validation-error');
  });

  await test('Synthetic legacy template: group limit is independent of per-cell limits', async page => {
    await open(page);
    // Current RL2120 sums all cell maxima to each group cap. A separate synthetic legacy
    // template exercises the group boundary without changing the displayed form or CSV.
    const result = await page.evaluate(async () => {
      const model = await import('/model.ts');
      const template = structuredClone(model.form);
      template.groups[0].max = 10;
      const scores = { ...model.EMPTY_SCORES, '1': '6', '4': '3', '7': '5' };
      return model.validateScores(scores, template);
    });
    assert.equal(result.valid, false);
    assert.equal(result.errors.length, 1);
    assert.equal(result.errors[0].groupId, '1');
    assert.equal(result.errors[0].criterionId, undefined);
    assert.ok(result.errors[0].message.includes('10,0'));
  });

  await test('Unsaved leave dialog: stay and discard', async page => {
    await open(page); await page.locator('#score-1').fill('2');
    await button(page, 'Về danh sách').click();
    const dialog = page.getByRole('dialog', { name: 'Rời phiếu?' });
    await dialog.waitFor(); await shot(page, 'unsaved-leave-dialog');
    await button(dialog, 'Tiếp tục chỉnh sửa').click();
    assert.equal(await page.locator('#score-1').inputValue(), '2,0');
    await button(page, 'Về danh sách').click(); await button(dialog, 'Bỏ thay đổi và rời').click();
    assert.equal(await page.locator('h1').innerText(), 'Danh sách phiếu cá nhân');
  });

  await test('Direct self-confirmation has compact approved copy and locks scores', async page => {
    await open(page, 'self-ballot', 'not-saved');
    await page.locator('#score-1').fill('2,35');
    await button(page, 'Xác nhận').click();
    const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' });
    await dialog.waitFor();
    assert.ok(!(await dialog.innerText()).includes('ô trống'));
    assert.ok((await dialog.innerText()).includes('2,4 / 100,0'));
    assert.equal(await dialog.getByRole('checkbox').count(), 0);
    await shot(page, 'self-confirm-dialog');
    await button(dialog, 'Xác nhận').click();
    await page.getByText('Đã xác nhận tự đánh giá. Phần điểm cá nhân đã được khóa.', { exact: true }).waitFor();
    await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label') === 'Kết quả thao tác', undefined, { timeout: 2500 });
    assert.equal(await page.getByRole('textbox').count(), 0);
    assert.equal(await page.locator('#score-total').innerText().then(t => t.includes('2,4')), true);
  });

  await test('Draft save preserves blanks; reopening uses last saved values', async page => {
    await open(page, 'self-ballot', 'not-saved');
    await page.locator('#score-1').fill('2,35'); await button(page, 'Lưu nháp').click();
    await page.getByText('Đã lưu nháp. Bạn có thể tiếp tục chỉnh sửa.', { exact: true }).waitFor();
    assert.equal(await page.locator('#score-4').inputValue(), '');
    await button(page, 'Về danh sách').click(); await button(page, 'Mở phiếu').click();
    assert.equal(await page.locator('#score-1').inputValue(), '2,4');
  });

  await test('Class save updates overview count and preserves filter on return', async page => {
    await open(page, 'class-overview');
    await button(page, 'Chờ LT chấm').click();
    await page.getByRole('searchbox', { name: 'MSSV hoặc họ tên' }).fill('Ngọc');
    await button(page, 'Xem phiếu').click();
    assert.ok((await page.locator('main').innerText()).includes('Chưa có điểm lớp được lưu'));
    await page.locator('#score-1').fill('5,5'); await button(page, 'Lưu điểm lớp').click();
    await page.getByText('Đã lưu điểm lớp. Kết quả chưa chính thức.', { exact: true }).waitFor();
    assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
    await button(page, 'Về tổng quan lớp').click();
    assert.equal(await page.getByRole('searchbox').inputValue(), 'Ngọc');
    assert.equal(await button(page, 'Chờ LT chấm').getAttribute('aria-pressed'), 'true');
    assert.ok((await page.locator('main').innerText()).includes('Không có sinh viên phù hợp'));
    await button(page, 'Xóa bộ lọc').click();
    assert.ok((await page.getByRole('row').filter({ hasText: 'Trần Hoàng Bảo Ngọc' }).innerText()).includes('Đã lưu điểm'));
  });

  await test('Unconfirmed student including LT own ballot cannot expose draft or accept class scores', async page => {
    await open(page, 'class-ballot', 'ready', { student: 'sv001' });
    assert.equal(await page.getByRole('textbox').count(), 0);
    assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
    assert.ok((await page.locator('main').innerText()).includes('Nháp cá nhân được giữ kín'));
    const cells = await page.locator('table tbody tr:not([hidden]) td:nth-child(4)').allTextContents();
    assert.ok(cells.every(value => value.trim() === '—'));
  });

  await test('Class close blockers list both live self-deadline and missing LT score', async page => {
    await open(page, 'class-overview'); await button(page, 'Chốt điểm lớp').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?' }); await dialog.waitFor();
    assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true);
    const text = await dialog.innerText();
    assert.ok(text.includes('SV đã xác nhận nhưng LT chưa lưu điểm'));
    assert.ok(text.includes('SV chưa xác nhận và còn hạn bổ sung'));
    await shot(page, 'class-close-blockers');
  });

  await test('Class close snapshots preserve two zero sources and distinguish actual LT progress', async page => {
    await open(page, 'class-overview', 'class-ready'); await button(page, 'Chốt điểm lớp').click();
    const dialog = page.getByRole('dialog', { name: 'Chốt điểm lớp?' }); await dialog.waitFor();
    await shot(page, 'class-close-confirm'); await button(dialog, 'Chốt điểm lớp').click();
    await page.getByText('Đã chốt điểm lớp. Điểm toàn lớp đã được khóa; chưa lập hồ sơ và chưa công bố kết quả.', { exact: true }).waitFor();
    await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label') === 'Kết quả thao tác', undefined, { timeout: 2500 });
    assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
    assert.ok((await page.getByRole('row').filter({ hasText: 'Phạm Quốc Huy' }).innerText()).includes('0,0'));
    assert.ok((await page.getByRole('row').filter({ hasText: 'Phạm Quốc Huy' }).innerText()).includes('LT chấm'));
    assert.ok((await page.getByRole('row').filter({ hasText: 'Võ Thị Thanh Trúc' }).innerText()).includes('Không tự đánh giá'));
    assert.ok((await page.locator('main').innerText()).includes('3/6'));
    assert.ok((await page.locator('main').innerText()).includes('6/6'));
    await shot(page, 'class-locked-overview');
  });

  for (const [scenario, text] of [
    ['before', 'Chưa đến thời gian tự đánh giá'], ['expired', 'Đã hết hạn tự đánh giá'],
    ['confirmed', 'Đã xác nhận tự đánh giá'], ['locked', 'Lớp đã chốt điểm'], ['published', 'Đợt đã công bố'],
    ['readonly', 'Chế độ chỉ đọc'], ['forbidden', 'Không đủ quyền truy cập'], ['revoked', 'Quyền truy cập đã thay đổi'],
  ]) await test(`Self read-only state: ${scenario}`, async page => {
    await open(page, 'self-ballot', scenario);
    assert.ok((await page.locator('main').innerText()).includes(text));
    assert.equal(await page.getByRole('textbox').count(), 0);
    assert.equal(await button(page, 'Lưu nháp').count(), 0);
    if (scenario === 'before') assert.equal((await page.locator('#score-total').innerText()).includes('—'), true);
    if (scenario === 'locked') assert.ok((await page.locator('main').innerText()).includes('Tổng cá nhân đối chiếu: 0,0'));
    await shot(page, `state-${scenario}`);
  });

  await test('Saved all-empty draft differs from never-saved draft', async page => {
    await open(page, 'self-ballot', 'blank-saved');
    assert.ok((await page.locator('main').innerText()).includes('Nháp đã lưu, toàn bộ ô điểm còn trống'));
    assert.ok((await page.locator('#score-total').innerText()).includes('0,0'));
    assert.equal(await page.locator('#score-1').inputValue(), '');
    await open(page, 'self-ballot', 'not-saved');
    assert.ok((await page.locator('#score-total').innerText()).includes('—'));
  });

  await test('Before class window has progress only and blocks direct detail', async page => {
    await open(page, 'class-overview', 'before');
    assert.equal(await button(page, 'Xem phiếu').count(), 0);
    assert.equal(await page.getByRole('columnheader', { name: 'Điểm lớp', exact: true }).count(), 0);
    assert.equal(await page.getByRole('columnheader', { name: 'LT chấm', exact: true }).count(), 0);
    assert.ok(!(await page.locator('main').innerText()).includes('LT thực sự đã chấm'));
    assert.equal(await button(page, 'LT đã chấm').count(), 0);
    await open(page, 'class-ballot', 'before'); assert.equal(await page.locator('table').count(), 0);
  });

  await test('Extended deadline matches personal list and detail; published class ballot has no unofficial badge', async page => {
    await open(page, 'self-list', 'extended');
    assert.ok((await page.locator('table').innerText()).includes('28/12/2026'));
    await button(page, 'Mở phiếu').click();
    assert.ok((await page.locator('main').innerText()).includes('28/12/2026'));
    await open(page, 'class-ballot', 'published');
    assert.ok(!(await page.locator('main').innerText()).includes('Chưa chính thức'));
  });

  await test('After class deadline: saving closed but class close still available when ready', async page => {
    await open(page, 'class-ballot', 'expired'); assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
    await open(page, 'class-overview', 'expired'); assert.equal(await button(page, 'Chốt điểm lớp').isEnabled(), true);
  });

  await test('GVCN is read-only on overview and direct ballot', async page => {
    await open(page, 'class-overview', 'ready', { actor: 'gvcn' }); assert.equal(await button(page, 'Chốt điểm lớp').count(), 0);
    await open(page, 'class-ballot', 'ready', { actor: 'gvcn' });
    assert.equal(await page.getByRole('textbox').count(), 0); assert.equal(await button(page, 'Lưu điểm lớp').count(), 0);
    assert.ok((await page.locator('#score-total td').last().innerText()).includes('—'));
  });

  for (const scenario of ['loading', 'empty', 'error']) await test(`Data state: ${scenario}`, async page => {
    await open(page, 'self-list', scenario);
    if (scenario === 'loading') assert.equal(await page.getByRole('status', { name: 'Đang tải dữ liệu' }).count(), 1);
    if (scenario === 'empty') assert.ok((await page.locator('main').innerText()).includes('Chưa có phiếu đánh giá'));
    if (scenario === 'error') { await button(page, 'Thử lại').click(); await page.getByRole('tab', { name: 'Hiện hành' }).waitFor(); }
    await shot(page, `state-${scenario}`);
  });

  await test('Extended deadline permits SV editing without allowing LT to score unconfirmed ballot', async page => {
    await open(page, 'self-ballot', 'extended'); assert.equal(await page.getByRole('textbox').count(), 16);
    assert.ok((await page.locator('main').innerText()).includes('Đang trong hạn bổ sung'));
    await open(page, 'class-ballot', 'extended', { student: 'sv001' }); assert.equal(await page.getByRole('textbox').count(), 0);
  });

  for (const scenario of ['write-error', 'reload-error', 'timeout']) await test(`Write recovery: ${scenario}`, async page => {
    await open(page, 'self-ballot', scenario); await page.locator('#score-1').fill('3,5'); await button(page, 'Lưu nháp').click();
    if (scenario === 'write-error') {
      await page.getByText('Không thể lưu điểm lúc này. Nội dung đang nhập được giữ nguyên; bạn có thể thử lưu lại.', { exact: true }).waitFor();
      assert.equal(await page.locator('#score-1').inputValue(), '3,5'); assert.equal(await button(page, 'Lưu nháp').isEnabled(), true);
    } else {
      const retry = button(page, scenario === 'timeout' ? 'Kiểm tra trạng thái' : 'Thử đọc lại'); await retry.waitFor();
      assert.equal(await button(page, 'Lưu nháp').count(), 0);
      await retry.click(); assert.equal(await button(page, 'Lưu nháp').isEnabled(), true);
    }
    await shot(page, `state-${scenario}`);
  });

  for (const scenario of ['reload-error', 'timeout']) await test(`Confirm recovery focus: ${scenario}`, async page => {
    await open(page, 'self-ballot', scenario);
    await button(page, 'Xác nhận').click();
    await button(page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' }), 'Xác nhận').click();
    await button(page, scenario === 'timeout' ? 'Kiểm tra trạng thái' : 'Thử đọc lại').waitFor();
    await page.waitForFunction(() => document.activeElement?.getAttribute('aria-label') === 'Kết quả thao tác', undefined, { timeout: 2500 });
    assert.equal(await page.getByRole('dialog').count(), 0);
    assert.equal(await button(page, 'Lưu nháp').count(), 0);
  });

  for (const viewport of viewports) await test(`Dialogs and keyboard at ${viewport.width}x${viewport.height}`, async page => {
    await open(page); await button(page, 'Xác nhận').click();
    const dialog = page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?' }); await dialog.waitFor();
    await noOverflow(page);
    for (let i = 0; i < 5; i++) {
      await page.keyboard.press('Tab'); assert.equal(await dialog.evaluate(el => el.contains(document.activeElement)), true);
    }
    await shot(page, `self-confirm-${viewport.width}`);
    await page.keyboard.press('Escape'); assert.equal(await dialog.count(), 0);
    assert.equal(await button(page, 'Xác nhận').evaluate(el => el === document.activeElement), true);
    await open(page, 'class-overview'); await button(page, 'Chốt điểm lớp').click();
    await shot(page, `class-blockers-${viewport.width}`); await noOverflow(page);
  }, viewport);

  await test('Reference approval labels and accessibility scan, with exact pre-existing AppShell issue reported', async page => {
    await open(page, 'reference');
    assert.ok((await page.locator('main').innerText()).includes('Khung UI đã chốt'));
    assert.equal(await page.getByRole('row').filter({ hasText: 'Q11' }).getByText('Đã chốt', { exact: true }).count(), 1);
    assert.equal(await page.getByRole('row').filter({ hasText: 'Q14' }).getByText('Đã chốt', { exact: true }).count(), 1);
    assert.equal(await page.getByRole('row').filter({ hasText: 'ROUTES' }).getByText('Chờ contract', { exact: true }).count(), 1);
    const brief = await page.request.get(`${origin}/UI-BRIEF.md`);
    assert.equal(brief.status(), 200);
    assert.ok((await brief.text()).includes('Nguồn triển khai UI'));
    const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
    await writeFile(`${out}/accessibility-reference.json`, JSON.stringify(results.violations, null, 2));
    // Full-page scan retained. The unmodified M1 AppShell brand aria-label omits the
    // visible "Công tác Sinh viên" text. This is reported, not fixed in shared scope.
    const baseline = results.violations.filter(item => item.id === 'label-content-name-mismatch'
      && item.nodes.length === 1 && item.nodes[0].html.includes('aria-label="DUT · Trang chủ"')
      && item.nodes[0].html.includes('title="DUT · Công tác Sinh viên"'));
    knownPreexisting.push(...baseline.map(item => ({ id: item.id, impact: item.impact, source: 'src/app/layouts/AppShell.tsx brand link', occurrences: 1 })));
    assert.deepEqual(results.violations.filter(item => !baseline.includes(item)).map(item => ({ id: item.id, impact: item.impact })), []);
    await shot(page, 'reference');
  });
} finally {
  await browser.close();
  const summary = { uiVersion, browser: 'Chrome headless', ui: 'SIMULATED', backend: 'not connected', database: 'not connected',
    run: results.length, pass: results.filter(r => r.status === 'PASS').length,
    fail: results.filter(r => r.status === 'FAIL').length, error: unexpected.length, skip: 0, knownPreexisting, results };
  await writeFile(`${out}/verification.json`, JSON.stringify(summary, null, 2));
  console.log(JSON.stringify({ ...summary, results: undefined }));
  if (summary.fail || summary.error || summary.run === 0) process.exitCode = 1;
}

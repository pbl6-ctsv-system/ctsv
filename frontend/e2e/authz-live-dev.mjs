// Real-browser Live DEV verification for AUTHZ-G1 against running .\dev.ps1 start
// (real Chrome + Vite HTTPS 5173 + Spring Boot HTTPS 8443 + SQL Server ctsv_dev V79).
// Works cleanly on a bare ctsv_dev after `.\dev.ps1 setup` + `Bootstrap-AuthzDev.ps1 -Action bootstrap`.
// All temporary mutations are reverted in try/finally with explicit HTTP status verification so ctsv_dev stays clean.
import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'https://127.0.0.1:5173';
const password = process.env.CTSV_DEV_PASSWORD;
if (!password) {
  throw new Error('Set CTSV_DEV_PASSWORD (see .\\dev.ps1 credentials) before running authz-live-dev.mjs.');
}
// Prevent Chrome child processes from inheriting the DEV password environment variable.
delete process.env.CTSV_DEV_PASSWORD;

const screenshotDir = process.env.AUTHZ_LIVE_SCREENSHOT_DIR ?? '';
const BASE_ADMIN = '/api/ctsv/nen-tang/quan-tri/phan-quyen';

const browser = await chromium.launch({ channel: 'chrome', headless: true });
let passed = 0;

function toLocalDateTimeInput(epochMs) {
  const d = new Date(epochMs);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

async function waitVisible(locator, timeout = 20000) {
  await locator.waitFor({ state: 'visible', timeout });
}

async function login(page, username, targetPath = '/') {
  const startedAt = Date.now();
  const apiTrace = [];
  const onReq = (req) => {
    const u = new URL(req.url());
    if (u.pathname.startsWith('/api/')) {
      apiTrace.push(`+${Date.now() - startedAt}ms REQ ${req.method()} ${u.pathname}`);
    }
  };
  const onResp = (res) => {
    const u = new URL(res.url());
    if (u.pathname.startsWith('/api/')) {
      apiTrace.push(`+${Date.now() - startedAt}ms RES ${res.request().method()} ${u.pathname} -> ${res.status()}`);
    }
  };
  const onFail = (req) => {
    const u = new URL(req.url());
    if (u.pathname.startsWith('/api/')) {
      apiTrace.push(`+${Date.now() - startedAt}ms FAIL ${req.method()} ${u.pathname} (${req.failure()?.errorText ?? 'unknown'})`);
    }
  };
  page.on('request', onReq);
  page.on('response', onResp);
  page.on('requestfailed', onFail);
  try {
    await page.goto(origin);
    await waitVisible(page.getByLabel('Tên đăng nhập', { exact: true }));
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill(password);

    const loginPromise = page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/xac-thuc/dang-nhap',
      { timeout: 25000 },
    );
    const bootPromise = page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-han',
      { timeout: 25000 },
    );
    bootPromise.catch(() => {});

    await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
    const loginRes = await loginPromise.catch((err) => {
      throw new Error(`Login wait failed for ${username} (trace=${JSON.stringify(apiTrace)}): ${err.message}`);
    });
    if (loginRes.status() !== 200) {
      const errJson = await loginRes.json().catch(() => null);
      throw new Error(
        `Login failed for ${username}: HTTP ${loginRes.status()} code=${errJson?.errorCode ?? errJson?.code ?? 'UNKNOWN'}`,
      );
    }
    const loginJson = await loginRes.json();
    const accessToken = loginJson?.accessToken ?? null;
    assert.ok(accessToken, `Expected accessToken from login response for ${username}`);

    const bootRes = await bootPromise.catch((err) => {
      throw new Error(`Bootstrap wait failed for ${username} (trace=${JSON.stringify(apiTrace)}): ${err.message}`);
    });
    if (bootRes.status() !== 200) {
      const errJson = await bootRes.json().catch(() => null);
      throw new Error(
        `Bootstrap failed for ${username}: HTTP ${bootRes.status()} code=${errJson?.errorCode ?? errJson?.code ?? 'UNKNOWN'}`,
      );
    }

    await waitVisible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
    if (targetPath !== '/') {
      const navBoot = page.waitForResponse(
        (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-han',
        { timeout: 25000 },
      );
      await page.goto(origin + targetPath);
      const navBootRes = await navBoot;
      assert.equal(navBootRes.status(), 200, `Bootstrap after nav to ${targetPath} failed: HTTP ${navBootRes.status()}`);
    }
    return { accessToken };
  } finally {
    page.off('request', onReq);
    page.off('response', onResp);
    page.off('requestfailed', onFail);
  }
}

async function openContext() {
  const context = await browser.newContext({
    viewport: { width: 1920, height: 1080 },
    ignoreHTTPSErrors: false,
  });
  const page = await context.newPage();
  page.setDefaultTimeout(20000);
  const pageErrors = [];
  page.on('pageerror', (err) => pageErrors.push(err.message));
  page.on('response', (res) => {
    const rawUrl = res.url();
    if (rawUrl.includes('/api/') && res.status() >= 500) {
      console.error(`[LIVE API ${res.status()}] ${res.request().method()} ${new URL(rawUrl).pathname}`);
    }
  });
  return { context, page, pageErrors };
}

try {
  // 1. LIVE-01: dev.sinhvien blocked on direct URLs and direct backend API calls (403)
  {
    const { context, page, pageErrors } = await openContext();
    try {
      const { accessToken: studentToken } = await login(page, 'dev.sinhvien', '/quan-tri/phan-quyen');
      await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));

      const drlNavBoot = page.waitForResponse(
        (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-han',
        { timeout: 25000 },
      );
      await page.goto(`${origin}/quan-ly/drl`);
      assert.equal((await drlNavBoot).status(), 200);
      await waitVisible(page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));

      const directStatus = await page.evaluate(
        async ({ path, token }) => {
          const res = await fetch(path, { headers: { Authorization: `Bearer ${token}` } });
          const body = await res.json().catch(() => null);
          return { status: res.status, errorCode: body?.errorCode ?? null };
        },
        { path: `${BASE_ADMIN}/cap-quyen`, token: studentToken },
      );
      assert.equal(directStatus.status, 403, `Expected 403 for dev.sinhvien on admin API, got ${directStatus.status}`);
      assert.ok(
        directStatus.errorCode === 'PERMISSION_DENIED' || directStatus.errorCode === 'PERMISSION_REVOKED_OR_CHANGED',
        `Unexpected errorCode: ${directStatus.errorCode}`,
      );
      assert.deepEqual(pageErrors, [], `Unexpected page errors: ${pageErrors.join('; ')}`);
      passed++;
      console.log('PASS LIVE-01-dev-sinhvien-blocked (REAL Chrome + Spring Boot 8443 + ctsv_dev V79)');
    } finally {
      await context.close();
    }
  }

  // 2. LIVE-02 + LIVE-03 + LIVE-04: dev.admin 4 tabs + dual direct roles UNION + extend + hot sync no-logout
  //    + LegacyAdapter + L1A edit + disable L1A forces logout, then verified full restore in finally.
  const adminEnv = await openContext();
  const specialistEnv = await openContext();
  let adminToken = null;
  let specialistUserId = null;
  let originalSpecialistName = null;
  let originalSpecialistEmail = null;
  let originalCvDrlGrantedCodes = [];
  let createdGrantIds = [];
  let maxPreExistingGrantId = null;
  let templateChanged = false;
  let syncSwitchedOff = false;
  let specialistDisabled = false;

  const adminApi = async (method, path, body = null, extraHeaders = {}) => {
    return adminEnv.page.evaluate(
      async ({ m, p, b, h, tok }) => {
        const headers = {
          Authorization: `Bearer ${tok}`,
          'X-CSRF-Protection': '1',
          ...h,
        };
        if (b !== null) headers['Content-Type'] = 'application/json';
        const res = await fetch(p, {
          method: m,
          headers,
          body: b !== null ? JSON.stringify(b) : undefined,
        });
        const text = await res.text();
        let json = null;
        if (text) {
          try {
            json = JSON.parse(text);
          } catch (parseErr) {
            json = { rawText: text, parseError: String(parseErr) };
          }
        }
        return { status: res.status, etag: res.headers.get('etag'), json };
      },
      { m: method, p: path, b: body, h: extraHeaders, tok: adminToken },
    );
  };

  const adminApiExpectOk = async (step, method, path, body = null, extraHeaders = {}) => {
    const res = await adminApi(method, path, body, extraHeaders);
    if (res.status < 200 || res.status >= 300) {
      throw new Error(
        `Cleanup failed at ${step}: ${method} ${path} -> HTTP ${res.status} (${res.json?.errorCode ?? res.json?.code ?? 'UNKNOWN'})`,
      );
    }
    return res;
  };

  const tab1Panel = adminEnv.page.getByRole('tabpanel', { name: /Cấp quyền/ });
  const tab2Panel = adminEnv.page.getByRole('tabpanel', { name: /Ma trận quyền/ });
  const tab3Panel = adminEnv.page.getByRole('tabpanel', { name: /Tắt \/ Bật khẩn cấp/ });
  const tab4Panel = adminEnv.page.getByRole('tabpanel', { name: /Nhật ký/ });

  const filterTab1ActiveGrants = async () => {
    const activeBtn = tab1Panel
      .getByRole('group', { name: 'Lọc nhanh theo trạng thái hiệu lực', exact: true })
      .getByRole('button', { name: 'Đang hiệu lực', exact: true });
    await waitVisible(activeBtn);
    if ((await activeBtn.getAttribute('aria-pressed')) === 'true') {
      return;
    }
    const [activeGrantsRes] = await Promise.all([
      adminEnv.page.waitForResponse(
        (res) => {
          const u = new URL(res.url());
          return (
            u.pathname === `${BASE_ADMIN}/cap-quyen` &&
            res.request().method() === 'GET' &&
            u.searchParams.get('status') === 'ACTIVE'
          );
        },
        { timeout: 20000 },
      ),
      activeBtn.click(),
    ]);
    assert.equal(
      activeGrantsRes.status(),
      200,
      `Expected 200 from GET /cap-quyen?status=ACTIVE, got ${activeGrantsRes.status()}`,
    );
  };

  let mainError = null;
  try {
    ({ accessToken: adminToken } = await login(adminEnv.page, 'dev.admin', '/quan-tri/phan-quyen'));
    await waitVisible(adminEnv.page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
    await filterTab1ActiveGrants();
    await waitVisible(adminEnv.page.locator('tbody tr', { hasText: 'Quản trị CTSV' }).first());

    // Verify Tab 1 module filter has ONLY CTSV + DRL (real V66 catalog)
    const moduleOpts = await adminEnv.page
      .getByLabel('Phân hệ', { exact: true })
      .locator('option')
      .evaluateAll((opts) => opts.map((o) => o.value));
    assert.deepEqual(moduleOpts, ['', 'CTSV', 'DRL'], 'Live DEV Tab 1 filter must only show CTSV + DRL');

    if (screenshotDir) {
      await adminEnv.page.screenshot({ path: `${screenshotDir}/live-dev-tab1-admin.png`, fullPage: false });
    }

    // Read dev.chuyenvien L1A identity metadata and current cv_ctsv/DRL granted codes for exact restore in finally
    const dirRes = await adminApi('GET', `${BASE_ADMIN}/nguoi-dung?keyword=dev.specialist&size=10`);
    assert.equal(dirRes.status, 200);
    const spRow = (dirRes.json?.items ?? []).find((u) => u.email === 'dev.specialist@example.invalid');
    assert.ok(spRow, 'Expected dev.specialist@example.invalid in L1A directory');
    specialistUserId = spRow.userId;
    originalSpecialistName = spRow.fullName;
    originalSpecialistEmail = spRow.email;

    const initTplRes = await adminApi('GET', `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`);
    assert.equal(initTplRes.status, 200);
    originalCvDrlGrantedCodes = (initTplRes.json?.permissions ?? [])
      .filter((p) => p.granted)
      .map((p) => p.permissionCode);
    assert.ok(originalCvDrlGrantedCodes.length > 0, 'Expected non-empty cv_ctsv/DRL template');

    // Compute a safe effectiveFrom >= ceilMinute(latestEndMs) and <= now so repeated runs never overlap
    // (CreateGrantModal defaults to Date.now() - 60_000 floored to :00, so we set Bắt đầu hiệu lực explicitly).
    const existingGrants = await adminApi('GET', `${BASE_ADMIN}/cap-quyen?userId=${specialistUserId}&moduleCode=DRL&size=20`);
    assert.equal(existingGrants.status, 200);
    const existingItems = existingGrants.json?.items ?? [];
    maxPreExistingGrantId = existingItems
      .map((g) => Number(g.grantId))
      .reduce((max, id) => (Number.isFinite(id) && id > max ? id : max), 0);
    const latestEndMs = existingItems
      .map((g) => (g.effectiveTo ? Date.parse(g.effectiveTo) : 0))
      .reduce((max, ms) => (Number.isFinite(ms) && ms > max ? ms : max), 0);
    const safeStartMs = Math.max(
      Math.floor(Date.now() / 60000) * 60000,
      latestEndMs > 0 ? Math.ceil(latestEndMs / 60000) * 60000 : 0,
    );
    if (Date.now() < safeStartMs + 500) {
      await new Promise((resolve) => setTimeout(resolve, safeStartMs + 500 - Date.now()));
    }
    const safeStartInput = toLocalDateTimeInput(safeStartMs);

    // --- Tab 1: Grant dual direct roles on DRL to dev.chuyenvien (cv_ctsv with DENY drl.round.read + pho_truong_phong) ---
    const pickerUsers1 = adminEnv.page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/nguoi-dung` && res.request().method() === 'GET',
      { timeout: 20000 },
    );
    await adminEnv.page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    let dialog = adminEnv.page.locator('dialog[open]');
    await waitVisible(dialog);
    const pickerUsers1Res = await pickerUsers1;
    assert.equal(pickerUsers1Res.status(), 200, `UserPicker GET /nguoi-dung failed: HTTP ${pickerUsers1Res.status()}`);
    await dialog.getByRole('button', { name: /dev\.specialist@example\.invalid/ }).click().catch(async (err) => {
      const snippet = (await dialog.innerText().catch(() => '<unreadable>')).slice(0, 400);
      throw new Error(`UserPicker missing dev.specialist (dialogText=${JSON.stringify(snippet)}): ${err.message}`);
    });
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    assert.equal(await dialog.getByLabel('Phân hệ áp dụng').inputValue(), 'DRL');
    await dialog.getByLabel('Bắt đầu hiệu lực', { exact: true }).fill(safeStartInput);
    await waitVisible(dialog.getByText('drl.round.read'));
    await dialog.getByRole('checkbox', { name: /drl\.round\.read/ }).uncheck();
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Live DEV AUTHZ-G1: cap cv_ctsv DRL bo tich drl.round.read');

    const [postGrant1Res] = await Promise.all([
      adminEnv.page.waitForResponse(
        (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.request().method() === 'POST',
        { timeout: 30000 },
      ),
      dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click(),
    ]);
    assert.equal(postGrant1Res.status(), 201, `Expected 201 creating cv_ctsv DRL grant, got ${postGrant1Res.status()}`);
    const grant1Json = await postGrant1Res.json();
    assert.ok(grant1Json?.grantId, 'Expected grantId from 1st POST /cap-quyen');
    createdGrantIds.push(grant1Json.grantId);
    await waitVisible(adminEnv.page.getByText(/Đã cấp quyền Chuyên viên CTSV/));

    // Grant 2nd concurrent direct role on SAME DRL subsystem: pho_truong_phong
    await adminEnv.page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    dialog = adminEnv.page.locator('dialog[open]');
    await waitVisible(dialog);
    await dialog.getByRole('button', { name: /dev\.specialist@example\.invalid/ }).click();
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('pho_truong_phong');
    assert.equal(await dialog.getByLabel('Phân hệ áp dụng').inputValue(), 'DRL');
    await dialog.getByLabel('Bắt đầu hiệu lực', { exact: true }).fill(safeStartInput);
    await waitVisible(dialog.getByText('drl.round.approve'));
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Live DEV AUTHZ-G1: kiem them pho_truong_phong DRL');

    const [postGrant2Res] = await Promise.all([
      adminEnv.page.waitForResponse(
        (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.request().method() === 'POST',
        { timeout: 30000 },
      ),
      dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click(),
    ]);
    assert.equal(postGrant2Res.status(), 201, `Expected 201 creating pho_truong_phong DRL grant, got ${postGrant2Res.status()}`);
    const grant2Json = await postGrant2Res.json();
    assert.ok(grant2Json?.grantId, 'Expected grantId from 2nd POST /cap-quyen');
    createdGrantIds.push(grant2Json.grantId);
    await waitVisible(adminEnv.page.getByText(/Đã cấp quyền Phó Trưởng phòng/));
    assert.equal(createdGrantIds.length, 2, 'Expected 2 concurrent DRL grants created');

    // Verify User Effective Modal shows drl.round.read STILL effective via UNION (from pho_truong_phong)
    const adminInspector = adminEnv.page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    const cvRow = adminEnv.page
      .locator('tbody tr', { hasText: 'Chuyên viên CTSV' })
      .filter({ hasText: 'Đang hiệu lực' })
      .first();
    await cvRow.click();
    await waitVisible(adminInspector);
    await adminInspector.getByRole('button', { name: 'Xem quyền hiệu lực đầy đủ', exact: true }).click();
    const effDialog = adminEnv.page.locator('dialog[open]').first();
    await waitVisible(effDialog.getByText('drl.round.read'));
    await waitVisible(effDialog.getByText('drl.round.approve'));
    await effDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

    // Detail modal from Inspector: (1) extend/update effectiveTo (PATCH /cap-quyen) verifying DENY drl.round.read is preserved,
    //               (2) retick drl.round.read DENY -> save cleanly
    await adminInspector.getByRole('button', { name: 'Điều chỉnh · Gia hạn', exact: true }).click();
    const detailDialog = adminEnv.page.locator('dialog[open]').first();
    await waitVisible(detailDialog);
    await detailDialog.getByLabel('Không giới hạn thời gian (clearEffectiveTo)', { exact: true }).uncheck();
    await detailDialog.getByLabel('Kết thúc hiệu lực', { exact: true }).fill(toLocalDateTimeInput(Date.now() + 7 * 86400 * 1000));
    await detailDialog.getByRole('button', { name: 'Lưu thời hạn', exact: true }).click();
    let confirmDialog = adminEnv.page.locator('dialog[open]').last();
    await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: gia han ban cap giu nguyen DENY');
    await confirmDialog.getByRole('button', { name: 'Lưu thời hạn', exact: true }).click();
    await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));
    assert.equal(
      await detailDialog.getByRole('checkbox', { name: /drl\.round\.read/ }).isChecked(),
      false,
      'Extending/updating grant window must preserve existing DENY drl.round.read',
    );

    await detailDialog.getByRole('checkbox', { name: /drl\.round\.read/ }).check();
    await detailDialog.getByRole('button', { name: 'Lưu bỏ tích', exact: true }).click();
    confirmDialog = adminEnv.page.locator('dialog[open]').last();
    await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: tich lai quyen drl.round.read');
    await confirmDialog.getByRole('button', { name: 'Lưu mục bỏ tích', exact: true }).click();
    await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));
    await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

    // --- Tab 2: 2D Matrix edit & immediate revert ---
    await adminEnv.page.getByRole('tab', { name: /2\. Ma trận quyền/ }).click();
    await waitVisible(tab2Panel.getByText('drl.record.adjust'));
    await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    const adjustBox = tab2Panel.getByRole('checkbox', { name: /drl\.record\.adjust.*cv_ctsv/ });
    assert.equal(await adjustBox.isChecked(), true);
    await adjustBox.uncheck();
    templateChanged = true;
    await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
    let saveModal = adminEnv.page.locator('dialog[open]').last();
    await saveModal.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: thu cap nhat mau quyen cv_ctsv DRL');
    await saveModal.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
    await waitVisible(tab2Panel.getByText(/Đã lưu cập nhật ma trận quyền/));

    // Revert template immediately
    await waitVisible(tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }));
    await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    await tab2Panel.getByRole('checkbox', { name: /drl\.record\.adjust.*cv_ctsv/ }).check();
    await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
    saveModal = adminEnv.page.locator('dialog[open]').last();
    await saveModal.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: khoi phuc mau quyen cv_ctsv DRL');
    await saveModal.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
    await waitVisible(tab2Panel.getByText(/Đã lưu cập nhật ma trận quyền/));
    templateChanged = false;

    // --- Tab 3: Kill-switch protected locks + ctsv.sync.manage OFF -> ON ---
    await adminEnv.page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ }).click();
    await waitVisible(tab3Panel.getByText('ctsv.sync.manage'));
    assert.equal(await tab3Panel.getByRole('switch', { name: /admin_ctsv/ }).isDisabled(), true);
    assert.equal(await tab3Panel.getByRole('switch', { name: /ctsv\.roles\.manage/ }).isDisabled(), true);

    const syncSwitch = tab3Panel.getByRole('switch', { name: /ctsv\.sync\.manage/ });
    await syncSwitch.click();
    let ksConfirm = adminEnv.page.locator('dialog[open]').last();
    await ksConfirm.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: tat thu cong tac ctsv.sync.manage');
    syncSwitchedOff = true;
    await ksConfirm.getByRole('button', { name: 'Xác nhận tắt khẩn cấp', exact: true }).click();
    await waitVisible(tab3Panel.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));

    await waitVisible(tab3Panel.locator('button[role="switch"][aria-checked="false"]', { hasText: 'Đang tắt' }));
    await syncSwitch.click();
    ksConfirm = adminEnv.page.locator('dialog[open]').last();
    await ksConfirm.getByLabel(/Lý do thực hiện/).fill('Live DEV AUTHZ-G1: bat lai cong tac ctsv.sync.manage');
    await ksConfirm.getByRole('button', { name: 'Xác nhận bật lại', exact: true }).click();
    await waitVisible(tab3Panel.getByText(/Đã bật lại mã quyền ctsv\.sync\.manage/));
    syncSwitchedOff = false;

    // --- Tab 4: Audit log shows atomic records + On-Demand Inspector diff ---
    await adminEnv.page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
    await waitVisible(tab4Panel.locator('tbody tr').first());
    await tab4Panel.locator('tbody tr').first().click();
    const auditInspector = adminEnv.page.locator('aside[aria-label*="Chi tiết nhật ký phân quyền"]');
    await waitVisible(auditInspector);
    await adminEnv.page.keyboard.press('Escape');
    passed++;
    console.log('PASS LIVE-02-dev-admin-4-tabs-dual-roles-extend-deny-union (REAL Chrome + Spring Boot 8443 + ctsv_dev V79)');

    // --- LIVE-03: Two concurrent real browser sessions — dev.chuyenvien sees /quan-ly/drl,
    //              dev.admin revokes both DRL grants -> dev.chuyenvien hot-syncs WITHOUT reload or logout
    //              (redirects to '/', shows hot-sync notice, hides Quản lý sidebar; direct /quan-ly/drl blocked),
    //              and LegacyAdapter still serves legacy MGHP cleanly! ---
    await login(specialistEnv.page, 'dev.chuyenvien', '/quan-ly/drl');
    await waitVisible(specialistEnv.page.getByRole('heading', { name: 'Quản lý Điểm rèn luyện toàn trường', exact: true }));
    await waitVisible(specialistEnv.page.getByText('drl.round.approve'));

    // dev.admin revokes both DRL grants of dev.chuyenvien via Tab 1 Inspector + Detail modal
    await adminEnv.page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
    await filterTab1ActiveGrants();
    for (const roleLabel of ['Chuyên viên CTSV', 'Phó Trưởng phòng']) {
      const targetRow = tab1Panel
        .locator('tbody tr', { hasText: roleLabel })
        .filter({ hasText: 'Đang hiệu lực' })
        .first();
      await targetRow.click();
      await waitVisible(adminInspector);
      await adminInspector.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      const d = adminEnv.page.locator('dialog[open]').first();
      await waitVisible(d);
      await d.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      const c = adminEnv.page.locator('dialog[open]').last();
      await c.getByLabel(/Lý do thực hiện/).fill(`Live DEV AUTHZ-G1: thu hoi ${roleLabel} kiem dong bo nong`);
      await c.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await waitVisible(d.getByText('Lượt cấp đã kết thúc · Chỉ đọc toàn phần', { exact: true }));
      await d.getByRole('button', { name: 'Đóng', exact: true }).click();
    }
    createdGrantIds = [];

    // Trigger Channel 3 visibilitychange hot-sync on specialistEnv (NO reload, NO logout!)
    // Per frontend-admin.md §3.1-§3.2 & App.tsx:233-243, SPA redirects to '/', displays hot-sync notice, and removes Quản lý nav.
    const hotSyncPromise = specialistEnv.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-han',
      { timeout: 20000 },
    );
    await specialistEnv.page.evaluate(() => {
      document.dispatchEvent(new Event('visibilitychange'));
    });
    const hotSyncRes = await hotSyncPromise;
    assert.equal(hotSyncRes.status(), 200, `Expected 200 from hot-sync bootstrap, got ${hotSyncRes.status()}`);
    await specialistEnv.page.waitForFunction(() => window.location.pathname !== '/quan-ly/drl', null, { timeout: 15000 });
    await waitVisible(specialistEnv.page.getByText(/Quyền truy cập của bạn vừa được cập nhật/));
    const specialistNav = specialistEnv.page.getByRole('navigation', { name: 'Chức năng CTSV', exact: true });
    assert.equal(
      await specialistNav.getByRole('link', { name: /Điểm rèn luyện/ }).count(),
      0,
      'Sidebar must remove revoked DRL management links after hot-sync',
    );
    assert.equal(
      await specialistEnv.page.getByLabel('Tên đăng nhập', { exact: true }).count(),
      0,
      'Revoking DRL grants must NOT log dev.chuyenvien out',
    );

    // Direct deep-link back to /quan-ly/drl is now blocked by Route Guard
    const blockedNavBoot = specialistEnv.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-han',
      { timeout: 25000 },
    );
    await specialistEnv.page.goto(`${origin}/quan-ly/drl`);
    assert.equal((await blockedNavBoot).status(), 200);
    await waitVisible(specialistEnv.page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }));

    // Verify LegacyAdapter still serves legacy MGHP route cleanly for dev.chuyenvien (la_grant_chuan = 0 intact)
    const legacyProbe = specialistEnv.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/ctsv/nen-tang/toi/quyen-giao-dien',
      { timeout: 25000 },
    );
    await specialistEnv.page.goto(`${origin}/mghp/truy-linh`);
    const legacyProbeRes = await legacyProbe;
    assert.equal(legacyProbeRes.status(), 200, 'Expected 200 from lazy legacy /quyen-giao-dien probe');
    const legacyProbeJson = await legacyProbeRes.json();
    assert.equal(legacyProbeJson.mghpSpecialist, true, 'dev.chuyenvien legacy mghp_chuyen_vien must remain active');
    await waitVisible(specialistEnv.page.getByRole('heading', { name: 'Truy lĩnh học phí', exact: true }));
    assert.equal(
      await specialistEnv.page.getByRole('heading', { name: 'Không có quyền truy cập', exact: true }).count(),
      0,
      'LegacyAdapter must remain accessible for dev.chuyenvien legacy MGHP role',
    );
    passed++;
    console.log('PASS LIVE-03-hot-sync-no-logout-and-legacy-adapter (REAL Chrome + Spring Boot 8443 + ctsv_dev V79)');

    // --- LIVE-04: L1A edit + disable account forces 403 ACCOUNT_DISABLED logout, then restore ---
    await adminEnv.page.getByRole('button', { name: 'Danh bạ & Kích hoạt', exact: true }).click();
    const idDialog = adminEnv.page.locator('dialog[open]').first();
    await idDialog.getByRole('tab', { name: /Danh bạ CTSV/ }).click();
    await waitVisible(idDialog.getByText('dev.specialist@example.invalid').first());
    const spTr = idDialog.locator('tbody tr', { hasText: 'dev.specialist@example.invalid' }).first();
    await spTr.getByRole('button', { name: 'Cập nhật', exact: true }).click();
    const editDialog = adminEnv.page.locator('dialog[open]').last();
    await waitVisible(editDialog);
    await editDialog.getByLabel('Họ và tên').fill('Cán bộ DEV kiểm chứng L1A');
    await editDialog.getByLabel('Cho phép truy cập cổng CTSV', { exact: true }).uncheck();
    await editDialog.getByLabel(/Lý do cập nhật/).fill('Live DEV AUTHZ-G1: khoa tam L1A kiem buoc dang xuat');
    specialistDisabled = true;
    await editDialog.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();
    await waitVisible(idDialog.getByText(/Đã cập nhật hồ sơ CTSV cho/));

    // Reload specialistEnv -> backend EntryFilter returns 403 ACCOUNT_DISABLED (RELOGIN) -> forced back to login screen!
    await specialistEnv.page.reload();
    await waitVisible(specialistEnv.page.getByLabel('Tên đăng nhập', { exact: true }));
    await waitVisible(specialistEnv.page.getByText(/Tài khoản CTSV của bạn đã bị vô hiệu hóa/));
    passed++;
    console.log('PASS LIVE-04-l1a-edit-and-disable-forces-logout (REAL Chrome + Spring Boot 8443 + ctsv_dev V79)');

    assert.deepEqual(adminEnv.pageErrors, [], `Admin page errors: ${adminEnv.pageErrors.join('; ')}`);
    assert.deepEqual(specialistEnv.pageErrors, [], `Specialist page errors: ${specialistEnv.pageErrors.join('; ')}`);
  } catch (err) {
    mainError = err;
    throw err;
  } finally {
    // Verified full revert via admin API so ctsv_dev never stays silently mutated even on partial failure.
    const cleanupErrors = [];
    if (adminToken) {
      const revokedIds = new Set();
      const revokeGrantIfNotEnded = async (gid, reason) => {
        const key = String(gid);
        if (revokedIds.has(key)) return;
        revokedIds.add(key);
        const g = await adminApiExpectOk(`read grant ${key}`, 'GET', `${BASE_ADMIN}/cap-quyen/${key}`);
        const grantStatus = g.json?.effectiveBreakdown?.grantStatus;
        if (g.etag && grantStatus !== 'ENDED') {
          await adminApiExpectOk(
            `revoke grant ${key}`,
            'POST',
            `${BASE_ADMIN}/cap-quyen/${key}/thu-hoi`,
            { reason },
            { 'If-Match': g.etag },
          );
        }
      };

      for (const gid of createdGrantIds) {
        try {
          await revokeGrantIfNotEnded(gid, 'Live DEV AUTHZ-G1 cleanup: thu hoi grant thu nghiem');
        } catch (cleanupErr) {
          cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
        }
      }
      if (specialistUserId && maxPreExistingGrantId !== null) {
        try {
          const residualRes = await adminApiExpectOk(
            'list residual DRL grants',
            'GET',
            `${BASE_ADMIN}/cap-quyen?userId=${specialistUserId}&moduleCode=DRL&size=20`,
          );
          const residualGrants = (residualRes.json?.items ?? []).filter(
            (g) => g.grantStatus !== 'ENDED' && Number(g.grantId) > maxPreExistingGrantId,
          );
          for (const g of residualGrants) {
            try {
              await revokeGrantIfNotEnded(
                g.grantId,
                'Live DEV AUTHZ-G1 cleanup: thu hoi grant ton du sau timeout',
              );
            } catch (cleanupErr) {
              cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
            }
          }
        } catch (cleanupErr) {
          cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
        }
      }
      if (templateChanged && originalCvDrlGrantedCodes.length > 0) {
        try {
          const t = await adminApiExpectOk('read cv_ctsv/DRL template', 'GET', `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`);
          if (t.etag) {
            await adminApiExpectOk(
              'restore cv_ctsv/DRL template',
              'PUT',
              `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`,
              { permissionCodes: originalCvDrlGrantedCodes, reason: 'Live DEV AUTHZ-G1 cleanup: khoi phuc mau quyen' },
              { 'If-Match': t.etag },
            );
          }
        } catch (cleanupErr) {
          cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
        }
      }
      if (syncSwitchedOff) {
        try {
          const perms = await adminApiExpectOk('list permissions', 'GET', `${BASE_ADMIN}/quyen`);
          const syncPerm = (perms.json ?? []).find((p) => p.permissionCode === 'ctsv.sync.manage');
          if (syncPerm?.etag && !syncPerm.active) {
            await adminApiExpectOk(
              're-enable ctsv.sync.manage',
              'PATCH',
              `${BASE_ADMIN}/quyen/ctsv.sync.manage/trang-thai`,
              { active: true, reason: 'Live DEV AUTHZ-G1 cleanup: bat lai ctsv.sync.manage' },
              { 'If-Match': syncPerm.etag },
            );
          }
        } catch (cleanupErr) {
          cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
        }
      }
      if (specialistUserId && specialistDisabled) {
        try {
          const cur = await adminApiExpectOk(
            `read L1A user ${specialistUserId}`,
            'GET',
            `${BASE_ADMIN}/nguoi-dung/${specialistUserId}`,
          );
          if (cur.etag) {
            await adminApiExpectOk(
              `restore L1A user ${specialistUserId}`,
              'PATCH',
              `${BASE_ADMIN}/nguoi-dung/${specialistUserId}`,
              {
                fullName: originalSpecialistName || 'Cán bộ DEV giả lập',
                email: originalSpecialistEmail || 'dev.specialist@example.invalid',
                active: true,
                reason: 'Live DEV AUTHZ-G1 cleanup: mo khoa lai dev.chuyenvien',
              },
              { 'If-Match': cur.etag },
            );
          }
        } catch (cleanupErr) {
          cleanupErrors.push(cleanupErr?.message ?? String(cleanupErr));
        }
      }
    }
    await adminEnv.context.close();
    await specialistEnv.context.close();
    if (cleanupErrors.length > 0) {
      const summary = `Live DEV cleanup failed (ctsv_dev may need review): ${cleanupErrors.join(' | ')}`;
      console.error(summary);
      if (!mainError) {
        throw new Error(summary);
      }
    }
  }

  console.log(`\nALL ${passed}/4 LIVE DEV AUTHZ-G1 scenarios PASSED on real Chrome + Spring Boot 8443 + ctsv_dev V79.`);
} finally {
  await browser.close();
}

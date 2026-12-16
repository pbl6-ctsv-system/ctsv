import assert from "node:assert/strict";
import { BASE_ADMIN, createAdminFixtures, registerAdminStubRoutes } from "../authz-admin-stub.mjs";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
import { createAdminCaseRunner, waitVisible, confirmDiscard, openPermissionOptions, screenshotDir } from '../admin-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';

export async function checkCatalogCommands({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  let forceDrl412Once = true;

  let failPermsUntilRetry = true;

  let mutateExtConcurrentlyOnce = true;

  let forceExt503Once = true;

  await runCase('AUTHZ09-U08-empty-legacy-account-keeps-matrix', {}, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates&activateAccountId=%20+');
    await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
    await waitVisible(page.getByRole('tab', { name: /Ma trận quyền/, selected: true }));
    await waitVisible(page.getByText('ctsv.roles.manage'));
    assert.equal(await page.locator('dialog[open]').count(), 0);
    assert.equal(recordedRequests.some((r) => r.pathname.startsWith('/api/ctsv/nen-tang/quan-tri/nguoi-dung')), false);
  });

  await runCase(
    'AUTHZ07-B05-tab2-2d-matrix-v66-ctsv-drl-only-and-412-reload',
    {
      hooks: {
        onRequest: ({ method, pathname, headers }) => {
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`) {
            assert.notEqual(headers['if-match'], '"role-cv_ctsv-v1"', 'MUST send composite template ETag, NEVER role.etag');
            if (forceDrl412Once) {
              forceDrl412Once = false;
              return { status: 412, json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' } };
            }
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/phan-quyen');
      // Keyboard ArrowRight twice in a row (Tab 1 -> Tab 2 -> Tab 3) keeps focus inside tablist, then ArrowLeft -> Tab 2
      const tab1 = page.getByRole('tab', { name: /1\. Cấp quyền/ });
      await tab1.focus();
      await page.keyboard.press('ArrowRight');
      const tab2 = page.getByRole('tab', { name: /2\. Ma trận quyền/ });
      assert.equal(await tab2.getAttribute('aria-selected'), 'true');
      await page.keyboard.press('ArrowRight');
      const tab3 = page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ });
      assert.equal(await tab3.getAttribute('aria-selected'), 'true', '2nd ArrowRight must retain focus and advance to Tab 3');
      await page.keyboard.press('ArrowLeft');
      assert.equal(await tab2.getAttribute('aria-selected'), 'true');
      const tab2Panel = page.getByRole('tabpanel', { name: /Ma trận quyền/ });
      await waitVisible(tab2Panel.getByText('ctsv.roles.manage'));
      await waitVisible(tab2Panel.getByText('drl.record.adjust'));

      // Real V66 scope invariant: ZERO empty MGHP/HOC_BONG/SHCN groups rendered or fetched!
      for (const emptyMod of ['Miễn giảm học phí', 'Học bổng', 'Sinh hoạt chủ nhiệm']) {
        assert.equal(await tab2Panel.getByText(emptyMod).count(), 0, `Tab 2 must NOT render empty out-of-scope module "${emptyMod}"`);
      }
      const emptyModGets = recordedRequests.filter(
        (r) =>
          r.method === 'GET' &&
          /\/vai-tro\/[^/]+\/phan-he\/(MGHP|HOC_BONG|SHCN)\/quyen$/.test(r.pathname),
      );
      assert.equal(emptyModGets.length, 0, 'Tab 2 must NOT fetch empty out-of-scope modules');

      // Verify 2-level group headers + inline lock icon on admin_ctsv + locked aria-label + ZERO defaultDenied
      await waitVisible(tab2Panel.getByRole('columnheader', { name: /Cấp trực tiếp/ }));
      await waitVisible(tab2Panel.getByRole('columnheader', { name: /Theo phân công/ }));
      const adminHeader = tab2Panel.getByRole('columnheader', { name: /Quản trị hệ thống/ });
      await waitVisible(adminHeader.getByLabel('Có quyền lõi bảo vệ', { exact: true }));
      assert.equal(await tab2Panel.getByText('Chặn mặc định').count(), 0, 'Must NOT render dropped defaultDenied tag');
      await waitVisible(tab2Panel.getByText('Đang tắt khẩn cấp'));
      const lockedAdminPerm = tab2Panel.getByRole('checkbox', {
        name: /ctsv\.roles\.manage.*admin_ctsv.*Quyền bảo vệ bắt buộc/,
      });
      assert.equal(await lockedAdminPerm.isDisabled(), true);
      const usersPerm = tab2Panel.getByRole('checkbox', { name: /ctsv\.users\.manage.*admin_ctsv/ });
      assert.equal(await usersPerm.isChecked(), true);
      await adminHeader.getByRole('button', { name: /Chỉnh sửa quyền/ }).click();
      assert.equal(await usersPerm.isEnabled(), true);
      assert.equal(await lockedAdminPerm.isDisabled(), true);
      await usersPerm.uncheck();
      await usersPerm.check();

      // Verify accordion collapse remains responsive while searching (single-source-of-truth expandedModules!)
      const searchBox = tab2Panel.getByRole('searchbox', { name: 'Tìm tên quyền hoặc mã quyền' });
      await searchBox.fill('drl.round.read');
      const drlGroupBtn = tab2Panel.locator('table').getByRole('button', { name: /Điểm rèn luyện/ });
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'true');
      await drlGroupBtn.click();
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'false', 'Accordion must collapse cleanly even during search');
      await searchBox.fill('');
      await drlGroupBtn.click();
      assert.equal(await drlGroupBtn.getAttribute('aria-expanded'), 'true');

      // Enter edit mode for cv_ctsv -> check drl.round.read -> screenshot -> 412 reload -> save cleanly
      await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await tab2Panel.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await waitVisible(tab2Panel.getByText(/1 thay đổi chưa lưu trên 1 cặp vai trò – phân hệ/));

      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab2-desktop.png`, fullPage: false });
      }

      await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal = page.locator('dialog[open]').last();
      await waitVisible(saveModal.getByText('Xác nhận lưu ma trận quyền vai trò'));
      await saveModal.getByLabel(/Lý do thực hiện/).fill('Bổ sung quyền xem tiến độ đợt cho chuyên viên ĐRL');
      await saveModal.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(saveModal.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await saveModal.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(tab2Panel.getByText('drl.round.read'));

      await tab2Panel.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await tab2Panel.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await tab2Panel.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal2 = page.locator('dialog[open]').last();
      await saveModal2.getByLabel(/Lý do thực hiện/).fill('Lưu mẫu quyền chuyên viên ĐRL sau đồng bộ ETag');
      await saveModal2.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(tab2Panel.getByText(/Đã lưu cập nhật ma trận quyền cho 1 cặp vai trò – phân hệ/));
    },
  );

  await runCase(
    'AUTHZ07-B06-tab3-kill-switch-switchboard-protected-and-sync',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (failPermsUntilRetry && method === 'GET' && pathname === `${BASE_ADMIN}/quyen`) {
            return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE', authzAction: 'NONE' } };
          }
          return null;
        },
      },
    },
    async ({ page, login }) => {
      await login('/quan-tri/phan-quyen?tab=switches');
      await waitVisible(page.getByRole('heading', { name: 'Vai trò hệ thống', exact: true }));

      // Initial GET /quyen error MUST display "Lỗi tải" (NOT stuck on "Đang tải…") and keep "Tất cả" pressed
      const permSection = page.getByRole('region', { name: 'Công tắc khẩn cấp danh mục mã quyền' });
      await waitVisible(permSection.getByText('Lỗi tải'));
      assert.equal(await permSection.getByText('Đang tải…').count(), 0, 'Errored permission header must NOT stick on "Đang tải…"');
      const modTabs = page.getByRole('group', { name: 'Chọn phân hệ mã quyền' });
      assert.equal(await modTabs.getByRole('button', { name: /Tất cả/ }).getAttribute('aria-pressed'), 'true');
      failPermsUntilRetry = false;
      await permSection.getByRole('button', { name: 'Thử lại', exact: true }).click();
      await waitVisible(page.getByText('ctsv.sync.manage'));

      const adminRoleSwitch = page.getByRole('switch', { name: /admin_ctsv/ });
      const rolesPermSwitch = page.getByRole('switch', { name: /ctsv\.roles\.manage/ });
      const syncPermSwitch = page.getByRole('switch', { name: /ctsv\.sync\.manage/ });
      assert.equal(await adminRoleSwitch.isDisabled(), true, 'admin_ctsv role switch must be locked');
      assert.equal(await rolesPermSwitch.isDisabled(), true, 'ctsv.roles.manage switch must be locked');
      assert.equal(await syncPermSwitch.isDisabled(), false, 'ctsv.sync.manage must remain toggleable');
      assert.match(await syncPermSwitch.textContent() ?? '', /Đang bật/, 'Switch must carry explicit visible text label');

      // Module tabs must show ONLY CTSV + DRL + Tất cả (ZERO empty MGHP/HOC_BONG/SHCN tabs!)
      const tabLabels = await modTabs.getByRole('button').allTextContents();
      assert.equal(tabLabels.length, 3, `Expected exactly 3 tabs (CTSV, DRL, Tất cả), got ${tabLabels.join(', ')}`);
      for (const emptyMod of ['Miễn giảm học phí', 'Học bổng', 'Sinh hoạt chủ nhiệm']) {
        assert.equal(await modTabs.getByText(emptyMod).count(), 0, `Tab 3 must NOT render empty tab "${emptyMod}"`);
      }
      const drlModTab = modTabs.getByRole('button', { name: /Điểm rèn luyện/ });
      assert.match(await drlModTab.textContent() ?? '', /1 tắt/);

      if (screenshotDir) {
        await page.screenshot({ path: `${screenshotDir}/authz07-tab3-desktop.png`, fullPage: true });
      }

      await syncPermSwitch.click();
      const confirm = page.locator('dialog[open]').last();
      await waitVisible(confirm.getByText(/không làm mất bảng phân công các đợt/));
      await confirm.getByLabel(/Lý do thực hiện/).fill('Tạm ngưng đồng bộ khẩn cấp để bảo trì');
      await confirm.getByRole('button', { name: 'Xác nhận tắt khẩn cấp', exact: true }).click();
      await waitVisible(page.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));
      assert.equal(await syncPermSwitch.getAttribute('aria-checked'), 'false');
      assert.match(await syncPermSwitch.textContent() ?? '', /Đang tắt/);

      // Switch to DRL tab and verify raw permissionCode & off status
      await drlModTab.click();
      await waitVisible(page.getByText('drl.record.adjust'));
      const adjustSwitch = page.getByRole('switch', { name: /drl\.record\.adjust/ });
      assert.equal(await adjustSwitch.getAttribute('aria-checked'), 'false');
      assert.match(await adjustSwitch.textContent() ?? '', /Đang tắt/);
    },
  );

  await runCase(
    'AUTHZ07-B10-extensibility-3rd-module-lazy-load-and-rowversion-guard',
    {
      extraSubsystem: 'EXT_DEMO',
      hooks: {
        onRequest: ({ method, pathname, fixtures }) => {
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`) {
            if (mutateExtConcurrentlyOnce) {
              mutateExtConcurrentlyOnce = false;
              const extTpl = fixtures.templates.get('cv_ctsv:EXT_DEMO');
              if (extTpl) {
                extTpl.permissions = extTpl.permissions.map((p) =>
                  p.permissionCode === 'ext.round.manage' ? { ...p, granted: false } : p,
                );
                extTpl.rev += 1;
              }
            }
          }
          if (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen`) {
            if (forceExt503Once) {
              forceExt503Once = false;
              return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE', authzAction: 'NONE' } };
            }
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login('/quan-tri/phan-quyen?tab=templates');
      await waitVisible(page.getByText('ctsv.roles.manage'));
      await waitVisible(page.getByText('drl.record.adjust'));

      // EXT_DEMO (3rd module) auto-discovered collapsed ("Mở để tải") with 0 initial GETs
      const extGroupBtn = page.locator('table').getByRole('button', { name: /EXT_DEMO/ });
      await waitVisible(extGroupBtn);
      assert.equal(await extGroupBtn.getAttribute('aria-expanded'), 'false');
      assert.equal(
        recordedRequests.filter((r) => r.method === 'GET' && r.pathname.includes('/phan-he/EXT_DEMO/')).length,
        0,
        '3rd populated module must NOT be fetched until expanded',
      );

      // Expand EXT_DEMO -> triggers lazy-load on demand
      const extResp = page.waitForResponse((res) => res.url().includes('/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen'));
      await extGroupBtn.click();
      await extResp;
      await waitVisible(page.getByText('ext.decision.manage'));

      // Batch #1: edit DRL + EXT_DEMO on same role cv_ctsv -> concurrent external mutation on EXT_DEMO aborts PUT #2 with 0 PUTs + pair-specific 412 detail
      await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
      await page.getByRole('checkbox', { name: /ext\.decision\.manage.*cv_ctsv/ }).check();
      await page.getByRole('button', { name: 'Lưu ma trận (2)', exact: true }).click();
      const saveModal = page.locator('dialog[open]').last();
      await saveModal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra chặn ghi đè đồng thời trên phân hệ mở rộng');
      await saveModal.getByRole('button', { name: /Xác nhận lưu \(2 cặp\)/ }).click();
      await waitVisible(saveModal.getByText(/Xung đột phiên bản dữ liệu \(412\)/));
      await waitVisible(saveModal.getByText(/Mẫu quyền Chuyên viên CTSV \(EXT_DEMO\) đã thay đổi từ phiên khác/));
      assert.equal(
        recordedRequests.filter((r) => r.method === 'PUT' && r.pathname.includes('/phan-he/EXT_DEMO/')).length,
        0,
        'Concurrent external edit on EXT_DEMO MUST abort with 0 PUTs sent',
      );
      await saveModal.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await waitVisible(page.getByText('ext.decision.manage'));

      // Batch #2: partial save (DRL succeeds -> bumps rowversion rv3; EXT_DEMO hits 503 -> Hủy -> reopen modal -> lifted bumpedRoleCodes succeeds with rv3!)
      await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
      await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).uncheck();
      await page.getByRole('checkbox', { name: /ext\.decision\.manage.*cv_ctsv/ }).check();
      await page.getByRole('button', { name: 'Lưu ma trận (2)', exact: true }).click();
      const saveModal2 = page.locator('dialog[open]').last();
      await saveModal2.getByLabel(/Lý do thực hiện/).fill('Kiểm tra lưu từng phần khi gặp lỗi mạng tạm thời');
      await saveModal2.getByRole('button', { name: /Xác nhận lưu \(2 cặp\)/ }).click();
      await waitVisible(saveModal2.getByText(/Đã lưu thành công 1 cặp trước đó/));
      await confirmDiscard(page, () => saveModal2.getByRole('button', { name: 'Hủy', exact: true }).click());

      await waitVisible(page.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }));
      await page.getByRole('button', { name: 'Lưu ma trận (1)', exact: true }).click();
      const saveModal3 = page.locator('dialog[open]').last();
      await saveModal3.getByLabel(/Lý do thực hiện/).fill('Lưu tiếp phân hệ EXT_DEMO sau khi mở lại modal');
      await saveModal3.getByRole('button', { name: /Xác nhận lưu \(1 cặp\)/ }).click();
      await waitVisible(page.getByText(/Đã lưu cập nhật ma trận quyền cho 1 cặp vai trò – phân hệ/));

      const extPuts = recordedRequests.filter(
        (r) => r.method === 'PUT' && r.pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/EXT_DEMO/quyen`,
      );
      assert.equal(extPuts.length, 2, 'Expected 1 transient 503 + 1 successful resumed PUT for EXT_DEMO');
      assert.match(extPuts[1].headers['if-match'] ?? '', /_rv3_/, 'Resumed PUT #2 MUST use fresh post-bump composite ETag (rv3)');

      // Tab 3 also auto-discovers EXT_DEMO tab with 0 FE edits
      await page.getByRole('tab', { name: /3\. Tắt \/ Bật khẩn cấp/ }).click();
      const tab3Panel = page.getByRole('tabpanel', { name: /Tắt \/ Bật khẩn cấp/ });
      const modTabs = tab3Panel.getByRole('group', { name: 'Chọn phân hệ mã quyền' });
      await modTabs.getByRole('button', { name: /EXT_DEMO/ }).click();
      await waitVisible(tab3Panel.getByText('ext.decision.manage'));
    },
  );

  await runCase('AUTHZ07-B13-stop-matrix-after-session-change', {}, async ({ page, recordedRequests, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates');
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Quản trị hệ thống/ }).click();
    await page.getByRole('checkbox', { name: /ctsv\.sync\.manage.*admin_ctsv/ }).uncheck();
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
    await page.getByRole('button', { name: 'Lưu ma trận (2)' }).click();
    const modal = page.locator('dialog[open]').last();
    await modal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra thay đổi phiên');
    let first = true;
    await page.route('**/vai-tro/*/phan-he/*/quyen', async (route) => {
      if (first && route.request().method() === 'PUT') {
        first = false;
        await page.evaluate(() => new BroadcastChannel('ctsv-auth-state').postMessage('login-changed'));
        await waitVisible(page.getByLabel('Tên đăng nhập', { exact: true }));
      }
      await route.fallback();
    });
    const refreshCount = () => recordedRequests.filter((r) => r.pathname.endsWith('/lam-moi-token')).length;
    const before = refreshCount();
    const done = page.waitForResponse((r) => r.request().method() === 'PUT' && r.ok());
    await modal.getByRole('button', { name: /Xác nhận lưu/ }).click();
    await (await done).finished();
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    assert.equal(refreshCount(), before, 'Old batch must not try to restore a different session');
    assert.equal(recordedRequests.filter((r) => r.method === 'PUT').length, 1);
  });

  await runCase('AUTHZ07-B14-preserve-draft-etag', {}, async ({ page, fixtures, login }) => {
    await login('/quan-tri/phan-quyen?tab=templates');
    await page.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
    await page.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ }).check();
    await page.getByRole('tab', { name: /Tắt \/ Bật khẩn cấp/ }).click();
    const template = fixtures.templates.get('cv_ctsv:DRL');
    template.permissions.find((p) => p.permissionCode === 'drl.round.manage').granted = false;
    template.permissions.find((p) => p.permissionCode === 'drl.signing.reconcile').permissionActive = false;
    template.rev++;
    await page.getByRole('switch', { name: /ctsv\.sync\.manage/ }).click();
    const modal = page.locator('dialog[open]').last();
    await modal.getByLabel(/Lý do thực hiện/).fill('Kiểm tra đồng bộ danh mục');
    const reload = page.waitForResponse((response) => {
      const url = new URL(response.url());
      return response.request().method() === 'GET' && url.pathname === BASE_ADMIN + '/vai-tro' &&
        url.searchParams.get('includeTemplates') === 'true';
    });
    await modal.getByRole('button', { name: 'Xác nhận tắt khẩn cấp' }).click();
    await waitVisible(page.getByText(/Đã tắt khẩn cấp mã quyền ctsv\.sync\.manage/));
    await page.getByRole('tab', { name: /Ma trận quyền/ }).click();
    await (await reload).finished();
    await waitVisible(page.locator('tr', { hasText: 'drl.signing.reconcile' }).getByText('Đang tắt khẩn cấp'));
    await page.getByRole('button', { name: /Lưu ma trận \(/ }).click();
    await modal.getByLabel(/Lý do thực hiện/).fill('Giữ lựa chọn khi quay lại');
    const response = page.waitForResponse((r) => r.request().method() === 'PUT');
    await modal.getByRole('button', { name: /Xác nhận lưu/ }).click();
    assert.equal((await response).status(), 412);
    assert.equal(template.permissions.find((p) => p.permissionCode === 'drl.round.manage').granted, false);
    await waitVisible(modal.getByText(/Xung đột phiên bản dữ liệu/));
  });
}

async function openForm(page, login) {
  await login('/quan-tri/phan-quyen?tab=grants&view=grants');
  await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
  const form = page.locator('dialog[open]');
  return {
    form,
    role: form.getByLabel('Vai trò', { exact: true }),
    module: form.getByLabel('Phân hệ áp dụng'),
    submit: form.getByRole('button', { name: 'Xác nhận cấp quyền' }),
  };
}

export async function checkGrantModules({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  await runCase('AUTHZ07-B22-change-grant-module', { extraSubsystem: 'SHCN' },
    async ({ page, login, recordedRequests, fixtures }) => {
      const { form, role, module, submit } = await openForm(page, login);
      await role.selectOption('admin_ctsv');
      await openPermissionOptions(form);
      await waitVisible(form.getByText('ctsv.roles.manage'));
      assert.equal(await module.inputValue(), 'CTSV');
      assert.equal(await module.isDisabled(), true);

      await role.selectOption('cv_ctsv');
      assert.equal(await module.inputValue(), '');
      assert.deepEqual(await module.locator('option').evaluateAll((opts) => opts.map((o) => o.value)), ['', 'DRL', 'SHCN']);
      const reconcile = form.getByRole('checkbox', { name: /drl\.signing\.reconcile/ });
      await module.selectOption('DRL');
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      await openPermissionOptions(form);
      await reconcile.uncheck();
      const changePerson = form.getByRole('button', { name: 'Đổi người' });
      await changePerson.click();
      assert.equal(await module.inputValue(), 'DRL');
      assert.equal(await role.inputValue(), 'cv_ctsv');
      assert.equal(await submit.isEnabled(), true, 'Cho phép gửi để xem lỗi khi chưa chọn người nhận');
      await submit.click();
      await waitVisible(form.getByText('Vui lòng chọn tài khoản CTSV đang hoạt động từ danh bạ.'));
      assert.equal(recordedRequests.some((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen'), false);
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      assert.equal(await reconcile.isChecked(), false);
      await form.getByLabel(/Lý do cấp quyền/).fill('Bổ sung quyền cho phân hệ thứ hai');

      // A slow response for the previous choice must not replace the current template.
      const release = Promise.withResolvers();
      await page.route('**/phan-he/SHCN/quyen', async (route) => {
        await release.promise;
        await route.fallback();
      }, { times: 1 });
      const started = page.waitForRequest('**/phan-he/SHCN/quyen');
      await module.selectOption('SHCN');
      await started;
      assert.equal(await submit.isDisabled(), true);
      assert.equal(await reconcile.count(), 0);
      await module.selectOption('DRL');
      await openPermissionOptions(form);
      await waitVisible(reconcile);
      release.resolve();
      assert.equal(await reconcile.isChecked(), true);
      await reconcile.uncheck();
      await module.selectOption('SHCN');
      await openPermissionOptions(form);
      await waitVisible(form.getByText('ext.round.manage'));
      assert.equal(await reconcile.count(), 0);
      assert.equal(await form.getByText(/Thời hạn chồng lấn/).count(), 0);
      assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Bổ sung quyền cho phân hệ thứ hai');
      await submit.click();
      await waitVisible(page.getByText(/Đã cấp quyền Chuyên viên CTSV.*SHCN/));
      const writes = recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen');
      assert.equal(writes.length, 1);
      assert.equal(writes[0].body.moduleCode, 'SHCN');
      assert.deepEqual(writes[0].body.deniedPermissionCodes, []);
      assert.deepEqual(fixtures.toGrantDetail(fixtures.grants[0]).effectiveBreakdown.effectivePermissions, ['ext.round.manage']);
    });

  let catalogState = 'failed';
  await runCase('AUTHZ07-B23-missing-catalog-and-empty-template', {
    hooks: {
      onRequest: ({ pathname }) => {
        if (pathname !== BASE_ADMIN + '/quyen') return null;
        if (catalogState === 'failed') return { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } };
        if (catalogState === 'empty') return { json: [] };
        return null;
      },
    },
  }, async ({ page, login, fixtures, recordedRequests }) => {
    const { form, role, module, submit } = await openForm(page, login);
    await role.selectOption('cv_ctsv');
    const retry = form.getByRole('button', { name: 'Tải lại phân hệ' });
    await waitVisible(retry);
    assert.equal(await module.isDisabled(), true);
    catalogState = 'empty';
    await retry.click();
    await waitVisible(form.getByText('Vai trò này chưa có phân hệ được cấu hình.'));
    assert.equal(await module.locator('option').count(), 1);
    assert.equal(await submit.isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.pathname.includes('/phan-he/')).length, 0);

    catalogState = 'ready';
    await retry.click();
    await module.selectOption('DRL');
    await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    await openPermissionOptions(form);
    await waitVisible(form.getByText('drl.signing.reconcile'));
    const template = fixtures.templates.get('cv_ctsv:DRL');
    for (const item of template.permissions) item.granted = false;
    await form.getByLabel(/Lý do cấp quyền/).fill('Kiểm tra mẫu vừa thay đổi');
    await form.getByLabel('Có hiệu lực ngay').uncheck();
    await form.getByLabel('Bắt đầu hiệu lực').fill('2030-01-01T08:00');
    await submit.click();
    await waitVisible(form.getByText(/Vai trò chưa có quyền nào trong mẫu/));
    assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Kiểm tra mẫu vừa thay đổi');
    await waitVisible(form.getByText(/Mẫu chưa bật quyền nào/));
    assert.equal(await submit.isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen').length, 1);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), 0);
  });

  await runCase('AUTHZ07-B24-immediate-retry-after-conflict-and-network-loss', {},
    async ({ page, login, fixtures }) => {
      fixtures.grants.find((g) => g.grantId === '101').effectiveTo = '2026-12-12T03:02:00Z';
      await page.clock.setFixedTime(new Date('2026-12-12T03:01:00Z'));
      const { form, role, module, submit } = await openForm(page, login);
      await role.selectOption('cv_ctsv');
      await module.selectOption('DRL');
      await form.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
      await form.getByLabel(/Lý do cấp quyền/).fill('Cấp ngay sau khi lượt cũ kết thúc');
      async function send() {
        const sent = page.waitForRequest((req) =>
          req.method() === 'POST' && new URL(req.url()).pathname === BASE_ADMIN + '/cap-quyen');
        await submit.click();
        const request = await sent;
        return { key: request.headers()['idempotency-key'], body: request.postDataJSON() };
      }
      const rejected = await send();
      await waitVisible(form.getByText(/Khoảng thời gian cấp quyền bị chồng lấn/));
      await page.clock.setFixedTime(new Date('2026-12-12T03:03:00Z'));
      await page.route('**/cap-quyen', (route) => route.abort('failed'), { times: 1 });
      const uncertain = await send();
      await waitVisible(form.getByText('Không thể tạo bản cấp quyền'));
      assert.equal(uncertain.body.effectiveFrom, '2026-12-12T03:03:00.000Z');
      assert.notEqual(uncertain.key, rejected.key);
      await page.clock.setFixedTime(new Date('2026-12-12T03:04:00Z'));
      assert.deepEqual(await send(), uncertain, 'Network loss must preserve the complete request and key');
      await waitVisible(page.getByText(/Đã cấp quyền Chuyên viên CTSV/));
    });

  let rolesUnavailable = true;
  await runCase('AUTHZ07-B25-retry-role-catalog-from-user', {
    hooks: {
      onRequest: ({ pathname }) => rolesUnavailable && pathname === BASE_ADMIN + '/vai-tro'
        ? { status: 503, json: { errorCode: 'SERVICE_UNAVAILABLE' } }
        : null,
    },
  }, async ({ page, login, recordedRequests }) => {
    await login('/quan-tri/phan-quyen');
    await page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await page.getByRole('button', { name: 'Cấp thêm vai trò' }).click();
    const form = page.locator('dialog[open]');
    const role = form.getByLabel('Vai trò', { exact: true });
    assert.equal(await role.isDisabled(), true);
    assert.equal(await form.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);
    await form.getByLabel(/Lý do cấp quyền/).fill('Bổ sung vai trò cho cán bộ');
    await waitVisible(form.getByRole('button', { name: 'Tải lại vai trò' }));
    rolesUnavailable = false;
    await form.getByRole('button', { name: 'Tải lại vai trò' }).click();
    await role.selectOption('cv_ctsv');
    await form.getByLabel('Phân hệ áp dụng').selectOption('DRL');
    await openPermissionOptions(form);
    await waitVisible(form.getByText('drl.signing.reconcile'));
    await waitVisible(form.getByText('Nguyễn Thị Chuyên Viên'));
    assert.equal(await form.getByLabel(/Lý do cấp quyền/).inputValue(), 'Bổ sung vai trò cho cán bộ');
    assert.equal(recordedRequests.filter((r) => r.method === 'POST' && r.pathname === BASE_ADMIN + '/cap-quyen').length, 0);
  });
}

export async function checkCatalogFilters({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1920, height: 1080 } });

  const page = await context.newPage();

  page.setDefaultTimeout(7000);

  const requests = [];

  const errors = [];

  page.on('pageerror', (err) => errors.push(err.message));

  const adminRequests = () => requests.filter((request) => request.pathname.startsWith(BASE_ADMIN));

  const path = '/quan-tri/phan-quyen';

  const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR;

  const query = () => new URL(page.url()).searchParams;

  const exact = { exact: true };

  const matrix = page.getByRole('tabpanel', { name: /Ma trận quyền/ });

  const switches = page.getByRole('tabpanel', { name: /khẩn cấp/ });

  const selectMatrix = page.getByRole('tab', { name: /Ma trận quyền/ });

  const selectSwitches = page.getByRole('tab', { name: /khẩn cấp/ });

  const matrixSearch = matrix.getByRole('searchbox', { name: 'Tìm tên quyền hoặc mã quyền' });

  const clear = (panel) => panel.getByRole('button', { name: 'Xóa bộ lọc', ...exact });

  const switchSearch = switches.getByRole('searchbox', { name: 'Tìm mã quyền hoặc tên chức năng' });

  const permissionStatus = switches.getByRole('group', { name: 'Lọc trạng thái công tắc mã quyền' });

  const rendered = () => page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));

  async function checkViewport(panel, width, height) {
    await page.setViewportSize({ width, height });
    await panel.getByText('drl.record.adjust', exact).waitFor();
    await rendered();
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    assert.equal(overflow, 0, `Tràn trang ở ${width} × ${height}`);
    if (width >= 960) {
      const controls = panel === matrix
        ? [matrixSearch, matrix.getByLabel('Lọc theo vai trò', exact), matrix.getByLabel('Lọc phân hệ', exact),
          matrix.getByRole('button', { name: 'Bộ lọc khác', ...exact })]
        : [switchSearch, permissionStatus, switches.getByRole('group', { name: 'Chọn phân hệ mã quyền' })
          .or(switches.getByRole('combobox', { name: 'Phân hệ mã quyền', ...exact }))];
      const centers = await Promise.all(controls.map((field) => field.evaluate((element) => {
        const box = element.getBoundingClientRect();
        return box.y + box.height / 2;
      })));
      assert.ok(Math.max(...centers) - Math.min(...centers) < 2, 'Các bộ lọc chính phải nằm cùng hàng');
    }
    if (screenshotDir) {
      await mkdir(screenshotDir, { recursive: true });
      await page.screenshot({ path: join(screenshotDir, `${panel === matrix ? 'templates' : 'switches'}-${width}x${height}.png`) });
    }
    const scan = await new AxeBuilder({ page })
      .include('[role="tabpanel"]:not([hidden])')
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
      .analyze();
    const failures = scan.violations.filter((item) => ['critical', 'serious'].includes(item.impact));
    assert.deepEqual(failures.map((rule) => [rule.id, rule.nodes.map((node) => node.target)]), [],
      `Lỗi nghiêm trọng trong tab ở ${width} × ${height}`);
    if (width <= 640) {
      const badTargets = await panel.evaluate((element) => {
        const fields = Array.from(element.querySelectorAll('input:not([type=checkbox]), select, textarea, button'));
        return fields.filter((field) => {
          const box = field.getBoundingClientRect();
          if (!box.width || !box.height) return false;
          if (field.matches('input,select,textarea') && parseFloat(getComputedStyle(field).fontSize) < 16) return true;
          return box.height < 44 || box.width < 44;
        }).map((field) => field.getAttribute('aria-label') ?? field.tagName);
      });
      assert.deepEqual(badTargets, [], 'Ô nhập và vùng chạm trên di động');
    }
  }

  const profile = await registerAdminStubRoutes({
    page, fixtures: createAdminFixtures(), isAdmin: true, recordedRequests: requests,
    hooks: {
      onRequest({ method, pathname }) {
        if ((method === 'PATCH' && pathname === `${BASE_ADMIN}/quyen/drl.record.adjust/trang-thai`) ||
          (method === 'PUT' && pathname === `${BASE_ADMIN}/vai-tro/cv_ctsv/phan-he/DRL/quyen`)) {
          return { status: 412, json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' } };
        }
        return null;
      },
    },
  });
  await loginToOverview(page, origin, profile);

  await page.goto(new URL(path + '?tab=templates&moduleCode=DRL&roleGroup=GAN_TRUC_TIEP&permissionType=READ&keyword=drl.round.read', origin).href);
  await matrix.getByText('drl.round.read', exact).waitFor();
  assert.equal(await matrixSearch.inputValue(), 'drl.round.read', 'Phải phục hồi từ khóa từ URL');
  assert.equal(await matrix.getByLabel('Lọc phân hệ', exact).inputValue(), 'DRL');
  const extraFilters = matrix.getByRole('button', { name: 'Bộ lọc khác', ...exact });
  await extraFilters.click();
  assert.equal(await matrix.getByLabel('Lọc nhóm vai trò', exact).inputValue(), 'GAN_TRUC_TIEP');
  assert.equal(await matrix.getByLabel('Lọc loại quyền', exact).inputValue(), 'READ');
  await matrix.getByLabel('Lọc loại quyền', exact).focus();
  await page.keyboard.press('Escape');
  assert.equal(await extraFilters.evaluate((field) => field === document.activeElement), true);
  assert.equal(await matrix.getByText('ctsv.roles.manage', exact).count(), 0);
  assert.equal(await matrix.getByRole('columnheader', { name: /Theo phân công/ }).count(), 0);
  assert.equal(await matrix.getByText('drl.round.manage', exact).count(), 0);
  assert.equal(await clear(matrix).count(), 1);
  const opened = adminRequests().length;
  await clear(matrix).click();
  await matrix.getByText('ctsv.roles.manage', exact).waitFor();
  assert.equal(query().get('keyword'), null);
  assert.equal(query().get('roleGroup'), null);
  assert.equal(query().get('moduleCode'), null);
  assert.equal(query().get('permissionType'), null);
  assert.ok(opened <= 2, `Mở trực tiếp ma trận cần ${opened} request`);
  console.log(`PASS URL ma trận và lọc kết hợp. Mở trực tiếp cần ${opened} lượt đọc (HTTP STUB)`);

  const roleChoice = matrix.getByRole('combobox', { name: 'Lọc theo vai trò', ...exact });
  const moduleChoice = matrix.getByLabel('Lọc phân hệ', exact);
  assert.equal(await matrix.getByRole('button', { name: /^Xem người được cấp vai trò/ }).count(), 0,
    'Tên của mọi vai trò phải là nhãn, không mở danh sách người được cấp');
  const roleLabels = matrix.locator('thead tr').nth(1).locator('th > div > span[title]');
  assert.equal(await roleLabels.count(), 8, 'Đủ nhãn của tám vai trò');
  assert.deepEqual(await roleLabels.evaluateAll((labels) => labels.map((label) =>
    Boolean(label.querySelector('button, a')))), Array(8).fill(false));
  const beforeLabelClick = page.url();
  const readsBeforeLabels = adminRequests().length;
  for (const label of await roleLabels.all()) await label.click();
  await rendered();
  assert.equal(page.url(), beforeLabelClick, 'Nhấn tên vai trò giữ nguyên tab và bộ lọc');
  assert.equal(adminRequests().length, readsBeforeLabels, 'Nhấn tên vai trò không gửi request');
  assert.ok(await matrix.getByRole('button', { name: /^Chỉnh sửa quyền vai trò/ }).count() > 0,
    'Vẫn có nút bút riêng để sửa mẫu quyền');
  await roleChoice.selectOption('admin_ctsv');
  assert.deepEqual(await moduleChoice.locator('option').evaluateAll((options) => options.map((option) => option.value)), ['ALL', 'CTSV']);
  assert.equal(await matrix.getByText('drl.round.read', exact).count(), 0);
  const readsBeforeFiltering = adminRequests().length;
  await clear(matrix).click();
  await moduleChoice.selectOption('DRL');
  assert.equal(await roleChoice.locator('option[value="admin_ctsv"]').count(), 0);
  await roleChoice.selectOption('cv_ctsv');
  await extraFilters.click();
  await matrix.getByLabel('Quyền trong mẫu', exact).selectOption('true');
  assert.equal(await matrix.getByText('drl.round.read', exact).count(), 0, 'Chỉ hiện quyền có trong mẫu vai trò');
  await matrix.getByText('drl.record.adjust', exact).waitFor();
  await matrix.getByLabel('Quyền trong mẫu', exact).selectOption('false');
  await matrix.getByText('drl.round.read', exact).waitFor();
  assert.equal(await matrix.getByText('drl.record.adjust', exact).count(), 0);
  await extraFilters.click();
  assert.equal(query().get('roleCode'), 'cv_ctsv');
  assert.equal(query().get('granted'), 'false');
  assert.equal(adminRequests().length, readsBeforeFiltering, 'Lọc vai trò và mẫu quyền đã tải không đọc thêm');
  const filteredUrl = page.url();
  await matrix.locator('span[title="Chuyên viên CTSV"]').click();
  await rendered();
  assert.equal(page.url(), filteredUrl, 'Tên vai trò không điều hướng khi đang lọc mẫu quyền');
  assert.equal(adminRequests().length, readsBeforeFiltering);
  await clear(matrix).click();
  assert.equal(query().has('granted') || query().has('roleCode'), false);
  console.log('PASS tên tám vai trò là nhãn tĩnh, giữ nút sửa và lọc chéo vai trò/phân hệ tại ma trận (HTTP STUB)');

  const initialReads = adminRequests().length;
  // A push after Back drops the forward entry, so the length can stay unchanged.
  const historyIndex = await page.evaluate(() => navigation.currentEntry.index);
  await matrixSearch.fill('drl.record.adjust');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'drl.record.adjust');
  assert.equal(await page.evaluate(() => navigation.currentEntry.index), historyIndex);
  await matrix.getByText('drl.record.adjust', exact).waitFor();
  await selectSwitches.click();
  await switches.getByRole('group', { name: 'Chọn phân hệ mã quyền' }).getByRole('button', { name: /Điểm rèn luyện/ }).click();
  await permissionStatus.getByRole('button', { name: 'Đang tắt', ...exact }).click();
  await switchSearch.fill('drl.record');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'drl.record');
  await switches.getByText('drl.record.adjust', exact).waitFor();
  assert.equal(query().get('moduleCode'), 'DRL');
  assert.equal(query().get('active'), 'false');
  assert.equal(await switches.getByRole('switch', { name: /Công tắc mã quyền/ }).count(), 1);
  assert.equal(await page.evaluate(() => navigation.currentEntry.index), historyIndex + 1);
  await switchSearch.fill('không có mã này');
  await switches.getByText('Không có mã quyền phù hợp', exact).waitFor();
  assert.equal(await clear(switches).count(), 1, 'Không lặp thao tác xóa khi rỗng');
  await switchSearch.fill('drl.record');
  await page.waitForURL((url) => url.searchParams.get('keyword') === 'drl.record');
  await page.goBack();
  await matrix.getByText('drl.record.adjust', exact).waitFor();
  assert.equal(await matrixSearch.inputValue(), 'drl.record.adjust');
  await page.goForward();
  await switches.getByText('drl.record.adjust', exact).waitFor();
  assert.equal(await switchSearch.inputValue(), 'drl.record');
  assert.equal(await permissionStatus.getByRole('button', { name: 'Đang tắt', ...exact }).getAttribute('aria-pressed'), 'true');
  await selectMatrix.click();
  await matrix.getByText('drl.record.adjust', exact).waitFor();
  assert.equal(await matrixSearch.inputValue(), 'drl.record.adjust');
  assert.equal(adminRequests().length, initialReads, 'Lọc và quay lại danh mục đã mở không được đọc lại');
  console.log('PASS chuyển tab, Back/Forward và lọc cục bộ không phát sinh GET (HTTP STUB)');

  for (const [width, height] of [[1920, 1080], [960, 540], [390, 844]]) {
    await checkViewport(matrix, width, height);
    await selectSwitches.click();
    await checkViewport(switches, width, height);
    await selectMatrix.click();
  }
  console.log('PASS vùng chạm, tràn trang và axe của hai tab ở ba viewport (HTTP STUB)');

  await page.setViewportSize({ width: 1920, height: 1080 });
  await clear(matrix).click();
  await matrix.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
  const cell = matrix.getByRole('checkbox', { name: /drl\.round\.read.*cv_ctsv/ });
  await cell.check();
  const guard = [];
  const dismissGuard = async (dialog) => {
    guard.push(dialog.type());
    await dialog.dismiss();
  };
  page.on('dialog', dismissGuard);
  await matrix.getByRole('button', { name: 'Hoàn tác', ...exact }).click();
  assert.equal(await cell.isChecked(), true, 'Hủy cảnh báo hoàn tác phải giữ nháp');
  await matrix.getByRole('button', { name: /Lưu ma trận \(1\)/ }).click();
  const dialog = page.getByRole('dialog', { name: /Xác nhận lưu ma trận/ });
  const reason = dialog.getByLabel(/Lý do thực hiện/);
  await dialog.getByRole('button', { name: /Xác nhận lưu/ }).click();
  await dialog.getByRole('alert').first().waitFor();
  assert.equal(await reason.evaluate((field) => field === document.activeElement), true);
  await reason.fill('Đang đối soát thay đổi');
  await Promise.all([page.waitForEvent('dialog'), page.keyboard.press('Escape')]);
  await rendered();
  assert.equal(await dialog.isVisible(), true, 'Giữ lý do nếu không đồng ý rời hộp thoại');
  assert.equal(await reason.inputValue(), 'Đang đối soát thay đổi');
  await reason.fill('');
  assert.equal(await reason.inputValue(), '');
  await rendered();
  await page.keyboard.press('Escape');
  await dialog.waitFor({ state: 'hidden' });
  const matrixSubmit = matrix.getByRole('button', { name: 'Lưu ma trận (1)', ...exact });
  assert.equal(await matrixSubmit.evaluate((button) => button === document.activeElement), true, 'Esc trả focus cho nút mở');
  assert.deepEqual(guard, ['confirm', 'confirm']);
  assert.equal(adminRequests().filter((r) => r.method !== 'GET').length, 0);
  console.log('PASS lưu nháp, xác nhận hủy và focus lỗi lý do (HTTP STUB)');

  await selectSwitches.click();
  const adjust = switches.getByRole('switch', { name: /drl\.record\.adjust/ });
  await adjust.click();
  const confirmation = page.getByRole('dialog', { name: /Bật lại quyền/ });
  const switchReason = confirmation.getByLabel(/Lý do thực hiện/);
  const submit = confirmation.getByRole('button', { name: 'Xác nhận bật lại', ...exact });
  await submit.click();
  await confirmation.getByRole('alert').first().waitFor();
  assert.equal(await switchReason.evaluate((field) => field === document.activeElement), true);
  const explanation = 'Kiểm tra trạng thái sau xung đột';
  await switchReason.fill(explanation);
  await switchReason.press('Control+Enter');
  await confirmation.getByText(/Xung đột phiên bản dữ liệu/).waitFor();
  assert.equal(await submit.isDisabled(), true);
  assert.equal(await switchReason.inputValue(), explanation);
  await switchReason.press('Control+Enter');
  await confirmation.getByRole('button', { name: 'Tải lại bản mới nhất', ...exact }).click();
  await confirmation.waitFor({ state: 'hidden' });
  await adjust.waitFor();
  await rendered();
  assert.equal(await switches.evaluate((panel) => panel.contains(document.activeElement)), true, 'Trả focus sau khi nạp lại công tắc');
  assert.equal(await adjust.getAttribute('aria-checked'), 'false');
  const writes = adminRequests().filter((r) => r.method !== 'GET');
  assert.equal(writes.length, 1);
  assert.equal(writes[0].headers['if-match'], '"perm-drl-adjust-v1"');
  assert.equal(writes[0].body.reason, explanation);
  await selectMatrix.click();
  await matrix.getByRole('button', { name: 'Lưu ma trận (1)', ...exact }).waitFor();
  assert.equal(await cell.isChecked(), true);
  console.log('PASS công tắc giữ lý do khi xung đột, chỉ ghi một lần và bảo toàn nháp ma trận (HTTP STUB)');

  await matrix.getByRole('button', { name: 'Lưu ma trận (1)', ...exact }).click();
  await reason.fill('Đối soát quyền bị thay đổi');
  await dialog.getByRole('button', { name: /Xác nhận lưu/ }).click();
  await dialog.getByText(/Xung đột phiên bản dữ liệu/).waitFor();
  assert.equal(await reason.inputValue(), 'Đối soát quyền bị thay đổi');
  const requestCountBeforeReload = adminRequests().length;
  const refreshes = ['/vai-tro', '/quyen'].map((suffix) => page.waitForResponse((res) =>
    new URL(res.url()).pathname === BASE_ADMIN + suffix && res.request().method() === 'GET',
  ));
  await dialog.getByRole('button', { name: 'Tải lại bản mới nhất', ...exact }).click();
  await Promise.all(refreshes);
  await rendered();
  assert.equal(await cell.isChecked(), false);
  assert.equal(await matrix.evaluate((panel) => panel.contains(document.activeElement)), true, 'Trả focus khi nút lưu không còn');
  assert.equal(adminRequests().length - requestCountBeforeReload, 2, 'Không tải lặp từng cặp khi đọc lại ma trận sau 412');
  assert.equal(adminRequests().filter((r) => r.method === 'PUT').length, 1);
  console.log('PASS tải lại ma trận sau 412 chỉ dùng hai lượt đọc và không gửi lại lệnh ghi (HTTP STUB)');

  await matrix.getByRole('button', { name: /Chỉnh sửa quyền vai trò Chuyên viên CTSV/ }).click();
  await cell.check();
  await matrixSubmit.waitFor();
  const dirtyUrl = page.url();
  const writesBeforeLeaving = adminRequests().filter((request) => request.method !== 'GET').length;
  const leavePrompts = [];
  page.off('dialog', dismissGuard);
  const decideLeave = async (prompt) => {
    leavePrompts.push({ type: prompt.type(), message: prompt.message() });
    if (leavePrompts.length === 1) await prompt.dismiss();
    else await prompt.accept();
  };
  page.on('dialog', decideLeave);
  const overview = page.getByRole('navigation', { name: 'Chức năng CTSV', ...exact })
    .getByRole('link', { name: 'Tổng quan', ...exact });
  try {
    await overview.click();
    await rendered();
    assert.equal(leavePrompts.length, 1, 'Rời ma trận có nháp sang Tổng quan phải hỏi trước');
    assert.equal(leavePrompts[0].type, 'confirm');
    assert.match(leavePrompts[0].message, /thay đổi chưa lưu/i);
    assert.equal(page.url(), dirtyUrl, 'Hủy rời trang phải giữ nguyên URL ma trận');
    assert.equal(await cell.isChecked(), true, 'Hủy rời trang phải giữ ô quyền đã sửa');
    assert.equal(await matrixSubmit.isVisible(), true, 'Nháp chưa lưu vẫn có thể tiếp tục chỉnh sửa');

    await overview.click();
    await page.getByRole('heading', { name: 'Tổng quan', level: 1, ...exact }).waitFor();
    assert.equal(leavePrompts.length, 2, 'Chỉ rời ma trận sau lần xác nhận đồng ý');
    assert.equal(leavePrompts[1].type, 'confirm');
    assert.match(leavePrompts[1].message, /thay đổi chưa lưu/i);
    assert.equal(page.url(), new URL('/', origin).href);
    assert.equal(await matrix.count(), 0, 'Đồng ý bỏ nháp phải rời trang ma trận');
    assert.equal(adminRequests().filter((request) => request.method !== 'GET').length, writesBeforeLeaving,
      'Hủy hoặc đồng ý rời trang không tự gửi lệnh lưu ma trận');
  } finally {
    page.off('dialog', decideLeave);
  }
  console.log('PASS rời ma trận sang Tổng quan: hủy giữ URL và nháp, đồng ý mới rời trang, không tự ghi (HTTP STUB)');
  assert.deepEqual(errors, []);
}

export async function checkCatalogCache({ browser, origin: suiteOrigin }) {
  const origin = new URL(suiteOrigin);

  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname));

  const page = await browser.newPage({ serviceWorkers: 'block' });
  await page.route('**/__authz_catalog_test__', (route) => route.fulfill({ contentType: 'text/html', body: '<!doctype html>' }));
  await page.goto(new URL('/__authz_catalog_test__', origin).href);
  const result = await page.evaluate(async () => {
    const api = await import('/src/features/foundation/authz/authzAdminApi.ts');
    const paths = [];
    const template = { roleCode: 'cv_ctsv', moduleCode: 'DRL', etag: '"template-1"', permissions: [] };
    const role = { roleCode: 'cv_ctsv', supportedModuleCodes: ['DRL'], templates: [template] };
    const client = {
      sessionGeneration: () => 1,
      async request(path) {
        paths.push(path);
        const body = path.includes('/phan-he/') ? template : [role];
        return new Response(JSON.stringify(body), { headers: { 'X-Authz-Revision': 'c5-u3' } });
      },
    };
    await api.listRoles(client);
    const cached = await api.getRoleTemplate(client, 'cv_ctsv', 'DRL');
    return { paths, cached };
  });
  assert.match(result.paths[0], /\/vai-tro\?includeTemplates=true$/);
  assert.equal(result.paths.length, 1, 'An empty but valid template should not trigger an extra GET');
  assert.equal(result.cached.etag, '"template-1"');
  const checks = await page.evaluate(async () => {
    const api = await import('/src/features/foundation/authz/authzAdminApi.ts');
    const { ApiError } = await import('/src/shared/auth/auth-client.mjs');
    const calls = [];
    let generation = 1;
    let revision = 'c5-u3';
    let nextError;
    let gate;
    const client = {
      sessionGeneration: () => generation,
      async request(path, options) {
        calls.push({ path, ...options });
        const headers = { 'X-Authz-Revision': revision };
        const body = { roleCode: 'cv_ctsv', moduleCode: 'DRL', etag: '"read-' + calls.length + '"', permissions: [] };
        if (nextError) {
          const error = nextError;
          nextError = null;
          throw error;
        }
        if (gate) await gate.promise;
        if (path.includes('includeTemplates')) {
          const invalid = { ...body, etag: 'W/"weak"' };
          return new Response(JSON.stringify([{ roleCode: 'cv_ctsv', supportedModuleCodes: ['DRL'], templates: [invalid] }]), { headers });
        }
        return new Response(JSON.stringify(body), { headers });
      },
    };
    const get = (force = false, signal) => api.getRoleTemplate(client, 'cv_ctsv', 'DRL', signal, force);
    const pass = [];
    const check = (ok, title) => {
      if (!ok) throw new Error(title + ' at call ' + calls.length);
      pass.push(title);
    };
    await api.listRoles(client);
    const fallback = await get();
    check(fallback.etag === '"read-2"' && (await get()).etag === fallback.etag && calls.length === 2, 'weak aggregate ETag falls back once');
    const fresh = await get(true);
    check(fresh.etag !== fallback.etag && (await get()).etag === fresh.etag && calls.length === 3, 'manual read replaces the cached ETag');
    generation++;
    check((await get()).etag !== fresh.etag, 'account change cannot reuse a previous session');
    revision = 'c6-u3';
    await api.listAuditLogs(client, { action: 'UPDATE', keyword: 'Cán bộ' });
    const audit = new URL(calls.at(-1).path, location.origin).searchParams;
    check(audit.get('action') === 'UPDATE' && audit.get('keyword') === 'Cán bộ', 'audit query is encoded once');
    check((await get()).etag === '"read-6"', 'a read with a changed revision invalidates the catalog');
    await api.listIdentities(client, { grantRoleCode: 'cv_ctsv', grantModuleCode: 'DRL', hasActiveGrant: false });
    const people = new URL(calls.at(-1).path, location.origin).searchParams;
    check(people.get('hasActiveGrant') === 'false' && people.get('grantRoleCode') === 'cv_ctsv' &&
      people.get('grantModuleCode') === 'DRL' && !people.has('roleCode'), 'grant filters stay separate from eligibility');
    const write = () => api.updateRoleTemplate(client, 'cv_ctsv', 'DRL', '"old"', ['ctsv.users.manage'], ' Thử cập nhật ');
    await write();
    const put = calls.at(-1);
    check(put.method === 'PUT' && put.headers['If-Match'] === '"old"' && JSON.parse(put.body).reason === 'Thử cập nhật', 'PUT preserves CAS and body');
    check((await get()).etag === '"read-9"', 'successful mutation requires a server read');
    for (const status of [412, 401]) {
      nextError = new ApiError(status, 'CONFLICT');
      const count = calls.length;
      const error = await write().catch((e) => e);
      check(error.status === status && calls.length === count + 1, 'no write retry on ' + status);
      await get();
      check(calls.length === count + 2, 'failed mutation invalidates stale templates on ' + status);
    }
    const abort = new AbortController();
    abort.abort();
    const aborted = await get(false, abort.signal).catch((error) => error);
    check(aborted.name === 'AbortError', 'an aborted consumer never receives a cached row');
    gate = Promise.withResolvers();
    const delayed = get(true);
    api.invalidateCatalog(client);
    gate.resolve();
    gate = null;
    const late = await delayed;
    check((await get()).etag !== late.etag, 'a late response cannot repopulate a cleared cache');
    api.invalidateCatalog(client);
    const hold = Promise.withResolvers();
    gate = hold;
    const older = get(true);
    gate = null;
    revision = 'c7-u3';
    const latest = await get(true);
    hold.resolve();
    await older;
    check((await get()).etag === latest.etag, 'a superseded read cannot evict the newest ETag');
    return pass;
  });
  assert.equal(checks.length, 15);
  console.log('PASS authz-catalog-cache (STUB)');
}

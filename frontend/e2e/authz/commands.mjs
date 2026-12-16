import assert from "node:assert/strict";
import { toLocalDateTimeInput } from "../../src/features/foundation/authz/authzAdminModel.ts";
import { BASE_ADMIN } from "../authz-admin-stub.mjs";
import { createAdminCaseRunner, waitVisible, confirmDiscard, openPermissionOptions, grantsView, screenshotDir } from '../admin-browser.mjs';

export async function checkGrantCommands({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  let forceDeny412Once = true;

  await runCase('AUTHZ07-B02-tab1-create-dual-roles-deny-reused-overlap', {}, async ({ page, fixtures, recordedRequests, login }) => {
    const now = new Date('2026-12-12T03:00:00Z');
    await page.clock.setFixedTime(now);
    const scheduled = fixtures.grants.find((g) => g.grantId === '102');
    scheduled.effectiveFrom = new Date(now.getTime() + 30 * 86_400_000).toISOString();
    scheduled.effectiveTo = new Date(now.getTime() + 60 * 86_400_000).toISOString();
    await login(grantsView);
    await waitVisible(page.getByRole('heading', { name: 'Phân quyền CTSV', exact: true }));
    assert.equal(
      await page.locator('main#ctsv-main').getAttribute('data-content-skin'),
      'editorial',
      'AuthzAdminPage must render under isolated editorial skin',
    );
    await waitVisible(page.getByText('Nguyễn Thị Chuyên Viên').first());

    // Verify bottom PaginationBar page-size selector sends size=50 cleanly
    const size50Resp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('size=50'),
    );
    await page.getByLabel('Số dòng mỗi trang', { exact: true }).selectOption('50');
    await size50Resp;
    const size20Resp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('size=20'),
    );
    await page.getByLabel('Số dòng mỗi trang', { exact: true }).selectOption('20');
    await size20Resp;

    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-tab1-desktop.png`, fullPage: false });
    }

    // A single status change must issue exactly one request, with no count probes.
    const status = page.getByRole('combobox', { name: 'Trạng thái lượt cấp', exact: true });
    assert.equal(await status.inputValue(), 'ACTIVE');
    const listReads = () => recordedRequests.filter((r) => r.method === 'GET' && r.pathname === BASE_ADMIN + '/cap-quyen');
    const beforeChange = listReads().length;
    const scheduledResp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && res.url().includes('status=SCHEDULED'),
    );
    await status.selectOption('SCHEDULED');
    await scheduledResp;
    assert.equal(await status.inputValue(), 'SCHEDULED');
    assert.equal(listReads().length, beforeChange + 1);

    // Combined filter returning 0 rows (CTSV + SCHEDULED) MUST preserve selected moduleCode in <select>
    await page.getByRole('button', { name: 'Lọc chi tiết', exact: true }).click();
    const moduleFilterSelect = page.getByLabel('Phân hệ', { exact: true });
    const emptyCombinedResp = page.waitForResponse(
      (res) =>
        new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` &&
        res.url().includes('moduleCode=CTSV') &&
        res.url().includes('status=SCHEDULED'),
    );
    await moduleFilterSelect.selectOption('CTSV');
    await emptyCombinedResp;
    await waitVisible(page.getByText('Chưa có bản cấp quyền phù hợp'));
    assert.equal(await moduleFilterSelect.inputValue(), 'CTSV', 'Selected moduleCode must stay selected on 0-row result');
    await moduleFilterSelect.selectOption('');

    const allResp = page.waitForResponse(
      (res) => new URL(res.url()).pathname === `${BASE_ADMIN}/cap-quyen` && !res.url().includes('status='),
    );
    await status.selectOption('all');
    await allResp;
    const sizeOneProbes = recordedRequests.filter(
      (r) => r.pathname === `${BASE_ADMIN}/cap-quyen` && r.search.includes('size=1'),
    );
    assert.equal(sizeOneProbes.length, 0, 'Tab 1 must NOT send extra size=1 count probes');

    // Verify Tab 1 module filter shows ONLY real active V66 modules (CTSV + DRL), 0 empty out-of-scope modules
    const filterModuleValues = await moduleFilterSelect
      .locator('option')
      .evaluateAll((opts) => opts.map((o) => o.value));
    assert.deepEqual(filterModuleValues, ['', 'CTSV', 'DRL'], 'Tab 1 filter must only list populated catalog modules');

    // Verify 4-tab bar has zero vertical scrollbar overflow
    const tabOverflowY = await page
      .getByRole('tablist', { name: 'Bốn chức năng quản trị phân quyền 3 cấp' })
      .evaluate((el) => el.scrollHeight - el.clientHeight);
    assert.ok(tabOverflowY <= 0, `Tab bar must not show vertical scrollbar (delta=${tabOverflowY}px)`);

    // Create a second direct role (pho_truong_phong / DRL) for user #10 (who already has cv_ctsv / DRL)
    await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    const dialog = page.locator('dialog[open]');
    await waitVisible(dialog);
    // The role comes first; the active-only picker still excludes disabled user #12.
    assert.equal(await dialog.getByLabel('Vai trò', { exact: true }).inputValue(), '');
    const createModSelect = dialog.getByLabel('Phân hệ áp dụng');
    assert.equal(await createModSelect.isDisabled(), true);
    assert.equal(await createModSelect.locator('option:checked').innerText(), 'Chọn vai trò trước');
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('admin_ctsv');
    await waitVisible(dialog.getByRole('button', { name: /Trần Văn Chưa Có Hồ Sơ CB/ }));
    assert.equal(await dialog.getByRole('button', { name: /Tài Khoản Đang Khóa/ }).count(), 0, 'Inactive user must be excluded from grant creation');
    await dialog.getByRole('button', { name: /Trần Văn Chưa Có Hồ Sơ CB/ }).click();
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    await waitVisible(dialog.getByText(/Tài khoản chưa gắn hồ sơ cán bộ/));
    assert.equal(await createModSelect.isEnabled(), true);
    assert.equal(await createModSelect.inputValue(), '');
    assert.equal(await dialog.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);
    assert.equal(recordedRequests.filter((r) => r.pathname.includes('/vai-tro/cv_ctsv/phan-he/')).length, 0);
    assert.deepEqual(
      await createModSelect.locator('option').evaluateAll((opts) => opts.map((o) => o.value)),
      ['', 'DRL'],
      'CreateGrantModal must only list populated subsystem modules for cv_ctsv',
    );
    await createModSelect.selectOption('DRL');
    await dialog.getByRole('button', { name: 'Đổi người', exact: true }).click();
    await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    assert.equal(await createModSelect.inputValue(), 'DRL');
    await openPermissionOptions(dialog);
    await waitVisible(dialog.getByText('Đối soát ký số'));
    await waitVisible(dialog.getByText(/Đã chọn 3\/3 · 1 đang tắt toàn hệ thống/));
    await dialog.locator('summary').filter({ hasText: 'Đối chiếu thời hạn' }).click();
    await waitVisible(dialog.getByText(/Thời hạn chồng lấn/));
    await waitVisible(dialog.getByText('drl.signing.reconcile'));
    if (screenshotDir) {
      await page.screenshot({ path: `${screenshotDir}/authz07-create-grant-modal.png`, fullPage: false });
    }
    const immediate = dialog.getByLabel('Có hiệu lực ngay');
    const start = dialog.getByLabel('Bắt đầu hiệu lực');
    await immediate.uncheck();
    await start.fill('2030-05-01T14:30');
    await immediate.check();
    assert.equal(await start.inputValue(), '');
    await immediate.uncheck();
    assert.equal(await start.inputValue(), '2030-05-01T14:30');
    await immediate.check();
    // Uncheck drl.signing.reconcile (atomic DENY) and attempt overlap on existing cv_ctsv/DRL
    await dialog.getByRole('checkbox', { name: /drl\.signing\.reconcile/ }).uncheck();
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Kiểm thử chồng khoảng và bỏ tích');
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(dialog.getByText(/Không thể tạo bản cấp quyền/));
    const conflict = dialog.getByText(/Khoảng thời gian cấp quyền bị chồng lấn/);
    await waitVisible(conflict);
    assert.ok(await conflict.evaluate((el) => {
      const rect = el.getBoundingClientRect();
      return el.contains(document.elementFromPoint(rect.left + 5, rect.top + 5));
    }), 'Conflict should be in view despite scrolling to the bottom');
    // Form state must be preserved on 409
    assert.equal(await dialog.getByLabel(/Lý do cấp quyền/).inputValue(), 'Kiểm thử chồng khoảng và bỏ tích');

    // DRL has no vice rector template. Changing roles always resets the subsystem.
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('pho_hieu_truong');
    assert.equal(await createModSelect.inputValue(), '');
    await createModSelect.selectOption('DRL');
    await waitVisible(dialog.getByText(/Vai trò này chưa có mẫu trong phân hệ đã chọn/));
    assert.equal(await dialog.getByRole('button', { name: 'Xác nhận cấp quyền' }).isDisabled(), true);

    // A second role is allowed up to the start of the already scheduled grant.
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('pho_truong_phong');
    assert.equal(await createModSelect.inputValue(), '');
    await createModSelect.selectOption('DRL');
    await dialog.getByLabel('Không giới hạn thời gian').uncheck();
    await dialog.getByLabel('Kết thúc hiệu lực').fill(toLocalDateTimeInput(scheduled.effectiveFrom));
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(page.getByText(/Đã cấp quyền Phó Trưởng phòng/));

    const postReqs = recordedRequests.filter((r) => r.method === 'POST' && r.pathname === `${BASE_ADMIN}/cap-quyen`);
    assert.equal(postReqs.length, 2);
    assert.deepEqual(postReqs[0].body.deniedPermissionCodes, ['drl.signing.reconcile']);
    assert.deepEqual(postReqs[1].body.deniedPermissionCodes, []);
    assert.equal(postReqs[1].body.moduleCode, 'DRL');

    // Re-create exact 2-bound match against grant #101 (timezone-portable!) -> reused: true banner
    await page.getByRole('button', { name: 'Cấp quyền mới', exact: true }).click();
    await waitVisible(dialog);
    await dialog.getByLabel('Vai trò', { exact: true }).selectOption('cv_ctsv');
    await createModSelect.selectOption('DRL');
    await dialog.getByRole('button', { name: /Nguyễn Thị Chuyên Viên/ }).click();
    assert.equal(await dialog.getByLabel('Phân hệ áp dụng').inputValue(), 'DRL');
    await dialog.getByLabel('Có hiệu lực ngay').uncheck();
    await dialog.getByLabel('Bắt đầu hiệu lực').fill(toLocalDateTimeInput('2026-10-01T00:00:00Z'));
    await dialog.getByLabel('Không giới hạn thời gian').uncheck();
    await dialog.getByLabel('Kết thúc hiệu lực').fill(toLocalDateTimeInput('2027-06-30T00:00:00Z'));
    await dialog.getByLabel(/Lý do cấp quyền/).fill('Cấp lại trùng nguyên 2 mốc thời gian');
    await dialog.getByRole('button', { name: 'Xác nhận cấp quyền', exact: true }).click();
    await waitVisible(page.getByText(/Đã dùng lại bản cấp quyền hiện có #101/));
  });

  await runCase(
    'AUTHZ07-B03-tab1-detail-3-statuses-deny-etag-conflict',
    {
      hooks: {
        onRequest: ({ method, pathname }) => {
          if (forceDeny412Once && method === 'PUT' && pathname === `${BASE_ADMIN}/cap-quyen/101/ngoai-le-chan`) {
            forceDeny412Once = false;
            return { status: 412, json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' } };
          }
          return null;
        },
      },
    },
    async ({ page, recordedRequests, login }) => {
      await login(grantsView);
      const inspector = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
      // On-Demand Inspector MUST be closed by default (0 GET /cap-quyen/{id} before click)
      assert.equal(await inspector.count(), 0);
      assert.equal(
        recordedRequests.filter((r) => r.method === 'GET' && r.pathname.startsWith(`${BASE_ADMIN}/cap-quyen/`)).length,
        0,
        'Must not lazy-load grant detail before clicking a row',
      );

      // 1) ACTIVE grant #101 -> click row opens On-Demand Inspector -> open Detail modal
      const row101 = page.locator('tbody tr', { hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
      await row101.click();
      await waitVisible(inspector);
      await waitVisible(inspector.getByText('Đối soát ký số'));
      await inspector.getByRole('button', { name: 'Gia hạn', exact: true }).click();
      const detailDialog = page.locator('dialog[open]').first();
      await waitVisible(detailDialog);
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').count(), 0, 'ACTIVE effectiveFrom must remain read-only');
      assert.equal(await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh' }).count(), 0);

      // Toggle clearEffectiveTo -> PATCH keeps DENY
      await detailDialog.getByLabel(/Không giới hạn thời gian/).check();
      assert.equal(await detailDialog.getByLabel('Kết thúc hiệu lực').isDisabled(), true);
      await detailDialog.getByLabel(/Lý do thực hiện/).fill('Gia hạn vô thời hạn giữ DENY');
      await detailDialog.getByRole('button', { name: 'Lưu thời hạn', exact: true }).click();
      assert.equal(await page.locator('dialog[open]').count(), 1);
      await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));

      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Điều chỉnh quyền' }).click();
      await waitVisible(detailDialog.getByText('drl.legacy.old'));
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').count(), 0);
      // Re-tick drl.signing.reconcile -> 412 first -> click Tải lại bản mới nhất -> re-submit succeeds (preserving drl.legacy.old!)
      const reconcile = detailDialog.getByRole('checkbox', { name: /drl\.signing\.reconcile/ });
      await reconcile.check();
      await detailDialog.getByLabel(/Lý do thực hiện/).fill('Khôi phục quyền đối soát ký số');
      await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh', exact: true }).click();
      const freshGrant = page.waitForResponse(r => r.request().method() === 'GET' && r.url().endsWith('/cap-quyen/101'));
      await detailDialog.getByRole('button', { name: 'Tải lại bản mới nhất', exact: true }).click();
      await (await freshGrant).finished();
      await waitVisible(reconcile);
      assert.equal(await reconcile.isChecked(), true, 'Keep the requested exception change after the reload');
      assert.equal(await detailDialog.getByLabel(/Lý do thực hiện/).inputValue(), 'Khôi phục quyền đối soát ký số');
      await detailDialog.getByRole('button', { name: 'Lưu điều chỉnh', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Đã lưu thay đổi bản cấp quyền thành công/));
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // Verify PUT /ngoai-le-chan preserved inactiveDeniedPermissions (drl.legacy.old) AND parent table synced
      const denyPuts = recordedRequests.filter((r) => r.method === 'PUT' && r.pathname === `${BASE_ADMIN}/cap-quyen/101/ngoai-le-chan`);
      assert.deepEqual(denyPuts[denyPuts.length - 1].body.deniedPermissionCodes, ['drl.legacy.old']);
      await waitVisible(row101.getByText('Không thời hạn', { exact: true }));
      await waitVisible(row101.getByText('−1 quyền'));

      // 2) SCHEDULED grant #102 -> verify SCHEDULED Inspector actions -> cancel schedule -> parent row updates
      await page.getByRole('combobox', { name: 'Trạng thái lượt cấp', exact: true }).selectOption('all');
      const row102 = page.locator('tbody tr', { hasText: 'Phó Trưởng phòng CTSV' });
      await row102.click();
      await waitVisible(inspector.getByText('Phó Trưởng phòng CTSV'));
      await waitVisible(inspector.getByRole('button', { name: 'Hủy lịch cấp', exact: true }));
      await inspector.getByRole('button', { name: 'Đổi lịch cấp', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Chưa tới thời gian hiệu lực/));
      assert.equal(await detailDialog.getByLabel('Bắt đầu hiệu lực').isDisabled(), false, 'SCHEDULED effectiveFrom must be editable');
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Hủy lịch cấp', exact: true }).click();
      assert.equal(await page.locator('dialog[open]').count(), 1);
      const confirmDialog = page.locator('dialog[open]').last();
      await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Hủy lịch cấp không còn nhu cầu');
      await confirmDialog.getByRole('button', { name: 'Hủy lịch cấp', exact: true }).click();
      await waitVisible(row102.getByText('Đã kết thúc'));
      await inspector.getByRole('button', { name: 'Xem chi tiết', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Lượt cấp đã kết thúc · Chỉ đọc toàn phần/));
      // Pressing Escape while both <dialog> and SideInspector are open must close ONLY <dialog> and keep SideInspector open
      await page.keyboard.press('Escape');
      assert.equal(await page.locator('dialog[open]').count(), 0, '1st Escape must close GrantDetailModal');
      assert.equal(await inspector.count(), 1, '1st Escape must keep SideInspector open');
      await waitVisible(row102.getByText('Đã kết thúc'));

      // 3) ENDED grant #103 (historical DRL grant) -> single read-only action in Inspector
      const row103 = page.locator('tbody tr', { hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đã kết thúc' });
      await row103.click();
      assert.equal(await inspector.getByRole('button', { name: 'Chi tiết bản cấp', exact: true }).count(), 0);
      await inspector.getByRole('button', { name: 'Xem chi tiết', exact: true }).click();
      await waitVisible(detailDialog.getByText(/Lượt cấp đã kết thúc không thể mở lại/));
      assert.equal(await detailDialog.getByRole('button', { name: 'Thu hồi quyền' }).count(), 0);
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();

      // 4) admin_ctsv grant #100 -> ctsv.roles.manage locked & self-lockout 409 explained cleanly
      const row100 = page.locator('tbody tr', { hasText: 'Quản trị CTSV Gốc' });
      await row100.click();
      await waitVisible(inspector.getByText('Quản trị CTSV Gốc'));
      await inspector.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }).click();
      assert.equal(await detailDialog.getByRole('checkbox', { name: /ctsv\.roles\.manage/ }).isDisabled(), true);
      await detailDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await inspector.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await confirmDialog.getByLabel(/Lý do thực hiện/).fill('Thử tự thu hồi quyền quản trị');
      await confirmDialog.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await waitVisible(confirmDialog.getByText(/Không thể tự thu hồi hoặc tự khóa quyền quản trị của chính bạn/));
      await confirmDiscard(page, () => confirmDialog.getByRole('button', { name: 'Hủy', exact: true }).click());
      // 5) Account inspector from a grant
      await row101.click();
      await inspector.getByRole('button', { name: 'Quyền của người này' }).click();
      const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      await person.getByText('Quyền hiệu lực theo phân hệ', { exact: true }).click();
      await waitVisible(person.getByText('Quản lý đợt', { exact: true }));
      await page.keyboard.press('Escape');
    },
  );

  await runCase('AUTHZ07-B16-refresh-grants-after-edit', {}, async ({ page, fixtures, login }) => {
    await login(grantsView);
    const uuid = fixtures.identities.find((u) => u.userId === '10').accountIds[0];
    for (const name of ['Chuyên Viên Đã Đổi Tên', 'Chuyên Viên Mới']) {
      await page.goto(origin + '/quan-tri/nguoi-dung?tab=system&accountId=' + uuid);
      const editIdentity = page.locator('aside[aria-label="Chi tiết tài khoản"]')
        .getByRole('button', { name: 'Sửa danh tính', exact: true });
      await waitVisible(editIdentity);
      await editIdentity.click();
      const edit = page.locator('dialog[open]').last();
      await edit.getByLabel('Họ và tên').fill(name);
      await edit.getByLabel(/Lý do cập nhật/).fill('Cập nhật danh tính chuyên viên');
      await edit.getByRole('button', { name: 'Lưu thay đổi' }).click();
      await waitVisible(page.getByText('Đã cập nhật danh tính CTSV.'));
      await page.goto(origin + grantsView);
      await waitVisible(page.getByRole('button', { name, exact: true }).first());
      await page.getByRole('button', { name: 'Chuyên viên CTSV', exact: true }).first().click();
      await waitVisible(page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]').getByText(name).first());
      await page.getByRole('button', { name: 'Lọc chi tiết', exact: true }).click();
      await page.getByRole('button', { name: 'Xem danh bạ', exact: true }).click();
      await page.getByRole('list', { name: 'Kết quả danh bạ người dùng' }).getByText(name).click();
      await waitVisible(page.getByRole('group', { name: 'Bộ lọc đang áp dụng' }).getByText(name, { exact: false }));
    }
  });
}

export async function checkInspectors({ browser, origin, t }) {
  const runCase = createAdminCaseRunner(browser, origin, t);
  await runCase('person-role-first-and-empty-grant', { viewport: { width: 960, height: 540 } }, async ({ page, login, fixtures, recordedRequests }) => {
    const active = fixtures.grants.find(({ grantId }) => grantId === '101');
    fixtures.grants.push(
      { ...active, grantId: '201', roleCode: 'pho_truong_phong', roleName: 'Phó Trưởng phòng CTSV', effectiveTo: null },
      { ...active, grantId: '202', moduleCode: 'HOC_BONG' },
    );
    await login('/quan-tri/phan-quyen');
    const opener = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' })
      .getByRole('button', { name: 'Xem quyền', exact: true });
    await opener.press('Enter');
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const activeTab = person.getByRole('tabpanel');
    const group = activeTab.getByRole('region', { name: 'Chuyên viên CTSV', exact: true });
    const specialist = group.getByRole('button', { name: /Điểm rèn luyện.*Xem quyền/ });
    await waitVisible(specialist);
    await waitVisible(group.getByRole('button', { name: /Học bổng.*Xem quyền/ }));
    const deputy = activeTab.getByRole('region', { name: 'Phó Trưởng phòng CTSV', exact: true });
    await waitVisible(deputy.getByRole('button', { name: /Điểm rèn luyện.*Không thời hạn.*Xem quyền/ }));
    assert.equal(await group.count(), 1, 'Một vai trò chứa các phân hệ của chính vai trò đó');
    assert.equal(recordedRequests.filter(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname)).length, 0);
    await specialist.press('Enter');
    const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    await waitVisible(detail.getByRole('button', { name: 'Điều chỉnh quyền', exact: true }));
    assert.deepEqual(recordedRequests.filter(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname))
      .map(({ pathname }) => pathname), [`${BASE_ADMIN}/cap-quyen/101`]);
    assert.equal(recordedRequests.filter(({ pathname }) => pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1,
      'Khi mở từ người dùng, lượt cấp dùng lại thông tin tài khoản đã tải');
    await detail.getByRole('button', { name: 'Về quyền của người dùng', exact: true }).click();
    await specialist.and(page.locator(':focus')).waitFor();
    const summary = activeTab.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    const permission = activeTab.getByText('Quản lý đợt', { exact: true });
    assert.equal(await permission.isVisible(), false);
    await summary.click();
    await waitVisible(permission);
    assert.equal(await permission.count(), 1);
    await page.keyboard.press('Escape');
    await opener.and(page.locator(':focus')).waitFor();
  });

  await runCase('person-lazy-tabs-with-independent-failure', {}, async ({ page, login, fixtures }) => {
    const scheduledGrant = fixtures.grants.find(({ grantId }) => grantId === '102');
    fixtures.grants.push({ ...scheduledGrant, grantId: '203', grantStatus: 'ENDED', effectiveTo: scheduledGrant.effectiveFrom });
    const isGrantRead = (url, status) => url.pathname === `${BASE_ADMIN}/cap-quyen` &&
      url.searchParams.get('status') === status && url.searchParams.get('userId') === '10';
    const releaseActive = Promise.withResolvers();
    const release = Promise.withResolvers();
    let scheduledReads = 0;
    let endedReads = 0;
    page.on('request', (request) => {
      if (isGrantRead(new URL(request.url()), 'ENDED')) endedReads++;
    });
    await page.route((url) => isGrantRead(url, 'ACTIVE'), async (route) => {
      await releaseActive.promise;
      await route.fallback();
    });
    await page.route((url) => isGrantRead(url, 'SCHEDULED'), async (route) => {
      scheduledReads++;
      await release.promise;
      await route.fallback();
    });
    await page.route((url) => isGrantRead(url, 'ENDED'), (route) =>
      route.fulfill({ status: 503, json: { errorCode: 'DEPENDENCY_UNAVAILABLE' } }), { times: 1 });
    try {
      const started = page.waitForRequest((request) => isGrantRead(new URL(request.url()), 'ACTIVE'));
      await login('/quan-tri/phan-quyen?userId=10');
      await started;
      releaseActive.resolve();
      const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
      const tab = person.getByRole('tabpanel');
      await waitVisible(tab.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }));
      assert.equal(await tab.getByRole('alert').count(), 0);
      assert.equal(scheduledReads, 0, 'Chưa yêu cầu trang Sắp tới');
      assert.equal(endedReads, 0, 'Chưa yêu cầu trang Đã kết thúc');
      const scheduledTab = person.getByRole('tab', { name: /^Sắp tới.*1/ });
      await scheduledTab.click();
      await waitVisible(tab.getByRole('status', { name: 'Đang tải dữ liệu' }));
      await scheduledTab.click();
      release.resolve();
      await waitVisible(tab.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ }));
      assert.equal(scheduledReads, 1, 'Chuyển tab trong lúc tải không gửi lại GET');
      assert.equal(await tab.getByText('Quyền hiệu lực theo phân hệ', { exact: true }).count(), 0);
      assert.equal(endedReads, 0);
      await person.getByRole('tab', { name: /^Đã kết thúc.*2/ }).click();
      await waitVisible(tab.getByRole('alert'));
      assert.equal(endedReads, 1);
      await scheduledTab.click();
      await waitVisible(tab.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ }));
      assert.equal(await tab.getByRole('alert').count(), 0, 'Lỗi của trang Đã kết thúc không lộ sang Sắp tới');
      assert.equal(scheduledReads, 1);
      await person.getByRole('tab', { name: /^Đã kết thúc.*2/ }).click();
      await tab.getByRole('button', { name: 'Thử lại', exact: true }).click();
      const cancelledRow = tab.getByRole('button', { name: /Dự kiến bắt đầu.*Đã hủy lịch/ });
      const endedRow = tab.getByRole('button', { name: /Đã kết thúc/ });
      await waitVisible(cancelledRow);
      assert.equal(endedReads, 2, 'Chỉ đọc lại trang lỗi sau khi nhấn Thử lại');
      await waitVisible(endedRow);
      assert.equal(await cancelledRow.locator('time').getAttribute('datetime'), '2027-01-01T00:00:00Z');
      assert.equal(await endedRow.locator('time').getAttribute('datetime'), '2025-12-31T00:00:00Z');
      assert.equal(await tab.getByRole('listitem').count(), 2);
      assert.equal(await tab.getByText('Quản lý đợt', { exact: true }).count(), 0);

      await person.getByRole('tab', { name: /^Đang hiệu lực/ }).click();
      const specialist = tab.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
      await specialist.click();
      const detail = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
      await detail.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      const confirm = page.getByRole('dialog', { name: 'Xác nhận thu hồi quyền', exact: true });
      await confirm.getByLabel(/Lý do thực hiện/).fill('Kiểm tra lượt thu hồi chuyển sang Đã kết thúc');
      await confirm.getByRole('button', { name: 'Thu hồi quyền', exact: true }).click();
      await waitVisible(detail.getByRole('button', { name: 'Xem chi tiết', exact: true }));
      await detail.getByRole('button', { name: 'Về quyền của người dùng', exact: true }).click();
      await waitVisible(tab.getByText('Chưa có lượt cấp trực tiếp đang hiệu lực', { exact: true }));
      await person.getByRole('tab', { name: /^Đã kết thúc.*3/ }).click();
      const revoked = tab.getByRole('button', { name: /Đã kết thúc/ }).and(tab.locator('[data-grant-id="101"]'));
      await waitVisible(revoked);
      const grant = fixtures.grants.find(({ grantId }) => grantId === '101');
      assert.equal(await revoked.locator('time').getAttribute('datetime'), grant.effectiveTo);
      assert.ok(Date.parse(grant.effectiveTo) > Date.parse(grant.effectiveFrom));
      assert.equal(await tab.getByRole('listitem').count(), 3);
    } finally {
      releaseActive.resolve();
      release.resolve();
    }
  });

  await runCase('AUTHZ07-B18-account-and-grant-history', {}, async ({ page, login, recordedRequests }) => {
    await login('/quan-tri/phan-quyen');
    const row = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' });
    await row.getByRole('button', { name: 'Xem quyền', exact: true }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const effectiveSummary = person.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    const effectivePermission = person.getByText('Quản lý đợt', { exact: true });
    await waitVisible(effectiveSummary);
    assert.equal(await effectivePermission.isVisible(), false);
    await effectiveSummary.click();
    await waitVisible(effectivePermission);
    const account = person.getByRole('link', { name: 'Xem tài khoản', exact: true });
    assert.equal(await account.getAttribute('href'),
      '/quan-tri/nguoi-dung?tab=accounts&accountId=00000000-0000-4000-8000-000000000010');
    assert.doesNotMatch(await person.innerText(), /00000000-0000-4000-8000-000000000010/);
    assert.equal(recordedRequests.filter(({ pathname }) => pathname.endsWith('/nguoi-dung/10/hieu-luc')).length, 1);
    assert.equal(recordedRequests.some(({ pathname }) => /\/cap-quyen\/\d+$/.test(pathname)), false);
    const statuses = person.getByRole('tablist', { name: 'Trạng thái lượt cấp' });
    const visibleGrants = person.getByRole('tabpanel');
    const specialist = person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ });
    await waitVisible(specialist);
    assert.equal(await visibleGrants.getByRole('button', { name: /Xem quyền$/ }).count(), 1);
    assert.equal(await visibleGrants.getByRole('button', { name: /Nhật ký lượt cấp #101/ }).count(), 1);
    await statuses.getByRole('tab', { name: /^Sắp tới/ }).click();
    await waitVisible(person.getByRole('button', { name: /Phó Trưởng phòng CTSV.*Điểm rèn luyện/ }));
    assert.equal(await visibleGrants.getByRole('listitem').getByRole('button', { name: /Xem lượt cấp$/ }).count(), 1);
    await statuses.getByRole('tab', { name: /^Đã kết thúc/ }).click();
    await waitVisible(specialist);
    assert.equal(await visibleGrants.getByRole('listitem').getByRole('button', { name: /Xem lượt cấp$/ }).count(), 1);
    await statuses.getByRole('tab', { name: /^Đang hiệu lực/ }).click();
    await waitVisible(specialist);
    await person.getByRole('button', { name: 'Cấp thêm vai trò' }).click();
    const form = page.locator('dialog[open]');
    await waitVisible(form.getByText('Nguyễn Thị Chuyên Viên'));
    assert.equal(await form.getByLabel('Vai trò', { exact: true }).inputValue(), '');
    await page.keyboard.press('Escape');
    await specialist.click();
    await page.getByRole('button', { name: 'Nhật ký lượt cấp' }).click();
    const log = page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' });
    await waitVisible(log.getByText('Quản trị CTSV Gốc'));
    assert.equal(await log.locator('tbody tr').count(), 1);
    const query = new URLSearchParams(recordedRequests.filter((r) => r.pathname.endsWith('/nhat-ky')).at(-1).search);
    assert.equal(query.get('targetType'), 'GRANT');
    assert.equal(query.get('targetId'), '101');
    await log.getByRole('button').first().click();
    await waitVisible(page.getByRole('region', { name: 'Trước và sau' }).getByText(/Chặn riêng/));
    await page.getByRole('button', { name: 'Xem lượt cấp hiện tại' }).click();
    await waitVisible(page.getByRole('heading', { name: /Chi tiết bản cấp #101/ }));
    assert.equal(recordedRequests.filter((r) => r.pathname.startsWith(BASE_ADMIN) && r.method !== 'GET').length, 0);
  });

  await runCase('AUTHZ07-B19-restore-and-off-page-expiry', {}, async ({ page, login, fixtures, recordedRequests }) => {
    await login('/quan-tri/phan-quyen?tab=grants&view=grants');
    const row = page.locator('tbody tr').filter({ hasText: 'Chuyên viên CTSV' }).filter({ hasText: 'Đang hiệu lực' });
    await waitVisible(row);
    const beforeInspect = recordedRequests.length;
    await row.getByRole('button', { name: 'Chuyên viên CTSV' }).click();
    const inspector = page.locator('aside[aria-label*="Chi tiết và thao tác nhanh"]');
    const undo = inspector.getByRole('button', { name: 'Bỏ chặn riêng Đối soát ký số' });
    await waitVisible(undo);
    assert.equal(await inspector.getByRole('link', { name: 'Xem tài khoản', exact: true }).getAttribute('href'),
      '/quan-tri/nguoi-dung?tab=accounts&accountId=00000000-0000-4000-8000-000000000010');
    assert.deepEqual(recordedRequests.slice(beforeInspect).filter((r) => r.pathname.startsWith(BASE_ADMIN))
      .map((r) => r.method + ' ' + r.pathname).sort(), [
      'GET ' + BASE_ADMIN + '/cap-quyen/101',
      'GET ' + BASE_ADMIN + '/nguoi-dung/10/hieu-luc',
    ], 'Mở độc lập chỉ tải lượt cấp và liên kết tài khoản của đúng người');
    const grant = fixtures.grants.find((item) => item.grantId === '101');
    const etag = grant.etag;
    await undo.click();
    const dialog = page.locator('dialog[open]').last();
    await dialog.getByLabel(/Lý do thực hiện/).fill('Khôi phục theo mẫu hiện hành');
    await dialog.getByRole('button', { name: 'Bỏ chặn riêng' }).click();
    await waitVisible(row.getByText('−1 quyền'));
    await waitVisible(inspector.getByText('Ngoài mẫu'));
    assert.equal(await undo.count(), 0);
    const writes = recordedRequests.filter((r) => r.method === 'PUT' && r.pathname.endsWith('/ngoai-le-chan'));
    assert.equal(writes.length, 1);
    assert.equal(writes[0].headers['if-match'], etag);
    assert.deepEqual(writes[0].body.deniedPermissionCodes, ['drl.legacy.old']);

    await page.getByRole('combobox', { name: 'Trạng thái lượt cấp', exact: true }).selectOption('SCHEDULED');
    await row.waitFor({ state: 'hidden' });
    await page.locator('tbody').getByRole('button', { name: 'Nguyễn Thị Chuyên Viên' }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    await person.getByRole('button', { name: /Chuyên viên CTSV.*Điểm rèn luyện/ }).click();
    await inspector.getByRole('button', { name: 'Gia hạn' }).click();
    await dialog.getByLabel('Không giới hạn thời gian').check();
    await dialog.getByLabel(/Lý do thực hiện/).fill('Chuyển sang thời hạn không giới hạn');
    await dialog.getByRole('button', { name: 'Lưu thời hạn' }).click();
    await waitVisible(dialog.getByText(/Đã lưu thay đổi/));
    await dialog.getByRole('button', { name: 'Đóng', exact: true }).click();
    await waitVisible(inspector.getByText('Không giới hạn', { exact: true }));
    assert.equal(await row.count(), 0);

    // A stale or edited deep link must never attach another person's account to this grant.
    assert.equal(new URL(page.url()).searchParams.get('person'), '10');
    await page.evaluate(() => {
      const url = new URL(location.href);
      url.searchParams.set('grantId', '100');
      history.pushState(history.state, '', url);
      dispatchEvent(new PopStateEvent('popstate', { state: history.state }));
    });
    const mismatch = page.locator('aside').filter({ hasText: 'Lượt cấp không thuộc người dùng đã chọn.' });
    await waitVisible(mismatch);
    assert.equal(await mismatch.getByText('Quản trị CTSV Gốc', { exact: true }).count(), 0);
    assert.equal(await mismatch.getByRole('button', { name: /Gia hạn|Điều chỉnh quyền|Thu hồi quyền/ }).count(), 0);
    assert.equal(await mismatch.getByRole('link', { name: /tài khoản/i }).count(), 0,
      'Không gắn liên kết tài khoản của danh tính #10 vào lượt cấp của danh tính được bảo vệ #1');
  });

  await runCase('AUTHZ07-B20-audit-keyboard-and-fallback', { viewport: { width: 960, height: 540 } },
    async ({ page, login, fixtures }) => {
      fixtures.audits[0].actorDisplayName = null;
      await login('/quan-tri/phan-quyen?tab=audit');
      const identity = page.locator('tbody tr', { hasText: 'Hồ sơ CTSV #10' });
      await waitVisible(identity.getByText('Người dùng #1'));
      await identity.getByRole('button').click();
      const panel = page.locator('aside[aria-label*="Chi tiết nhật ký"]');
      await waitVisible(panel);
      await page.keyboard.press('Tab');
      assert.equal(await page.evaluate(() => document.activeElement?.tagName), 'SUMMARY');
      await page.keyboard.press('Enter');
      await waitVisible(panel.getByText('corr-authz-07-1'));
      await page.keyboard.press('Escape');
      await panel.waitFor({ state: 'hidden' });
    });

  await runCase('AUTHZ07-B21-person-keep-alive', {}, async ({ page, login, fixtures, recordedRequests }) => {
    const ended = fixtures.grants.find((g) => g.grantId === '103');
    for (let i = 0;i < 20;i++) fixtures.grants.push({ ...ended, grantId: String(400 + i) });
    await login('/quan-tri/phan-quyen');
    await page.getByRole('button', { name: 'Xóa bộ lọc', exact: true }).click();
    await waitVisible(page.getByRole('row').filter({ hasText: 'Tài Khoản Đang Khóa' }));
    const row = page.getByRole('row').filter({ hasText: 'Nguyễn Thị Chuyên Viên' });
    await row.getByRole('button', { name: 'Xem quyền', exact: true }).click();
    const person = page.locator('aside[aria-label="Quyền trực tiếp của người dùng"]');
    const statuses = person.getByRole('tablist', { name: 'Trạng thái lượt cấp' });
    const summary = person.getByText('Quyền hiệu lực theo phân hệ', { exact: true });
    await summary.click();
    await waitVisible(person.getByText('Quản lý đợt', { exact: true }));
    const endedStatus = statuses.getByRole('tab', { name: /^Đã kết thúc/ });
    await endedStatus.click();
    const next = person.getByRole('button', { name: 'Trang sau' });
    await next.click();
    await waitVisible(person.getByRole('tabpanel').locator('li:only-child'));
    const reads = () => recordedRequests.filter((r) => r.pathname.endsWith('/hieu-luc') ||
      (r.pathname.endsWith('/cap-quyen') && r.search.includes('userId=10'))).length;
    const initial = reads();
    await page.getByRole('tab', { name: /4\. Nhật ký/ }).click();
    await waitVisible(page.getByRole('table', { name: 'Danh sách nhật ký phân quyền' }));
    await page.getByRole('tab', { name: /1\. Cấp quyền/ }).click();
    await waitVisible(next);
    assert.equal(await endedStatus.getAttribute('aria-selected'), 'true');
    assert.equal(await next.isDisabled(), true);
    assert.equal(reads(), initial);
    await page.getByRole('row').filter({ hasText: 'Quản trị CTSV Gốc' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await waitVisible(person.getByRole('button', { name: /Quản trị hệ thống.*Nền tảng CTSV/ }));
    await waitVisible(summary);
    assert.equal(await person.getByRole('link', { name: /tài khoản/i }).count(), 0,
      'Không đưa liên kết tài khoản của người trước vào danh tính được bảo vệ');
    assert.equal(await summary.evaluate((element) => element.parentElement.open), false);
    assert.equal(await statuses.getByRole('tab', { name: /^Đang hiệu lực/ }).getAttribute('aria-selected'), 'true');
    assert.equal(await person.getByText('Quản lý đợt').count(), 0);
    assert.equal(await next.count(), 0);
    await page.getByRole('row').filter({ hasText: 'Tài Khoản Đang Khóa' })
      .getByRole('button', { name: 'Xem quyền', exact: true }).click();
    await waitVisible(person.getByText('Danh tính đã khóa', { exact: true }));
    assert.equal(await person.getByRole('button', { name: 'Cấp thêm vai trò', exact: true }).count(), 0);
  });
}

// Shared browser lifecycle only. Scenario state stays inside each screen/check.
import test from 'node:test';
import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';

export const grantsView = '/quan-tri/phan-quyen?tab=grants&view=grants';
export const screenshotDir = process.env.AUTHZ_SCREENSHOT_DIR ?? '';

export async function loginToOverview(page, origin, profile) {
  await page.goto(String(origin));
  await page.getByLabel('Tên đăng nhập', { exact: true }).fill(profile.username);
  await page.getByLabel('Mật khẩu', { exact: true }).fill('synthetic-pass');
  await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await page.getByRole('heading', { name: 'Tổng quan', exact: true }).waitFor();
}

export function runScreen(name, groups) {
  const origin = new URL(process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5188');
  assert.ok(['127.0.0.1', 'localhost'].includes(origin.hostname), 'Browser STUB suites require a local frontend');
  return test(name, async (t) => {
    const browser = await chromium.launch({ channel: 'chrome', headless: true });
    try {
      for (const [title, check] of groups) await t.test(title, async (t) => {
        const existing = new Set(browser.contexts());
        try { await check({ browser, origin: origin.origin, t }); }
        finally { for (const context of browser.contexts()) if (!existing.has(context)) await context.close(); }
      });
    } finally { await browser.close(); }
  });
}

export async function waitVisible(locator) {
  await locator.waitFor({ state: 'visible', timeout: 8000 });
}

export async function confirmDiscard(page, action) {
  const prompt = page.waitForEvent('dialog').then(async (dialog) => {
    const question = dialog.message();
    await dialog.accept();
    assert.equal(dialog.type(), 'confirm');
    assert.match(question, /thay đổi chưa lưu/i);
  });
  await Promise.all([prompt, action()]);
}

export async function openPermissionOptions(form) {
  const section = form.locator('summary').filter({ hasText: 'Xem quyền và ngoại lệ' });
  await waitVisible(section);
  if (!await section.evaluate((element) => element.parentElement.open)) await section.click();
}

export async function showB1Tools(panel, branch) {
  const toggle = panel.getByLabel('Thao tác ' + branch, { exact: true });
  const access = panel.getByRole('button', { name: /^Kiểm tra truy cập/ });
  await waitVisible(access.or(toggle).first());
  if (await access.isVisible() && await access.getAttribute('aria-expanded') === 'false') await access.click();
  await waitVisible(toggle);
  const expanded = await toggle.evaluate((element) =>
    element instanceof HTMLButtonElement ? element.getAttribute('aria-expanded') === 'true' : element.parentElement.open,
  );
  if (!expanded) await toggle.click();
}

export function createAdminCaseRunner(browser, origin, t) {
  return async function runCase(name, options, fn) {
    return t.test(name, async () => {
      const viewport = options.viewport ?? { width: 1920, height: 1080 };
      const context = await browser.newContext({ viewport });
      const page = await context.newPage();
      page.setDefaultTimeout(8000);
      const pageErrors = [];
      const recordedRequests = [];
      page.on('pageerror', (err) => pageErrors.push(err.message));
      const fixtures = createAdminFixtures(options.extraSubsystem ?? null);
      const hooks = options.hooks ?? {};
      const isAdmin = options.isAdmin !== false;
      const authProfile = await registerAdminStubRoutes({
        page,
        fixtures,
        hooks,
        isAdmin,
        recordedRequests,
      });
      const login = async (targetPath = '/') => {
        await page.goto(origin);
        await page.getByLabel('Tên đăng nhập', { exact: true }).fill(authProfile.username);
        await page.getByLabel('Mật khẩu', { exact: true }).fill('synthetic-pass');
        await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
        await waitVisible(page.getByRole('heading', { name: 'Tổng quan', exact: true }));
        if (targetPath !== '/') {
          await page.goto(origin + targetPath);
        }
      };
      try {
        await fn({ page, fixtures, recordedRequests, login });
        assert.deepEqual(pageErrors, [], `Unexpected page errors in ${name}: ${pageErrors.join('; ')}`);
        console.log(`PASS ${name} (Chrome + Vite DEV + HTTP STUB, ${viewport.width}x${viewport.height})`);
      } finally {
        await context.close();
      }
    });
  };
}

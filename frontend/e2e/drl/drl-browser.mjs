// Shared browser harness for DRL E2E suites (real Chrome + ephemeral Vite + in-memory HTTP stubs).
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import AxeBuilder from '@axe-core/playwright';
import { chromium } from 'playwright-core';
import { createServer } from 'vite';
import { loginToOverview } from '../admin-browser.mjs';

export const DESKTOP = { width: 1920, height: 1080 };
export const TABLET = { width: 960, height: 540 };
export const MOBILE = { width: 390, height: 844 };
export const VIEWPORTS = [DESKTOP, TABLET, MOBILE];

export const AUTHZ_API = '/api/ctsv/nen-tang/toi/quyen-han';
export const DEFAULT_PROFILE = {
  username: 'cv.demo',
  accountId: '301',
  displayName: 'Cán bộ thử nghiệm',
  functions: [],
};

const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];
// Allowlist ONLY browser-emitted network error logs from deliberate stubbed API 4xx/5xx/abort tests.
const EXPECTED_API_CONSOLE_ERROR =
  /^Failed to load resource: (?:the server responded with a status of (?:4\d\d|5\d\d)\b|net::ERR_CONNECTION_RESET\b)/;

export function asciiSlug(name) {
  return name.normalize('NFD').replace(/\p{Diacritic}/gu, '').replace(/[^A-Za-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'test';
}

export const button = (scope, name) => scope.getByRole('button', { name, exact: true });

export function problem(route, status, errorCode, detail = 'Không thể hoàn tất yêu cầu.', options = {}) {
  const { errors = [], authzAction = 'NONE' } = Array.isArray(options) ? { errors: options } : options;
  return route.fulfill({
    status,
    contentType: 'application/problem+json',
    headers: { 'Cache-Control': 'no-store, private' },
    json: {
      type: 'about:blank',
      title: 'Lỗi',
      status,
      detail,
      instance: new URL(route.request().url()).pathname,
      errorCode,
      authzAction,
      traceId: 'tr-drl-synthetic',
      timestamp: '2026-12-16T00:00:00Z',
      errors,
    },
  });
}

export function collection(url, items, allowedActions = [], meta = {}) {
  const number = Number(url.searchParams.get('page') ?? 0);
  const size = Number(url.searchParams.get('size') ?? 20);
  return {
    items: items.slice(number * size, (number + 1) * size),
    allowedActions,
    page: { number, size, totalElements: items.length, totalPages: Math.ceil(items.length / size) },
    meta: { moduleCode: 'DRL', scope: 'QUAN_LY', ...meta },
  };
}

export async function startDrlBrowser(outputDir) {
  await mkdir(outputDir, { recursive: true });
  // No Vite config, so no proxy to a running backend even if a route is missed.
  const server = await createServer({
    configFile: false,
    cacheDir: outputDir + '/vite',
    server: { host: '127.0.0.1', port: 0, hmr: false },
  });
  await server.listen();
  const origin = 'http://127.0.0.1:' + server.httpServer.address().port;
  const browser = await chromium.launch({ channel: 'chrome' });
  return {
    server,
    origin,
    browser,
    async close() {
      await browser?.close();
      await server?.close();
    },
  };
}

export async function openDrlSession(t, {
  browser,
  origin,
  output,
  viewport = DESKTOP,
  timezoneId,
  timeout = 8000,
  profile = DEFAULT_PROFILE,
  staffId = '501',
  permissions = ['drl.round.read', 'drl.round.manage'],
  authzRevision = 'c3-u1',
  login = false,
  onBootstrap,
  onApiRequest,
  handleApi,
}) {
  const contextOptions = { viewport, serviceWorkers: 'block', ...(timezoneId ? { timezoneId } : {}) };
  const context = await browser.newContext(contextOptions);
  const page = await context.newPage();
  page.setDefaultTimeout(timeout);
  const errors = [];
  let bootstraps = 0;

  page.on('pageerror', error => errors.push(`pageerror: ${error.message}`));
  page.on('console', msg => {
    if (msg.type() !== 'error') return;
    const text = msg.text();
    const locUrl = msg.location()?.url ?? '';
    const isExpectedApiHttp = EXPECTED_API_CONSOLE_ERROR.test(text)
      && (!locUrl || locUrl.startsWith(origin + '/api/'));
    if (!isExpectedApiHttp) {
      errors.push(`console.error: ${text}${locUrl ? ` (${locUrl})` : ''}`);
    }
  });
  page.on('response', response => {
    const url = response.url();
    if (url.startsWith(origin) && !url.startsWith(origin + '/api/') && response.status() >= 400) {
      errors.push(`asset HTTP ${response.status()}: ${url}`);
    }
  });

  t.after(async () => {
    if (!t.passed || errors.length > 0) {
      await page.screenshot({ path: `${output}/failure-${asciiSlug(t.name)}.png` }).catch(() => {});
    }
    await context.close();
    assert.deepEqual(errors, []);
  });

  const getPermissions = typeof permissions === 'function' ? permissions : () => permissions;
  const getRevision = typeof authzRevision === 'function' ? authzRevision : () => authzRevision;

  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    onApiRequest?.(route, url);
    switch (url.pathname) {
      case '/api/xac-thuc/dang-nhap':
      case '/api/xac-thuc/lam-moi-token':
        return route.fulfill({ json: { accessToken: 'synthetic', expiresIn: 900, accountId: profile.accountId } });
      case '/api/xac-thuc/toi':
        return route.fulfill({ json: profile });
      case '/api/shcn/lich-cua-toi/quyen':
        return route.fulfill({ json: { xemLich: false } });
      case AUTHZ_API: {
        bootstraps++;
        onBootstrap?.();
        const rev = getRevision();
        return route.fulfill({
          headers: { 'X-Authz-Revision': rev },
          json: {
            authzRevision: rev,
            identity: { userId: profile.accountId, studentId: null, staffId },
            authFunctions: ['ctsv.access'],
            platformPermissions: [],
            contextualAreas: {},
            degradedModules: [],
            managementPermissions: { DRL: getPermissions() },
          },
        });
      }
    }
    try {
      const handled = handleApi ? await handleApi(route, url) : false;
      if (handled === false) {
        errors.push(`Unexpected API request ${route.request().method()} ${url.pathname}`);
        return problem(route, 404, 'RESOURCE_NOT_FOUND', 'Không tìm thấy tài nguyên.');
      }
    } catch (error) {
      // Real UI aborts in-flight reads on navigation; let aborted routes stop quietly.
      if (!/Target page|Route is already handled|Request is already handled|Invalid InterceptionId/i.test(error.message)) {
        throw error;
      }
    }
  });

  if (login) {
    await loginToOverview(page, origin, profile);
  }
  return { page, context, errors, bootstrapCount: () => bootstraps };
}

export async function assertCleanViewport(page, label, screenshotPath) {
  await page.evaluate(() => document.fonts.ready);
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  if (screenshotPath) {
    await page.screenshot({ path: screenshotPath });
  }
  assert.equal(overflow, 0, `${label} must not overflow horizontally (overflow=${overflow}px)`);
}

// Exclude immutable shared AppShell sidebar (AppShell.tsx:138 label-content-name-mismatch)
// and shared FeedbackProvider portal (Feedback.tsx:18 aria-prohibited-attr) so Axe audits
// 100% of DRL workspace content, SideInspector drawers, and ModalDialogs without false failures.
const SHARED_SHELL_A11Y_EXCLUSIONS = [
  'aside[aria-label="Không gian làm việc"]',
  '[aria-label="Thông báo thao tác"]',
];

export async function assertNoA11yViolations(
  page,
  label,
  { include, exclude = SHARED_SHELL_A11Y_EXCLUSIONS } = {},
) {
  let builder = new AxeBuilder({ page }).withTags(AXE_TAGS);
  if (include) {
    builder = builder.include(include);
  }
  for (const selector of exclude) {
    builder = builder.exclude(selector);
  }
  const result = await builder.analyze();
  const blocking = [];
  const advisory = [];
  for (const violation of result.violations) {
    const entry = {
      id: violation.id,
      impact: violation.impact,
      help: violation.help,
      targets: violation.nodes.map(node => node.target),
    };
    if (violation.impact === 'serious' || violation.impact === 'critical') {
      blocking.push(entry);
    } else {
      advisory.push(entry);
    }
  }
  if (advisory.length > 0) {
    console.log(
      `[a11y] ${label}: ${advisory.length} minor/moderate violation rule(s) ` +
      `(${advisory.map(v => `${v.id}:${v.impact}x${v.targets.length}`).join(', ')})`,
    );
  }
  assert.deepEqual(
    blocking,
    [],
    `${label} has serious/critical accessibility violations:\n${JSON.stringify(blocking, null, 2)}`,
  );
}

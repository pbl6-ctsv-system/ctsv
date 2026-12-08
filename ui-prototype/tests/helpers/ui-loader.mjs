import { registerHooks } from 'node:module';
import { readFileSync } from 'node:fs';
import { transformSync } from 'rolldown/utils';
registerHooks({ load(url, context, next) {
  if (url.endsWith('.css')) return { format: 'module', shortCircuit: true, source: 'export default new Proxy({}, {get: (_, key) => String(key)})' };
  if (url.endsWith('.tsx')) {
    const transformed = transformSync(new URL(url).pathname, readFileSync(new URL(url), 'utf8'), { lang: 'tsx', jsx: { runtime: 'automatic' } });
    if (transformed.errors.length) throw new Error(JSON.stringify(transformed.errors));
    return { format: 'module', shortCircuit: true, source: transformed.code };
  }
  return next(url, context);
} });

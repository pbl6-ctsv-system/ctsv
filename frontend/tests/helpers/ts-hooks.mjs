import { registerHooks } from 'node:module';

/** Resolves extensionless relative TypeScript imports when running frontend unit tests directly under Node. */
export function registerTsExtensionHook() {
  return registerHooks({
    resolve(specifier, context, next) {
      if (specifier.startsWith('.') && !/\.[a-z0-9]+$/i.test(specifier)) {
        for (const extension of ['.ts', '.tsx']) {
          try {
            return next(specifier + extension, context);
          } catch {
            // Try next extension.
          }
        }
      }
      return next(specifier, context);
    },
  });
}

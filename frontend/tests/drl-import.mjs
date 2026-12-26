import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

// Scope extensionless resolution to the imported module graph, including failed imports.
export async function importTs(path) {
  const resolver = registerTsExtensionHook();
  try {
    return await import(path);
  } finally {
    resolver.deregister();
  }
}

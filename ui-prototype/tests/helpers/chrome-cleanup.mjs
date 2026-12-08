import { rm } from 'node:fs/promises';
import { basename, dirname, resolve } from 'node:path';

export function createChromeCleanup(chrome, profile, output) {
  const target = resolve(profile);
  if (dirname(target) !== resolve(output) || !/^chrome-[a-z0-9-]+-profile$/.test(basename(target))) {
    throw new RangeError('Cleanup chỉ được xóa profile Chrome trực tiếp trong thư mục kết quả.');
  }
  let spawnError;
  chrome.once('error', error => { spawnError = error; });
  const closed = new Promise(resolve => chrome.once('close', resolve));
  return async socket => {
    try {
      socket?.close();
    } finally {
      if (chrome.pid && chrome.exitCode === null && chrome.signalCode === null) chrome.kill();
      await closed;
      await rm(target, { recursive: true, force: true, maxRetries: 10, retryDelay: 100 });
    }
    if (spawnError) throw spawnError;
  };
}

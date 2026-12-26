import {X509Certificate} from 'node:crypto';

export function devOrigins(config, root) {
  if (config.Root?.toLowerCase() !== root.toLowerCase()) throw new Error('Sai checkout DEV');
  function url(port) {
    if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Cổng DEV không hợp lệ');
    return 'https://127.0.0.1:' + port;
  }
  return {api:url(config.BackendPort), origin:url(config.FrontendPort)};
}

export function publicCertificate(pem, thumbprint) {
  const cert = new X509Certificate(pem);
  if (cert.toString().trim() !== pem.trim().replaceAll('\r','') ||
      cert.fingerprint.replaceAll(':','') !== thumbprint ||
      !cert.checkIP('127.0.0.1') || Date.parse(cert.validFrom) > Date.now() ||
      Date.parse(cert.validTo) <= Date.now()) throw new Error('Kiểm tra lại chứng chỉ DEV của launcher');
  return cert.raw;
}

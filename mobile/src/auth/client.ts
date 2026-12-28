import {File, Paths} from 'expo-file-system';
import {Session} from './session';
import {rotationMarker} from './marker';
import {AccessStore} from './access-store';

export const gated = process.env.EXPO_PUBLIC_CTSV_API === 'https://ctsvdut.duckdns.org';
let ticket = '';

export async function unlock(password: string) {
  if (!gated) return;
  ticket = '';
  const origin = process.env.EXPO_PUBLIC_CTSV_API;
  const response = await fetch(origin + '/_access', {
    method: 'POST', credentials: 'omit', redirect: 'error',
    headers: {'Content-Type': 'application/x-www-form-urlencoded', Origin: origin!, 'X-Access-Client': 'android'},
    body: 'password=' + encodeURIComponent(password),
  });
  const data = await response.json();
  if (!response.ok || typeof data.ticket !== 'string' || !/^[\w-]{43}$/.test(data.ticket))
    throw {code:'DEMO_ACCESS_REQUIRED'};
  ticket = data.ticket;
}

function createClient() {
  const api = process.env.EXPO_PUBLIC_CTSV_API;
  const origin = process.env.EXPO_PUBLIC_CTSV_ORIGIN;
  if (!api || !origin) return null;
  const marker = rotationMarker(new File(Paths.document, 'rotation-pending'));
  const transport: typeof fetch = (input, options) => {
    if (!gated) return fetch(input, options);
    if (!ticket || typeof input !== 'string' || !input.startsWith(api + '/api/'))
      return Promise.reject(new Error('Demo access required'));
    const headers = new Headers(options?.headers);
    headers.set('X-CTSV-Access', ticket);
    return fetch(input, {...options, headers, redirect:'error'});
  };
  const session = new Session(transport, api, origin, marker);
  return {session, access: new AccessStore(session)};
}

export const client = createClient();

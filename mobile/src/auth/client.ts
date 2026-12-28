import {File, Paths} from 'expo-file-system';
import {Session} from './session';
import {rotationMarker} from './marker';
import {AccessStore} from './access-store';

function createClient() {
  const api = process.env.EXPO_PUBLIC_CTSV_API;
  const origin = process.env.EXPO_PUBLIC_CTSV_ORIGIN;
  if (!api || !origin) return null;
  const marker = rotationMarker(new File(Paths.document, 'rotation-pending'));
  const session = new Session(fetch, api, origin, marker);
  return {session, access: new AccessStore(session)};
}

export const client = createClient();

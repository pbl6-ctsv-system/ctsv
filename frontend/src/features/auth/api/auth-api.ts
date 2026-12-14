import type {AuthClient} from '../../../shared/types/api';
export const AUTH_API='/api/xac-thuc';
export async function readCurrentAccount(client:AuthClient){return (await client.request(AUTH_API+'/toi')).json();}
export async function changePassword(client: AuthClient, currentPassword: string, newPassword: string) {
  await client.request(AUTH_API + '/toi/mat-khau', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Protection': '1' },
    body: JSON.stringify({ currentPassword, newPassword }),
  });
}
